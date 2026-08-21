package com.clinic.appointments.appointment;

import com.clinic.appointments.appointment.dto.BookingDtos.AppointmentSummary;
import com.clinic.appointments.appointment.dto.BookingDtos.CancelRequest;
import com.clinic.appointments.appointment.dto.BookingDtos.ConfirmBookingRequest;
import com.clinic.appointments.appointment.dto.BookingDtos.HoldSlotRequest;
import com.clinic.appointments.appointment.dto.BookingDtos.HoldSlotResponse;
import com.clinic.appointments.appointment.dto.BookingDtos.RescheduleRequest;
import com.clinic.appointments.common.security.AuthenticatedUser;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.UUID;

/**
 * Patient booking flow.
 *
 * Two steps by design. Holding first means the slot is off the market while the
 * patient fills in the symptom form, so nobody spends five minutes typing only
 * to be told the slot went.
 */
@Tag(name = "Appointments", description = "Patient booking: hold, confirm, reschedule, cancel")
@RestController
@RequestMapping("/api/v1/appointments")
@RequiredArgsConstructor
public class AppointmentController {

    private final BookingService bookingService;
    private final AppointmentRepository appointmentRepository;

    @Operation(summary = "Step 1: reserve a slot for a short window")
    @PostMapping("/hold")
    public ResponseEntity<HoldSlotResponse> hold(
            @AuthenticationPrincipal AuthenticatedUser caller,
            @Valid @RequestBody HoldSlotRequest request) {

        Appointment held = bookingService.holdSlot(
                request.doctorId(), caller.id(), request.startsAt());
        return ResponseEntity.status(HttpStatus.CREATED).body(HoldSlotResponse.from(held));
    }

    @Operation(summary = "Step 2: submit symptoms and confirm the booking")
    @PostMapping("/{appointmentId}/confirm")
    public AppointmentSummary confirm(
            @AuthenticationPrincipal AuthenticatedUser caller,
            @PathVariable UUID appointmentId,
            @Valid @RequestBody ConfirmBookingRequest request) {

        return AppointmentSummary.from(
                bookingService.confirmBooking(appointmentId, caller.id(), request));
    }

    @Operation(summary = "Cancel an appointment")
    @PostMapping("/{appointmentId}/cancel")
    public AppointmentSummary cancel(
            @AuthenticationPrincipal AuthenticatedUser caller,
            @PathVariable UUID appointmentId,
            @RequestBody(required = false) CancelRequest request) {

        String note = request == null ? null : request.note();
        return AppointmentSummary.from(
                bookingService.cancel(appointmentId, caller.id(), caller.role(), note));
    }

    @Operation(summary = "Move an appointment to a different slot")
    @PostMapping("/{appointmentId}/reschedule")
    public AppointmentSummary reschedule(
            @AuthenticationPrincipal AuthenticatedUser caller,
            @PathVariable UUID appointmentId,
            @Valid @RequestBody RescheduleRequest request) {

        return AppointmentSummary.from(
                bookingService.reschedule(appointmentId, caller.id(), request.newStartsAt()));
    }

    @Operation(summary = "The signed-in patient appointment history")
    @GetMapping("/mine")
    @Transactional(readOnly = true)
    public Page<AppointmentSummary> mine(
            @AuthenticationPrincipal AuthenticatedUser caller,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "20") int size) {

        int safeSize = Math.min(Math.max(size, 1), 100);
        return appointmentRepository
                .findForPatientUser(caller.id(), PageRequest.of(Math.max(page, 0), safeSize))
                .map(AppointmentSummary::from);
    }
}
