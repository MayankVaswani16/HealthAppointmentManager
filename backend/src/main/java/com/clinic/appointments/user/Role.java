package com.clinic.appointments.user;

/** The three portals the brief calls for. Stored as a string in the users table. */
public enum Role {
    PATIENT,
    DOCTOR,
    ADMIN;

    /** Spring Security expects authorities to carry the ROLE_ prefix. */
    public String authority() {
        return "ROLE_" + name();
    }
}
