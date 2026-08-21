package com.clinic.appointments.llm;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface PreVisitSummaryRepository extends JpaRepository<PreVisitSummary, UUID> {

    Optional<PreVisitSummary> findByAppointmentId(UUID appointmentId);

    boolean existsByAppointmentId(UUID appointmentId);

    /**
     * Batch lookup for the doctor day view. A full clinic day is easily thirty
     * appointments, and this is the first screen a doctor opens each morning, so
     * it fetches every summary in one query rather than one per row.
     */
    @Query("SELECT s FROM PreVisitSummary s WHERE s.appointment.id IN :appointmentIds")
    List<PreVisitSummary> findByAppointmentIdIn(
            @Param("appointmentIds") Collection<UUID> appointmentIds);
}
