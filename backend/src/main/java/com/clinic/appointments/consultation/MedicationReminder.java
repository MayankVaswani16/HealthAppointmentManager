package com.clinic.appointments.consultation;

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

import java.time.Instant;
import java.util.UUID;

/**
 * One scheduled dose reminder.
 *
 * <p>Materialised up front, one row per dose, when the prescription is written.
 * The alternative — computing due reminders on the fly from the prescription
 * each time the scheduler ticks — was rejected because it makes "has this
 * particular dose already been sent?" impossible to answer without a second
 * ledger anyway, and because a unique key on (prescription, scheduled_at) gives
 * idempotency for free: a re-run cannot double-insert.
 *
 * <p>Cancelling a prescription cancels its pending reminders rather than
 * deleting them, so the history of what was scheduled survives.
 */
@Getter
@Entity
@Table(name = "medication_reminders")
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class MedicationReminder {

    public enum Status { PENDING, DISPATCHED, CANCELLED }

    @Id
    @GeneratedValue
    @Column(name = "id", nullable = false, updatable = false)
    private UUID id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "prescription_id", nullable = false)
    private Prescription prescription;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "patient_id", nullable = false)
    private PatientProfile patient;

    @Column(name = "scheduled_at", nullable = false)
    private Instant scheduledAt;

    @Enumerated(EnumType.STRING)
    @Column(name = "status", nullable = false)
    private Status status = Status.PENDING;

    @Column(name = "dispatched_at")
    private Instant dispatchedAt;

    public static MedicationReminder scheduled(Prescription prescription,
                                               PatientProfile patient,
                                               Instant scheduledAt) {
        MedicationReminder reminder = new MedicationReminder();
        reminder.prescription = prescription;
        reminder.patient = patient;
        reminder.scheduledAt = scheduledAt;
        reminder.status = Status.PENDING;
        return reminder;
    }

    public void markDispatched() {
        this.status = Status.DISPATCHED;
        this.dispatchedAt = Instant.now();
    }

    public void cancel() {
        if (this.status == Status.PENDING) {
            this.status = Status.CANCELLED;
        }
    }
}
