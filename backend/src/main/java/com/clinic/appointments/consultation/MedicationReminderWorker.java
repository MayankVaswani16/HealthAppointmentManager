package com.clinic.appointments.consultation;

import com.clinic.appointments.config.AppProperties;
import com.clinic.appointments.notification.NotificationService;
import com.clinic.appointments.notification.NotificationTemplate;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Sends medication reminders when each dose falls due.
 *
 * <p>Note what this does <b>not</b> do: it does not send the email. It moves the
 * reminder into the notification outbox and marks it dispatched. Delivery,
 * retries and dead-lettering are then the outbox's problem, which means a
 * reminder gets exactly the same reliability guarantees as a booking
 * confirmation rather than a second, weaker delivery path of its own.
 *
 * <p>Both steps happen in one transaction, so a reminder can never be marked
 * dispatched without its outbox row existing.
 *
 * <p>The scheduling trigger lives in {@link MedicationReminderScheduler}: a
 * scheduled method calling a transactional one on {@code this} bypasses the
 * Spring proxy, which would leave the pessimistic lock in claimDue with no
 * transaction to run in.
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class MedicationReminderWorker {

    private final MedicationReminderRepository reminderRepository;
    private final NotificationService notificationService;
    private final AppProperties appProperties;

    @Transactional
    public int dispatchBatch() {
        List<MedicationReminder> due = reminderRepository.claimDue(
                MedicationReminder.Status.PENDING,
                Instant.now(),
                PageRequest.of(0, appProperties.scheduling().outboxBatchSize()));

        for (MedicationReminder reminder : due) {
            Prescription rx = reminder.getPrescription();
            var patientUser = reminder.getPatient().getUser();

            Map<String, Object> payload = new HashMap<>();
            payload.put("patientName", patientUser.getFullName());
            payload.put("medicationName", rx.getMedicationName());
            payload.put("dosage", rx.getDosage());
            payload.put("frequency", rx.getFrequency().plainEnglish());
            payload.put("instructions",
                    rx.getInstructions() == null ? "" : rx.getInstructions());
            payload.put("doctorName", rx.getConsultation().getAppointment()
                    .getDoctor().getUser().getFullName());

            notificationService.enqueueEmail(
                    NotificationTemplate.MEDICATION_REMINDER,
                    patientUser.getEmail(),
                    payload,
                    // One key per dose occurrence, so a re-run of this batch
                    // cannot queue the same reminder twice.
                    "medication-reminder:" + reminder.getId());

            reminder.markDispatched();
        }
        return due.size();
    }

    /**
     * Cancels pending reminders for a prescription, used when a course is
     * stopped early. Already-dispatched reminders are left alone: those emails
     * are gone and rewriting history would not un-send them.
     */
    @Transactional
    public int cancelPendingFor(java.util.UUID prescriptionId) {
        List<MedicationReminder> pending = reminderRepository
                .findByPrescriptionIdAndStatus(prescriptionId, MedicationReminder.Status.PENDING);
        pending.forEach(MedicationReminder::cancel);
        return pending.size();
    }
}
