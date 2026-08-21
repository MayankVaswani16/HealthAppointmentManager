package com.clinic.appointments.notification;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.util.Map;

/**
 * The enqueue half of the outbox. Dispatching lives in
 * {@link OutboxDispatcher}.
 *
 * Every method here is designed to be called from inside a business
 * transaction, and does nothing but write a row. No network calls, no
 * templating, no blocking — so a booking transaction stays short and cannot be
 * failed by an unreachable mail server.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class NotificationService {

    private final OutboxRepository outboxRepository;

    /**
     * Queues an email, joining the caller transaction.
     *
     * The idempotency key is supplied by the caller and should describe the
     * logical event, not the moment — for example
     * {@code booking-confirmed-patient:<appointmentId>}. Enqueueing the same
     * event twice is then a no-op rather than a duplicate email.
     */
    @Transactional(propagation = Propagation.MANDATORY)
    public void enqueueEmail(NotificationTemplate template,
                             String recipientEmail,
                             Map<String, Object> payload,
                             String idempotencyKey) {

        if (recipientEmail == null || recipientEmail.isBlank()) {
            // Not worth failing a booking over. Log it and move on.
            log.warn("Skipping {} - no recipient address", template.key());
            return;
        }

        if (outboxRepository.existsByIdempotencyKey(idempotencyKey)) {
            log.debug("Skipping duplicate notification {}", idempotencyKey);
            return;
        }

        outboxRepository.save(OutboxEntry.email(
                template.key(),
                recipientEmail,
                template.defaultSubject(),
                payload,
                idempotencyKey));

        log.debug("Queued {} for {}", template.key(), idempotencyKey);
    }

    /**
     * Queues a calendar operation. The recipient is a user id rather than an
     * address, because the worker has to look up that user stored OAuth
     * credentials before it can talk to Google.
     */
    @Transactional(propagation = Propagation.MANDATORY)
    public void enqueueCalendar(CalendarOperation operation,
                                java.util.UUID userId,
                                Map<String, Object> payload,
                                String idempotencyKey) {

        if (outboxRepository.existsByIdempotencyKey(idempotencyKey)) {
            log.debug("Skipping duplicate calendar op {}", idempotencyKey);
            return;
        }

        outboxRepository.save(OutboxEntry.calendar(
                operation.name(), userId.toString(), payload, idempotencyKey));
    }

    public enum CalendarOperation {
        CREATE_EVENT,
        UPDATE_EVENT,
        DELETE_EVENT
    }
}
