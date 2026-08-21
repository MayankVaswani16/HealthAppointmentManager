package com.clinic.appointments.appointment;

import java.util.EnumSet;
import java.util.Set;

/**
 * Lifecycle of an appointment.
 *
 * HELD and CONFIRMED are the two live states. That distinction matters well
 * beyond this enum: the database constraints that prevent double-booking are
 * partial indexes filtered on exactly these two values, so a cancelled
 * appointment stops occupying its slot the moment its status changes.
 */
public enum AppointmentStatus {

    /** Slot reserved while the patient completes the symptom form. Self-expires. */
    HELD,

    /** Booked and notified. */
    CONFIRMED,

    /** The visit happened and the doctor recorded notes. */
    COMPLETED,

    /** Cancelled by patient, doctor leave, admin, or hold expiry. */
    CANCELLED,

    /** Patient did not attend. */
    NO_SHOW;

    private static final Set<AppointmentStatus> LIVE = EnumSet.of(HELD, CONFIRMED);

    /** True when this status occupies the slot and blocks other bookings. */
    public boolean isLive() {
        return LIVE.contains(this);
    }

    public boolean isTerminal() {
        return this == COMPLETED || this == CANCELLED || this == NO_SHOW;
    }
}
