package com.clinic.appointments.doctorportal;

import com.clinic.appointments.common.security.AuthenticatedUser;
import com.clinic.appointments.doctor.dto.DoctorDtos.CreateLeaveRequest;
import com.clinic.appointments.doctor.dto.DoctorDtos.LeaveCreatedResponse;
import com.clinic.appointments.doctorportal.dto.DoctorPortalDtos.LeaveEntry;
import com.clinic.appointments.doctorportal.dto.DoctorPortalDtos.LeaveImpact;
import com.clinic.appointments.doctorportal.dto.DoctorPortalDtos.PreVisitBriefing;
import com.clinic.appointments.doctorportal.dto.DoctorPortalDtos.ScheduleEntry;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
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

    @Operation(summary = "Days already booked off")
    @GetMapping("/leave")
    public List<LeaveEntry> leave(
            @AuthenticationPrincipal AuthenticatedUser caller,
            @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
            @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to) {
        return doctorPortalService.listOwnLeave(caller.id(), from, to);
    }

    /**
     * How many appointments taking this date off would cancel.
     *
     * Separate from the write so the UI can show the cost in a confirmation. It
     * changes nothing, so calling it repeatedly as the doctor picks dates is safe.
     */
    @Operation(summary = "How many appointments taking this date off would cancel")
    @GetMapping("/leave/impact")
    public LeaveImpact leaveImpact(
            @AuthenticationPrincipal AuthenticatedUser caller,
            @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate date) {
        return doctorPortalService.previewOwnLeave(caller.id(), date);
    }

    /**
     * Books the signed-in doctor off for a date.
     *
     * Destructive: every live appointment that day is cancelled and each patient
     * is emailed. The doctor comes from the token, not the request body, so this
     * cannot be used to book leave for someone else.
     */
    @Operation(summary = "Mark yourself on leave. Cancels that day and emails those patients.")
    @PostMapping("/leave")
    @ResponseStatus(HttpStatus.CREATED)
    public LeaveCreatedResponse markLeave(
            @AuthenticationPrincipal AuthenticatedUser caller,
            @Valid @RequestBody CreateLeaveRequest request) {
        return doctorPortalService.markOwnLeave(caller.id(), request);
    }
}
