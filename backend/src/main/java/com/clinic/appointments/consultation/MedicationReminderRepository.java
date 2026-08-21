package com.clinic.appointments.consultation;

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

public interface MedicationReminderRepository extends JpaRepository<MedicationReminder, UUID> {

    /**
     * Claims reminders that are due.
     *
     * Same {@code FOR UPDATE SKIP LOCKED} approach as the notification outbox,
     * for the same reason: several application instances can poll concurrently
     * and each takes only what the others have not locked, with no external
     * scheduler lock required.
     */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @QueryHints(@QueryHint(name = "jakarta.persistence.lock.timeout", value = "-2"))
    @Query("""
            SELECT r FROM MedicationReminder r
            JOIN FETCH r.prescription rx
            JOIN FETCH rx.consultation c
            JOIN FETCH c.appointment a
            JOIN FETCH a.doctor d
            JOIN FETCH d.user
            JOIN FETCH r.patient p
            JOIN FETCH p.user
            WHERE r.status = :status
              AND r.scheduledAt <= :now
            ORDER BY r.scheduledAt ASC
            """)
    List<MedicationReminder> claimDue(@Param("status") MedicationReminder.Status status,
                                      @Param("now") Instant now,
                                      Pageable pageable);

    List<MedicationReminder> findByPrescriptionIdAndStatus(UUID prescriptionId,
                                                           MedicationReminder.Status status);

    long countByStatus(MedicationReminder.Status status);

    @Query("""
            SELECT COUNT(r) FROM MedicationReminder r
            WHERE r.prescription.consultation.id = :consultationId
              AND r.status = :status
            """)
    long countForConsultation(@Param("consultationId") UUID consultationId,
                              @Param("status") MedicationReminder.Status status);
}
