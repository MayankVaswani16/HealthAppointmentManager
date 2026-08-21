package com.clinic.appointments.consultation;

import com.clinic.appointments.common.security.AuthenticatedUser;
import com.clinic.appointments.consultation.dto.ConsultationDtos.ConsultationView;
import com.clinic.appointments.consultation.dto.ConsultationDtos.PatientVisitSummary;
import com.clinic.appointments.consultation.dto.ConsultationDtos.RecordConsultationRequest;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.UUID;

/**
 * Consultation endpoints, split by audience.
 *
 * The doctor-facing routes sit under {@code /doctor-portal} so the existing
 * ROLE_DOCTOR rule covers them; the patient route sits under
 * {@code /appointments} alongside the rest of the patient flow. Ownership is
 * checked in the service in both cases, because being a doctor is not the same
 * as being <em>this</em> patient's doctor.
 */
@Tag(name = "Consultations", description = "Post-visit notes, prescriptions and patient summaries")
@RestController
@RequestMapping("/api/v1")
@RequiredArgsConstructor
public class ConsultationController {

    private final ConsultationService consultationService;

    @Operation(summary = "Record clinical notes and prescriptions for a completed visit")
    @PostMapping("/doctor-portal/appointments/{appointmentId}/consultation")
    public ResponseEntity<ConsultationView> record(
            @AuthenticationPrincipal AuthenticatedUser caller,
            @PathVariable UUID appointmentId,
            @Valid @RequestBody RecordConsultationRequest request) {

        return ResponseEntity.status(HttpStatus.CREATED)
                .body(consultationService.recordConsultation(caller.id(), appointmentId, request));
    }

    @Operation(summary = "The doctor view of a recorded consultation")
    @GetMapping("/doctor-portal/appointments/{appointmentId}/consultation")
    public ConsultationView forDoctor(
            @AuthenticationPrincipal AuthenticatedUser caller,
            @PathVariable UUID appointmentId) {
        return consultationService.forDoctor(caller.id(), appointmentId);
    }

    @Operation(summary = "Retry AI summary generation after a fallback")
    @PostMapping("/doctor-portal/appointments/{appointmentId}/consultation/regenerate-summary")
    public ConsultationView regenerateSummary(
            @AuthenticationPrincipal AuthenticatedUser caller,
            @PathVariable UUID appointmentId) {
        return consultationService.regenerateSummary(caller.id(), appointmentId);
    }

    @Operation(summary = "The patient-friendly summary of their own visit")
    @GetMapping("/appointments/{appointmentId}/summary")
    public PatientVisitSummary forPatient(
            @AuthenticationPrincipal AuthenticatedUser caller,
            @PathVariable UUID appointmentId) {
        return consultationService.forPatient(caller.id(), appointmentId);
    }
}
