package com.clinic.appointments.doctor;

import com.clinic.appointments.doctor.dto.DoctorDtos.CreateDoctorRequest;
import com.clinic.appointments.doctor.dto.DoctorDtos.CreateLeaveRequest;
import com.clinic.appointments.doctor.dto.DoctorDtos.DoctorDetail;
import com.clinic.appointments.doctor.dto.DoctorDtos.DoctorSummary;
import com.clinic.appointments.doctor.dto.DoctorDtos.LeaveCreatedResponse;
import com.clinic.appointments.doctor.dto.DoctorDtos.LeaveView;
import com.clinic.appointments.doctor.dto.DoctorDtos.SetWorkingHoursRequest;
import com.clinic.appointments.doctor.dto.DoctorDtos.UpdateDoctorRequest;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Admin-only doctor administration.
 *
 * The whole path is gated to ROLE_ADMIN by SecurityConfig, so no method here
 * repeats the check.
 */
@Tag(name = "Admin - Doctors", description = "Doctor profiles, schedules and leave")
@RestController
@RequestMapping("/api/v1/admin/doctors")
@RequiredArgsConstructor
public class AdminDoctorController {

    private final DoctorService doctorService;

    /**
     * Every doctor, deactivated ones included.
     *
     * The public {@code GET /doctors} hides inactive profiles by design; the admin
     * console needs them visible, or deactivating a doctor would remove the only
     * route to reactivating them.
     */
    @Operation(summary = "All doctors, including deactivated")
    @GetMapping
    public List<DoctorSummary> list() {
        return doctorService.listAll();
    }

    @Operation(summary = "Create a doctor account and profile")
    @PostMapping
    public ResponseEntity<DoctorDetail> create(@Valid @RequestBody CreateDoctorRequest request) {
        return ResponseEntity.status(HttpStatus.CREATED).body(doctorService.createDoctor(request));
    }

    @Operation(summary = "Update a doctor profile. Omitted fields are left unchanged.")
    @PatchMapping("/{doctorId}")
    public DoctorDetail update(@PathVariable UUID doctorId,
                               @Valid @RequestBody UpdateDoctorRequest request) {
        return doctorService.updateDoctor(doctorId, request);
    }

    @Operation(summary = "Replace the weekly working-hours template")
    @PutMapping("/{doctorId}/working-hours")
    public DoctorDetail setWorkingHours(@PathVariable UUID doctorId,
                                        @Valid @RequestBody SetWorkingHoursRequest request) {
        return doctorService.setWorkingHours(doctorId, request);
    }

    /**
     * How many appointments marking this date as leave would cancel.
     * Intended to back a confirmation dialog before the destructive call below.
     */
    @Operation(summary = "Preview how many appointments a leave day would cancel")
    @GetMapping("/{doctorId}/leave/preview")
    public Map<String, Object> previewLeave(
            @PathVariable UUID doctorId,
            @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate date) {

        int affected = doctorService.previewLeaveImpact(doctorId, date);
        return Map.of(
                "date", date.toString(),
                "appointmentsToCancel", affected,
                "destructive", affected > 0);
    }

    @Operation(summary = "Mark a leave day. Cancels and notifies affected patients.")
    @PostMapping("/{doctorId}/leave")
    public ResponseEntity<LeaveCreatedResponse> markLeave(
            @PathVariable UUID doctorId,
            @Valid @RequestBody CreateLeaveRequest request) {
        return ResponseEntity.status(HttpStatus.CREATED)
                .body(doctorService.markLeave(doctorId, request));
    }

    @Operation(summary = "List recorded leave days in a range")
    @GetMapping("/{doctorId}/leave")
    public List<LeaveView> listLeave(
            @PathVariable UUID doctorId,
            @RequestParam(required = false)
            @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
            @RequestParam(required = false)
            @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to) {

        LocalDate start = from != null ? from : LocalDate.now();
        LocalDate end = to != null ? to : start.plusMonths(3);
        return doctorService.listLeave(doctorId, start, end).stream().map(LeaveView::from).toList();
    }

    @Operation(summary = "Remove a leave day. Already-cancelled appointments are not reinstated.")
    @DeleteMapping("/{doctorId}/leave")
    public ResponseEntity<Void> removeLeave(
            @PathVariable UUID doctorId,
            @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate date) {
        doctorService.removeLeave(doctorId, date);
        return ResponseEntity.noContent().build();
    }

    /**
     * Permanently deletes a doctor who has never been booked.
     *
     * Returns 409 for anyone with appointment history — those are clinical records,
     * and the right action there is to deactivate via PATCH, which hides the doctor
     * from patients without destroying anything.
     */
    @Operation(summary = "Delete a doctor. Only possible when they have no appointment history.")
    @DeleteMapping("/{doctorId}")
    public ResponseEntity<Void> delete(@PathVariable UUID doctorId) {
        doctorService.deleteDoctor(doctorId);
        return ResponseEntity.noContent().build();
    }
}
