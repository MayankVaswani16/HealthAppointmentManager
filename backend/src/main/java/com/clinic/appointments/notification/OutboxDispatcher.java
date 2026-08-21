package com.clinic.appointments.notification;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.util.List;
import java.util.UUID;

/**
 * Polls the outbox and hands each entry to {@link OutboxWorker}.
 *
 * <h2>Delivery semantics</h2>
 * At-least-once. A worker can send an email and die before recording the send,
 * in which case the entry is retried and the recipient gets a duplicate. That is
 * the right trade for notifications: a duplicate booking confirmation is a minor
 * annoyance, a missing one is a patient who never learns their appointment
 * exists. Exactly-once would require a distributed transaction spanning SMTP,
 * which does not exist.
 *
 * <h2>Why there is no ShedLock</h2>
 * {@code claimDue} issues {@code SELECT ... FOR UPDATE SKIP LOCKED}, so several
 * application instances can poll at once and each simply takes rows the others
 * have not locked. Coordination is delegated to the database rather than bolted
 * on with a second mechanism.
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class OutboxDispatcher {

    private final OutboxWorker worker;

    @Scheduled(fixedDelayString = "${app.scheduling.outbox-poll-ms}")
    public void dispatchPending() {
        try {
            List<UUID> due = worker.claimDue();
            if (due.isEmpty()) {
                return;
            }
            log.debug("Dispatching {} outbox entry(ies)", due.size());
            due.forEach(worker::process);

        } catch (Exception ex) {
            // A scheduled method that throws can be silently unscheduled by the
            // executor, which would stop notifications permanently and quietly.
            log.error("Outbox dispatch cycle failed; will retry next tick", ex);
        }
    }

    /** Operational visibility: anything DEAD has given up and needs a human. */
    @Scheduled(fixedDelay = 300_000, initialDelay = 60_000)
    public void reportDeadLetters() {
        try {
            long dead = worker.deadCount();
            if (dead > 0) {
                log.warn("{} notification(s) in the dead-letter state needing attention", dead);
            }
        } catch (Exception ex) {
            log.error("Dead-letter check failed", ex);
        }
    }
}
