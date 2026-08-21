package com.clinic.appointments.doctorportal;

import com.clinic.appointments.common.security.AuthenticatedUser;
import com.clinic.appointments.doctorportal.dto.DoctorPortalDtos.PreVisitBriefing;
import com.clinic.appointments.doctorportal.dto.DoctorPortalDtos.ScheduleEntry;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

/**
 * The doctor's own view. Gated to ROLE_DOCTOR by the path prefix in
 * SecurityConfig; per-appointment ownership is enforced in the service.
 */
@Tag(name = "Doctor portal", description = "Schedule and AI pre-visit briefings")
@RestController
@RequestMapping("/api/v1/doctor-portal")
@RequiredArgsConstructor
public class DoctorPortalController {

    private final DoctorPortalService doctorPortalService;

    @Operation(summary = "Appointments for a given day, defaulting to today")
    @GetMapping("/schedule")
    public List<ScheduleEntry> schedule(
            @AuthenticationPrincipal AuthenticatedUser caller,
            @RequestParam(required = false)
            @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate date) {

        return doctorPortalService.schedule(caller.id(), date != null ? date : LocalDate.now());
    }

    @Operation(summary = "Pre-visit briefing: the patient's own words plus the AI triage summary")
    @GetMapping("/appointments/{appointmentId}/pre-visit")
    public PreVisitBriefing preVisit(
            @AuthenticationPrincipal AuthenticatedUser caller,
            @PathVariable UUID appointmentId) {
        return doctorPortalService.preVisitBriefing(caller.id(), appointmentId);
    }

    @Operation(summary = "Retry AI summary generation after an earlier fallback")
    @PostMapping("/appointments/{appointmentId}/pre-visit/regenerate")
    public PreVisitBriefing regenerate(
            @AuthenticationPrincipal AuthenticatedUser caller,
            @PathVariable UUID appointmentId) {
        return doctorPortalService.regenerateSummary(caller.id(), appointmentId);
    }
}
