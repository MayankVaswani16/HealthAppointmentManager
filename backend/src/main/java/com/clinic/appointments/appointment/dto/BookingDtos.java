package com.clinic.appointments.appointment.dto;

import com.clinic.appointments.appointment.Appointment;
import com.clinic.appointments.appointment.AppointmentStatus;
import com.clinic.appointments.appointment.CancellationReason;
import com.clinic.appointments.symptom.SymptomSubmission;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

import java.time.Instant;
import java.util.UUID;

public final class BookingDtos {

    private BookingDtos() {
    }

    /** Step one: reserve the slot before the patient starts filling anything in. */
    public record HoldSlotRequest(
            @NotNull UUID doctorId,
            @NotNull Instant startsAt
    ) {}

    public record HoldSlotResponse(
            UUID appointmentId,
            UUID doctorId,
            String doctorName,
            Instant startsAt,
            Instant endsAt,
            Instant holdExpiresAt,
            long holdSecondsRemaining
    ) {
        public static HoldSlotResponse from(Appointment appointment) {
            long remaining = appointment.getHoldExpiresAt() == null ? 0
                    : Math.max(0, java.time.Duration.between(
                            Instant.now(), appointment.getHoldExpiresAt()).getSeconds());
            return new HoldSlotResponse(
                    appointment.getId(),
                    appointment.getDoctor().getId(),
                    appointment.getDoctor().getUser().getFullName(),
                    appointment.getStartsAt(),
                    appointment.getEndsAt(),
                    appointment.getHoldExpiresAt(),
                    remaining);
        }
    }

    /**
     * Step two: the symptom form, submitted as part of confirming.
     *
     * Combining them is deliberate — the brief requires symptoms before
     * confirmation, and a single call means there is no window in which a
     * confirmed appointment exists with no clinical context attached.
     */
    public record ConfirmBookingRequest(
            @Size(max = 500) String reasonForVisit,
            @Valid @NotNull SymptomFormRequest symptoms
    ) {}

    public record SymptomFormRequest(
            @NotBlank @Size(max = 4000, message = "Please keep the description under 4000 characters")
            String description,
            @Min(0) @Max(3650) Integer durationDays,
            SymptomSubmission.Severity severity,
            @Size(max = 2000) String existingConditions,
            @Size(max = 2000) String currentMedications,
            @Size(max = 2000) String allergies
    ) {}

    public record CancelRequest(
            @Size(max = 500) String note
    ) {}

    public record RescheduleRequest(
            @NotNull Instant newStartsAt
    ) {}

    /** Summary view used in list screens for both portals. */
    public record AppointmentSummary(
            UUID id,
            UUID doctorId,
            String doctorName,
            String specialisation,
            UUID patientId,
            String patientName,
            Instant startsAt,
            Instant endsAt,
            AppointmentStatus status,
            CancellationReason cancellationReason,
            String reasonForVisit
    ) {
        public static AppointmentSummary from(Appointment a) {
            return new AppointmentSummary(
                    a.getId(),
                    a.getDoctor().getId(),
                    a.getDoctor().getUser().getFullName(),
                    a.getDoctor().getSpecialisation(),
                    a.getPatient().getId(),
                    a.getPatient().getUser().getFullName(),
                    a.getStartsAt(),
                    a.getEndsAt(),
                    a.getStatus(),
                    a.getCancellationReason(),
                    a.getReasonForVisit());
        }
    }
}
