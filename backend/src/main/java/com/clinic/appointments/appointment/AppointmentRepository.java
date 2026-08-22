package com.clinic.appointments.appointment;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface AppointmentRepository extends JpaRepository<Appointment, UUID> {

    /**
     * Serialises concurrent bookers for one doctor and slot.
     *
     * This is the first of three defences against double-booking. Without it,
     * fifty simultaneous requests would all pass validation, all attempt an
     * insert, and forty-nine would take a constraint violation. That still
     * yields a correct outcome, but it burns a transaction rollback per loser
     * and produces noisy logs. The advisory lock makes them queue instead.
     *
     * The lock is transaction scoped, so it releases automatically on commit or
     * rollback with no unlock call to forget. hashtextextended collapses the
     * doctor and slot into the single bigint the lock function takes.
     */
    @Query(value = """
            SELECT pg_advisory_xact_lock(
                hashtextextended(CAST(:doctorId AS text) || ':' || CAST(:slotEpoch AS text), 0))
            """, nativeQuery = true)
    void acquireSlotLock(@Param("doctorId") UUID doctorId, @Param("slotEpoch") long slotEpoch);

    /** Live appointments for a doctor inside a window, used by the availability engine. */
    @Query("""
            SELECT a FROM Appointment a
            WHERE a.doctor.id = :doctorId
              AND a.status IN (com.clinic.appointments.appointment.AppointmentStatus.HELD,
                               com.clinic.appointments.appointment.AppointmentStatus.CONFIRMED)
              AND a.startsAt < :to
              AND a.endsAt > :from
            ORDER BY a.startsAt
            """)
    List<Appointment> findLiveInWindow(@Param("doctorId") UUID doctorId,
                                       @Param("from") Instant from,
                                       @Param("to") Instant to);

    /** Confirmed appointments a doctor-leave cancellation has to sweep up. */
    @Query("""
            SELECT a FROM Appointment a
            JOIN FETCH a.patient p
            JOIN FETCH p.user
            JOIN FETCH a.doctor d
            JOIN FETCH d.user
            WHERE a.doctor.id = :doctorId
              AND a.status IN (com.clinic.appointments.appointment.AppointmentStatus.HELD,
                               com.clinic.appointments.appointment.AppointmentStatus.CONFIRMED)
              AND a.startsAt >= :from
              AND a.startsAt < :to
            ORDER BY a.startsAt
            """)
    List<Appointment> findLiveForCancellation(@Param("doctorId") UUID doctorId,
                                              @Param("from") Instant from,
                                              @Param("to") Instant to);

    /**
     * Holds that have timed out. Batched by the sweeper, which is the safety net
     * behind the per-hold expiry check in Appointment.confirm.
     */
    @Query("""
            SELECT a FROM Appointment a
            WHERE a.status = com.clinic.appointments.appointment.AppointmentStatus.HELD
              AND a.holdExpiresAt < :now
            """)
    List<Appointment> findExpiredHolds(@Param("now") Instant now, Pageable pageable);

    @Query("""
            SELECT a FROM Appointment a
            JOIN FETCH a.doctor d
            JOIN FETCH d.user
            WHERE a.patient.user.id = :userId
            ORDER BY a.startsAt DESC
            """)
    Page<Appointment> findForPatientUser(@Param("userId") UUID userId, Pageable pageable);

    @Query("""
            SELECT a FROM Appointment a
            JOIN FETCH a.patient p
            JOIN FETCH p.user
            WHERE a.doctor.user.id = :userId
              AND a.startsAt >= :from
              AND a.startsAt < :to
            ORDER BY a.startsAt
            """)
    List<Appointment> findForDoctorUserBetween(@Param("userId") UUID userId,
                                               @Param("from") Instant from,
                                               @Param("to") Instant to);

    @Query("""
            SELECT a FROM Appointment a
            JOIN FETCH a.doctor d
            JOIN FETCH d.user
            JOIN FETCH a.patient p
            JOIN FETCH p.user
            WHERE a.id = :id
            """)
    Optional<Appointment> findByIdWithParties(@Param("id") UUID id);

    /**
     * Confirmed appointments starting inside a window, for the reminder job.
     * Kept narrow so the partial index on starts_at can serve it.
     */
    @Query("""
            SELECT a FROM Appointment a
            JOIN FETCH a.patient p
            JOIN FETCH p.user
            JOIN FETCH a.doctor d
            JOIN FETCH d.user
            WHERE a.status = com.clinic.appointments.appointment.AppointmentStatus.CONFIRMED
              AND a.startsAt >= :from
              AND a.startsAt < :to
            """)
    List<Appointment> findConfirmedStartingBetween(@Param("from") Instant from,
                                                   @Param("to") Instant to);

    /** Used by tests and admin tooling to assert the no-double-booking invariant. */
    @Query("""
            SELECT COUNT(a) FROM Appointment a
            WHERE a.doctor.id = :doctorId
              AND a.startsAt = :startsAt
              AND a.status IN (com.clinic.appointments.appointment.AppointmentStatus.HELD,
                               com.clinic.appointments.appointment.AppointmentStatus.CONFIRMED)
            """)
    long countLiveAt(@Param("doctorId") UUID doctorId, @Param("startsAt") Instant startsAt);

    /** Any appointment ever booked with this doctor, whatever its status. */
    long countByDoctorId(UUID doctorId);
}
