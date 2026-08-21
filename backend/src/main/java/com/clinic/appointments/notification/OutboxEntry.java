package com.clinic.appointments.notification;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

import java.time.Duration;
import java.time.Instant;
import java.util.Map;
import java.util.UUID;

/**
 * A side effect that has been decided but not yet performed.
 *
 * This is the transactional outbox pattern, and it is the answer to the
 * notification-reliability requirement. Booking an appointment writes the
 * appointment row and one of these in the same transaction. If the transaction
 * commits, the notification will eventually be delivered; if it rolls back,
 * neither exists. At no point does an SMTP or Google outage decide whether a
 * booking succeeds.
 *
 * The alternative — calling the mail server inside the booking transaction —
 * fails in both directions: a slow SMTP server holds a database transaction
 * open, and a failed send either loses the notification or rolls back a
 * perfectly valid booking.
 */
@Getter
@Entity
@Table(name = "notification_outbox")
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class OutboxEntry {

    public enum Channel { EMAIL, CALENDAR }

    public enum Status {
        /** Waiting to be picked up, or waiting out a backoff before a retry. */
        PENDING,
        SENT,
        /** A single attempt failed; still has attempts remaining. */
        FAILED,
        /** Out of attempts. Needs a human, and stays visible for exactly that reason. */
        DEAD
    }

    @Id
    @GeneratedValue
    @Column(name = "id", nullable = false, updatable = false)
    private UUID id;

    @Enumerated(EnumType.STRING)
    @Column(name = "channel", nullable = false)
    private Channel channel;

    @Column(name = "template_key", nullable = false)
    private String templateKey;

    @Column(name = "recipient", nullable = false)
    private String recipient;

    @Column(name = "subject")
    private String subject;

    /**
     * Everything the template needs, captured at enqueue time.
     *
     * Deliberately a snapshot rather than an appointment id to re-read later: if
     * the appointment is cancelled and rewritten before the worker runs, the
     * email should still say what was true when it was triggered.
     */
    @JdbcTypeCode(SqlTypes.JSON)
    @Column(name = "payload", nullable = false)
    private Map<String, Object> payload;

    @Enumerated(EnumType.STRING)
    @Column(name = "status", nullable = false)
    private Status status = Status.PENDING;

    @Column(name = "attempts", nullable = false)
    private int attempts;

    @Column(name = "next_attempt_at", nullable = false)
    private Instant nextAttemptAt;

    @Column(name = "last_error")
    private String lastError;

    /**
     * Makes delivery idempotent. A worker that sends successfully and then dies
     * before committing the status change will find the row still PENDING on
     * restart; the unique key is what stops a duplicate row being enqueued for
     * the same logical event in the first place.
     */
    @Column(name = "idempotency_key", nullable = false, unique = true)
    private String idempotencyKey;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    @Column(name = "dispatched_at")
    private Instant dispatchedAt;

    public static OutboxEntry email(String templateKey, String recipient, String subject,
                                    Map<String, Object> payload, String idempotencyKey) {
        OutboxEntry entry = new OutboxEntry();
        entry.channel = Channel.EMAIL;
        entry.templateKey = templateKey;
        entry.recipient = recipient;
        entry.subject = subject;
        entry.payload = payload;
        entry.idempotencyKey = idempotencyKey;
        entry.status = Status.PENDING;
        entry.attempts = 0;
        entry.nextAttemptAt = Instant.now();
        entry.createdAt = Instant.now();
        return entry;
    }

    public static OutboxEntry calendar(String templateKey, String recipientUserId,
                                       Map<String, Object> payload, String idempotencyKey) {
        OutboxEntry entry = email(templateKey, recipientUserId, null, payload, idempotencyKey);
        entry.channel = Channel.CALENDAR;
        return entry;
    }

    public void markSent() {
        this.status = Status.SENT;
        this.dispatchedAt = Instant.now();
        this.lastError = null;
    }

    /**
     * Records a failed attempt and schedules the next one, or gives up.
     *
     * The error text is truncated because a stack trace from a mail library can
     * easily exceed the column width, and losing the tail of a message is
     * better than failing the bookkeeping write that records the failure.
     */
    public void recordFailure(String error, Duration backoff, int maxAttempts) {
        this.attempts += 1;
        this.lastError = truncate(error, 1000);
        if (this.attempts >= maxAttempts) {
            this.status = Status.DEAD;
        } else {
            this.status = Status.PENDING;
            this.nextAttemptAt = Instant.now().plus(backoff);
        }
    }

    private static String truncate(String value, int max) {
        if (value == null) {
            return null;
        }
        return value.length() <= max ? value : value.substring(0, max - 3) + "...";
    }
}
