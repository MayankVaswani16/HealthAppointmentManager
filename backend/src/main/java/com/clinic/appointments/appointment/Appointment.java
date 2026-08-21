package com.clinic.appointments.appointment;

import com.clinic.appointments.common.domain.Auditable;
import com.clinic.appointments.common.exception.AppException;
import com.clinic.appointments.common.exception.ErrorCode;
import com.clinic.appointments.doctor.DoctorProfile;
import com.clinic.appointments.patient.PatientProfile;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.FetchType;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Table;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

import java.time.Duration;
import java.time.Instant;
import java.util.UUID;

/**
 * The central entity.
 *
 * State transitions live here rather than in the service, so an invalid move
 * (confirming a cancelled appointment, cancelling a completed one) is impossible
 * to express regardless of which caller is holding the object.
 */
@Getter
@Entity
@Table(name = "appointments")
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class Appointment extends Auditable {

    @Id
    @GeneratedValue
    @Column(name = "id", nullable = false, updatable = false)
    private UUID id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "doctor_id", nullable = false)
    private DoctorProfile doctor;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "patient_id", nullable = false)
    private PatientProfile patient;

    @Column(name = "starts_at", nullable = false)
    private Instant startsAt;

    @Column(name = "ends_at", nullable = false)
    private Instant endsAt;

    @Enumerated(EnumType.STRING)
    @Column(name = "status", nullable = false)
    private AppointmentStatus status;

    @Column(name = "hold_expires_at")
    private Instant holdExpiresAt;

    @Setter
    @Column(name = "reason_for_visit")
    private String reasonForVisit;

    @Enumerated(EnumType.STRING)
    @Column(name = "cancellation_reason")
    private CancellationReason cancellationReason;

    @Column(name = "cancellation_note")
    private String cancellationNote;

    @Column(name = "cancelled_at")
    private Instant cancelledAt;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "rescheduled_from_id")
    private Appointment rescheduledFrom;

    @Setter
    @Column(name = "google_event_id_patient")
    private String googleEventIdPatient;

    @Setter
    @Column(name = "google_event_id_doctor")
    private String googleEventIdDoctor;

    // -----------------------------------------------------------------
    // Construction
    // -----------------------------------------------------------------

    /**
     * Creates a slot reservation. The row is inserted in HELD state, which is
     * what makes it collide with the partial unique index and lock the slot
     * against other bookers immediately, before the patient has filled in
     * anything.
     */
    public static Appointment hold(DoctorProfile doctor, PatientProfile patient,
                                   Instant startsAt, Duration duration, Duration holdFor) {
        Appointment appointment = new Appointment();
        appointment.doctor = doctor;
        appointment.patient = patient;
        appointment.startsAt = startsAt;
        appointment.endsAt = startsAt.plus(duration);
        appointment.status = AppointmentStatus.HELD;
        appointment.holdExpiresAt = Instant.now().plus(holdFor);
        return appointment;
    }

    // -----------------------------------------------------------------
    // Transitions
    // -----------------------------------------------------------------

    /**
     * Promotes a hold to a real booking.
     *
     * The expiry is re-checked here even though a sweeper also runs, because the
     * sweeper is periodic: without this check a patient could confirm a hold
     * that expired 30 seconds ago but has not been swept yet.
     */
    public void confirm() {
        requireStatus(AppointmentStatus.HELD);
        if (holdExpiresAt != null && holdExpiresAt.isBefore(Instant.now())) {
            throw new AppException(ErrorCode.HOLD_EXPIRED);
        }
        this.status = AppointmentStatus.CONFIRMED;
        this.holdExpiresAt = null;
    }

    public void cancel(CancellationReason reason, String note) {
        if (status.isTerminal()) {
            throw new AppException(ErrorCode.INVALID_STATE_TRANSITION,
                    "Appointment is already " + status.name().toLowerCase());
        }
        this.status = AppointmentStatus.CANCELLED;
        this.cancellationReason = reason;
        this.cancellationNote = note;
        this.cancelledAt = Instant.now();
        this.holdExpiresAt = null;
    }

    public void complete() {
        requireStatus(AppointmentStatus.CONFIRMED);
        this.status = AppointmentStatus.COMPLETED;
    }

    public void markNoShow() {
        requireStatus(AppointmentStatus.CONFIRMED);
        this.status = AppointmentStatus.NO_SHOW;
    }

    public void linkRescheduledFrom(Appointment previous) {
        this.rescheduledFrom = previous;
    }

    // -----------------------------------------------------------------
    // Queries
    // -----------------------------------------------------------------

    public boolean isLive() {
        return status.isLive();
    }

    public boolean isHoldExpired() {
        return status == AppointmentStatus.HELD
                && holdExpiresAt != null
                && holdExpiresAt.isBefore(Instant.now());
    }

    public boolean belongsToPatientUser(UUID userId) {
        return patient.getUser().getId().equals(userId);
    }

    public boolean belongsToDoctorUser(UUID userId) {
        return doctor.getUser().getId().equals(userId);
    }

    private void requireStatus(AppointmentStatus expected) {
        if (this.status != expected) {
            throw new AppException(ErrorCode.INVALID_STATE_TRANSITION,
                    "Expected appointment to be " + expected.name().toLowerCase()
                            + " but it is " + status.name().toLowerCase());
        }
    }
}
