package com.clinic.appointments.notification;

import jakarta.persistence.LockModeType;
import jakarta.persistence.QueryHint;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.jpa.repository.QueryHints;
import org.springframework.data.repository.query.Param;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

public interface OutboxRepository extends JpaRepository<OutboxEntry, UUID> {

    /**
     * Claims a batch of due work.
     *
     * PESSIMISTIC_WRITE plus a lock timeout of -2 produces
     * {@code FOR UPDATE SKIP LOCKED} on PostgreSQL: rows already claimed by
     * another worker are stepped over rather than waited on. That is what makes
     * this safe to run on several instances at once with no ShedLock and no
     * other coordination — each dispatcher takes whatever is free.
     *
     * Without SKIP LOCKED a second instance would block on the first instance
     * batch, then process the very same rows, and send duplicate email.
     *
     * The status is bound as a parameter rather than written as a literal
     * because the enum is nested inside the entity, and a nested type is not
     * addressable in JPQL.
     */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @QueryHints(@QueryHint(name = "jakarta.persistence.lock.timeout", value = "-2"))
    @Query("""
            SELECT o FROM OutboxEntry o
            WHERE o.status = :status
              AND o.nextAttemptAt <= :now
            ORDER BY o.nextAttemptAt ASC
            """)
    List<OutboxEntry> claimDue(@Param("status") OutboxEntry.Status status,
                               @Param("now") Instant now,
                               Pageable pageable);

    boolean existsByIdempotencyKey(String idempotencyKey);

    /** Surfaced to admins: anything DEAD has exhausted its retries and needs a human. */
    List<OutboxEntry> findByStatusOrderByCreatedAtDesc(OutboxEntry.Status status, Pageable pageable);

    long countByStatus(OutboxEntry.Status status);
}
