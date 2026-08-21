package com.clinic.appointments.consultation;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.Optional;
import java.util.UUID;

public interface ConsultationRepository extends JpaRepository<Consultation, UUID> {

    Optional<Consultation> findByAppointmentId(UUID appointmentId);

    boolean existsByAppointmentId(UUID appointmentId);

    /**
     * Loads the consultation with its prescriptions and both parties in one go.
     * Used by the summary generator and the patient-facing view, neither of
     * which can afford a lazy-loading failure outside a transaction.
     */
    @Query("""
            SELECT c FROM Consultation c
            LEFT JOIN FETCH c.prescriptions
            JOIN FETCH c.appointment a
            JOIN FETCH a.patient p
            JOIN FETCH p.user
            JOIN FETCH a.doctor d
            JOIN FETCH d.user
            WHERE c.id = :id
            """)
    Optional<Consultation> findByIdWithDetail(@Param("id") UUID id);

    @Query("""
            SELECT c FROM Consultation c
            LEFT JOIN FETCH c.prescriptions
            JOIN FETCH c.appointment a
            JOIN FETCH a.patient p
            JOIN FETCH p.user
            JOIN FETCH a.doctor d
            JOIN FETCH d.user
            WHERE c.appointment.id = :appointmentId
            """)
    Optional<Consultation> findByAppointmentIdWithDetail(@Param("appointmentId") UUID appointmentId);
}
