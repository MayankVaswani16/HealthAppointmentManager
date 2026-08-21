package com.clinic.appointments.symptom;

import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Optional;
import java.util.UUID;

public interface SymptomSubmissionRepository extends JpaRepository<SymptomSubmission, UUID> {

    Optional<SymptomSubmission> findByAppointmentId(UUID appointmentId);

    boolean existsByAppointmentId(UUID appointmentId);
}
