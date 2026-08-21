package com.clinic.appointments.notification;

import com.clinic.appointments.config.AppProperties;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

/**
 * The transactional half of outbox dispatch.
 *
 * <p>Separate from {@link OutboxDispatcher} on purpose. Spring's transaction
 * support is proxy-based, so a scheduled method calling a {@code @Transactional}
 * method on {@code this} gets no transaction at all — which here would mean the
 * pessimistic lock in {@code claimDue} failing outright, and every per-entry
 * {@code REQUIRES_NEW} silently collapsing into one shared transaction.
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class OutboxWorker {

    private final OutboxRepository outboxRepository;
    private final EmailSender emailSender;
    private final CalendarDispatcher calendarDispatcher;
    private final AppProperties appProperties;

    /**
     * Claims a batch of due entries.
     *
     * Deliberately its own short transaction: the row locks are released as soon
     * as it returns, so they are not held for the whole duration of the network
     * calls that follow. Only the ids travel onward, because the entities would
     * be detached once this transaction closes.
     */
    @Transactional
    public List<UUID> claimDue() {
        List<OutboxEntry> due = outboxRepository.claimDue(
                OutboxEntry.Status.PENDING,
                Instant.now(),
                PageRequest.of(0, appProperties.scheduling().outboxBatchSize()));
        return due.stream().map(OutboxEntry::getId).toList();
    }

    /**
     * Delivers one entry in its own transaction, so a single bad recipient
     * cannot roll back the other successful sends in the same batch.
     */
    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public void process(UUID entryId) {
        OutboxEntry entry = outboxRepository.findById(entryId).orElse(null);
        if (entry == null || entry.getStatus() != OutboxEntry.Status.PENDING) {
            return;
        }

        try {
            switch (entry.getChannel()) {
                case EMAIL -> emailSender.send(entry);
                case CALENDAR -> calendarDispatcher.dispatch(entry);
            }
            entry.markSent();

        } catch (EmailSender.PermanentDeliveryException ex) {
            // Backoff would only delay the inevitable and hide a real bug behind
            // a slow-burning queue. maxAttempts of 0 sends it straight to DEAD.
            log.error("Permanent delivery failure for {} to {}: {}",
                    entry.getTemplateKey(), entry.getRecipient(), ex.getMessage());
            entry.recordFailure(ex.getMessage(), Duration.ZERO, 0);

        } catch (Exception ex) {
            int maxAttempts = appProperties.notifications().maxAttempts();
            Duration backoff = appProperties.notifications().backoffFor(entry.getAttempts() + 1);
            entry.recordFailure(ex.getMessage(), backoff, maxAttempts);

            if (entry.getStatus() == OutboxEntry.Status.DEAD) {
                log.error("Giving up on {} to {} after {} attempts: {}",
                        entry.getTemplateKey(), entry.getRecipient(),
                        entry.getAttempts(), ex.getMessage());
            } else {
                log.warn("Attempt {} failed for {}, retrying in {}: {}",
                        entry.getAttempts(), entry.getTemplateKey(), backoff, ex.getMessage());
            }
        }

        outboxRepository.save(entry);
    }

    @Transactional(readOnly = true)
    public long deadCount() {
        return outboxRepository.countByStatus(OutboxEntry.Status.DEAD);
    }
}
