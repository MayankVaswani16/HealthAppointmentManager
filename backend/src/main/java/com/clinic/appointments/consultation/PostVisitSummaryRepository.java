package com.clinic.appointments.consultation;

import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Optional;
import java.util.UUID;

public interface PostVisitSummaryRepository extends JpaRepository<PostVisitSummary, UUID> {

    Optional<PostVisitSummary> findByConsultationId(UUID consultationId);

    boolean existsByConsultationId(UUID consultationId);
}
