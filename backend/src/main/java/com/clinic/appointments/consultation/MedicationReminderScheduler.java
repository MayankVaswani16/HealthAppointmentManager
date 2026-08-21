package com.clinic.appointments.consultation;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/**
 * Polls for due medication reminders.
 *
 * Separate bean from {@link MedicationReminderWorker} so the call crosses a
 * Spring proxy and the worker's {@code @Transactional} applies — without that,
 * the {@code FOR UPDATE SKIP LOCKED} claim would have no transaction to run in.
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class MedicationReminderScheduler {

    private final MedicationReminderWorker worker;

    @Scheduled(fixedDelayString = "${app.scheduling.reminder-poll-ms}")
    public void dispatchDue() {
        try {
            int queued = worker.dispatchBatch();
            if (queued > 0) {
                log.info("Queued {} medication reminder(s)", queued);
            }
        } catch (Exception ex) {
            // A scheduled method that throws can be silently unscheduled,
            // which would stop every future reminder without a trace.
            log.error("Medication reminder cycle failed; retrying next tick", ex);
        }
    }
}
