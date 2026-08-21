package com.clinic.appointments.consultation;

import com.clinic.appointments.config.AppProperties;
import com.clinic.appointments.llm.LlmService;
import com.clinic.appointments.llm.dto.LlmResults.PostVisitSummaryResult;
import com.clinic.appointments.notification.NotificationService;
import com.clinic.appointments.notification.NotificationTemplate;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.time.format.DateTimeFormatter;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

/**
 * Turns clinical notes into the patient's summary, then emails it.
 *
 * <p>Runs after the consultation is committed, so the doctor's save is never
 * blocked on a model call. As with the pre-visit path, this is a separate bean
 * from its listener so {@code REQUIRES_NEW} actually applies — the originating
 * transaction has already closed by the time this executes.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class PostVisitSummaryGenerator {

    private static final DateTimeFormatter HUMAN_DATE_TIME =
            DateTimeFormatter.ofPattern("EEEE d MMMM yyyy 'at' h:mm a");

    private final ConsultationRepository consultationRepository;
    private final PostVisitSummaryRepository summaryRepository;
    private final LlmService llmService;
    private final NotificationService notificationService;
    private final AppProperties appProperties;
    private final com.clinic.appointments.availability.AvailabilityService availabilityService;

    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public void generateAndSend(UUID consultationId) {
        if (summaryRepository.existsByConsultationId(consultationId)) {
            log.debug("Post-visit summary already exists for {}", consultationId);
            return;
        }

        Consultation consultation = consultationRepository.findByIdWithDetail(consultationId)
                .orElse(null);
        if (consultation == null) {
            log.warn("Consultation {} vanished before summary generation", consultationId);
            return;
        }

        // Never throws: falls back to the doctor's own notes if unreachable.
        PostVisitSummaryResult result = llmService.generatePostVisitSummary(
                consultation.getDiagnosis(),
                consultation.getClinicalNotes(),
                consultation.prescriptionsAsText(),
                consultation.getFollowUpDate() == null ? null
                        : consultation.getFollowUpDate().toString());

        PostVisitSummary summary = summaryRepository.save(
                PostVisitSummary.from(consultation, result, appProperties.llm().model()));

        queueSummaryEmail(consultation, summary);

        if (result.fallback()) {
            log.info("Stored FALLBACK post-visit summary for {} ({})",
                    consultationId, result.failureReason());
        } else {
            log.info("Stored post-visit summary for {}", consultationId);
        }
    }

    /**
     * Re-runs generation for a summary that fell back, typically because the
     * provider was overloaded at the time. Drops the previous row first so the
     * one-per-consultation constraint stays satisfied.
     *
     * The email is not re-queued: the patient already received the fallback
     * version, and a second message correcting the first would confuse more
     * than it helps. The corrected text is visible in the portal.
     */
    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public boolean regenerate(UUID consultationId) {
        Consultation consultation = consultationRepository.findByIdWithDetail(consultationId)
                .orElse(null);
        if (consultation == null) {
            return false;
        }

        PostVisitSummaryResult result = llmService.generatePostVisitSummary(
                consultation.getDiagnosis(),
                consultation.getClinicalNotes(),
                consultation.prescriptionsAsText(),
                consultation.getFollowUpDate() == null ? null
                        : consultation.getFollowUpDate().toString());

        if (result.fallback()) {
            // Leave the existing row untouched rather than replacing one
            // fallback with another and losing the original timestamp.
            log.info("Regeneration for {} still unavailable: {}",
                    consultationId, result.failureReason());
            return false;
        }

        summaryRepository.findByConsultationId(consultationId)
                .ifPresent(summaryRepository::delete);
        summaryRepository.flush();
        summaryRepository.save(PostVisitSummary.from(
                consultation, result, appProperties.llm().model()));
        log.info("Regenerated post-visit summary for {}", consultationId);
        return true;
    }

    /**
     * Queues the summary email.
     *
     * Sent even when the summary fell back to raw clinical notes: a patient who
     * receives their doctor's actual notes is better served than one who
     * receives nothing because a model was down. The template renders the
     * fallback case without pretending it is a polished summary.
     */
    private void queueSummaryEmail(Consultation consultation, PostVisitSummary summary) {
        var appointment = consultation.getAppointment();
        Map<String, Object> payload = new HashMap<>();
        payload.put("patientName", appointment.getPatient().getUser().getFullName());
        payload.put("doctorName", appointment.getDoctor().getUser().getFullName());
        payload.put("specialisation", appointment.getDoctor().getSpecialisation());
        payload.put("startsAtLocal", HUMAN_DATE_TIME.format(
                appointment.getStartsAt().atZone(availabilityService.clinicZone())));
        payload.put("patientFriendlyText", summary.getPatientFriendlyText());
        payload.put("medicationSchedule",
                summary.getMedicationSchedule() == null ? "" : summary.getMedicationSchedule());
        payload.put("followUpSteps", summary.getFollowUpSteps());
        payload.put("isFallback", summary.isFallback());

        notificationService.enqueueEmail(
                NotificationTemplate.POST_VISIT_SUMMARY,
                appointment.getPatient().getUser().getEmail(),
                payload,
                "post-visit-summary:" + consultation.getId());
    }
}
