package com.clinic.appointments.llm;

import com.clinic.appointments.appointment.Appointment;
import com.clinic.appointments.appointment.AppointmentRepository;
import com.clinic.appointments.config.AppProperties;
import com.clinic.appointments.llm.dto.LlmResults.PreVisitSummaryResult;
import com.clinic.appointments.symptom.SymptomSubmission;
import com.clinic.appointments.symptom.SymptomSubmissionRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.util.UUID;

/**
 * Generates and stores pre-visit summaries.
 *
 * <p>Kept free of any event or async annotation on purpose — see
 * {@link PreVisitSummaryListener}. Spring's transaction support works through a
 * proxy, so a method calling another method on {@code this} bypasses it
 * entirely. Putting the listener in a separate bean means the call arrives
 * through the proxy and {@code REQUIRES_NEW} actually takes effect.
 *
 * <p>{@code REQUIRES_NEW} matters because the caller's transaction has already
 * committed by the time this runs; without a fresh transaction the summary write
 * would be silently discarded.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class PreVisitSummaryGenerator {

    private final LlmService llmService;
    private final AppointmentRepository appointmentRepository;
    private final SymptomSubmissionRepository symptomRepository;
    private final PreVisitSummaryRepository summaryRepository;
    private final AppProperties appProperties;

    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public void generateFor(UUID appointmentId) {
        if (summaryRepository.existsByAppointmentId(appointmentId)) {
            log.debug("Pre-visit summary already exists for {}", appointmentId);
            return;
        }

        Appointment appointment = appointmentRepository.findById(appointmentId).orElse(null);
        if (appointment == null) {
            log.warn("Appointment {} vanished before summary generation", appointmentId);
            return;
        }

        SymptomSubmission submission = symptomRepository.findByAppointmentId(appointmentId)
                .orElse(null);
        if (submission == null) {
            log.warn("No symptom submission for appointment {}, nothing to summarise", appointmentId);
            return;
        }

        // Never throws: returns a fallback result when the model is unreachable.
        PreVisitSummaryResult result =
                llmService.generatePreVisitSummary(submission.toPromptContext());

        summaryRepository.save(PreVisitSummary.from(
                appointment, result, appProperties.llm().model()));

        if (result.fallback()) {
            log.info("Stored FALLBACK pre-visit summary for {} ({})",
                    appointmentId, result.failureReason());
        } else {
            log.info("Stored pre-visit summary for {} - urgency {}",
                    appointmentId, result.urgencyLevel());
        }
    }

    /**
     * Regenerates a summary, typically after an earlier attempt fell back
     * because the model was down. Drops the old row first so the one-per-
     * appointment constraint stays satisfied.
     */
    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public void regenerate(UUID appointmentId) {
        summaryRepository.findByAppointmentId(appointmentId)
                .ifPresent(summaryRepository::delete);
        summaryRepository.flush();

        Appointment appointment = appointmentRepository.findById(appointmentId).orElse(null);
        SymptomSubmission submission = symptomRepository.findByAppointmentId(appointmentId)
                .orElse(null);
        if (appointment == null || submission == null) {
            return;
        }

        PreVisitSummaryResult result =
                llmService.generatePreVisitSummary(submission.toPromptContext());
        summaryRepository.save(PreVisitSummary.from(
                appointment, result, appProperties.llm().model()));
    }
}
