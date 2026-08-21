package com.clinic.appointments.appointment;

/**
 * Why an appointment stopped being live.
 *
 * Kept distinct from a free-text note because the reason drives behaviour: a
 * DOCTOR_LEAVE cancellation triggers an apologetic email with alternative slots,
 * while a HOLD_EXPIRED one is silent housekeeping the patient never sees.
 */
public enum CancellationReason {

    PATIENT_REQUEST,

    /** Admin marked the doctor on leave for a date that already had bookings. */
    DOCTOR_LEAVE,

    /** The patient abandoned the booking flow and the hold timed out. */
    HOLD_EXPIRED,

    /** Superseded by a new appointment; the replacement links back via rescheduledFrom. */
    RESCHEDULED,

    ADMIN_ACTION;

    /** Whether the patient should be told. Expired holds are not worth an email. */
    public boolean warrantsPatientNotification() {
        return this != HOLD_EXPIRED;
    }
}
