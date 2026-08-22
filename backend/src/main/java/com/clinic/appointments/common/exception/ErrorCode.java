package com.clinic.appointments.common.exception;

import org.springframework.http.HttpStatus;

/**
 * Every failure the API can report, with its wire code and HTTP status in one
 * place. Clients branch on the code string, never on the human-readable message.
 */
public enum ErrorCode {

    // 400
    VALIDATION_FAILED(HttpStatus.BAD_REQUEST, "Request validation failed"),
    INVALID_REQUEST(HttpStatus.BAD_REQUEST, "Invalid request"),
    BOOKING_TOO_FAR_AHEAD(HttpStatus.BAD_REQUEST, "That date is beyond the booking window"),
    BOOKING_TOO_SOON(HttpStatus.BAD_REQUEST, "That appointment starts too soon to book"),
    SLOT_NOT_ON_GRID(HttpStatus.BAD_REQUEST, "That start time is not an available slot"),
    DOCTOR_NOT_WORKING(HttpStatus.BAD_REQUEST, "The doctor is not available at that time"),
    DOCTOR_ON_LEAVE(HttpStatus.BAD_REQUEST, "The doctor is on leave that day"),
    SYMPTOMS_ALREADY_SUBMITTED(HttpStatus.BAD_REQUEST, "Symptoms were already submitted"),
    CONSULTATION_ALREADY_RECORDED(HttpStatus.BAD_REQUEST, "This visit already has notes recorded"),

    // 401 / 403
    INVALID_CREDENTIALS(HttpStatus.UNAUTHORIZED, "Email or password is incorrect"),
    TOKEN_EXPIRED(HttpStatus.UNAUTHORIZED, "Session expired, please sign in again"),
    TOKEN_INVALID(HttpStatus.UNAUTHORIZED, "Invalid authentication token"),
    UNAUTHENTICATED(HttpStatus.UNAUTHORIZED, "Authentication required"),
    FORBIDDEN(HttpStatus.FORBIDDEN, "You do not have access to this resource"),

    // 404
    NOT_FOUND(HttpStatus.NOT_FOUND, "Resource not found"),

    // 409
    EMAIL_ALREADY_REGISTERED(HttpStatus.CONFLICT, "An account with that email already exists"),
    SLOT_ALREADY_TAKEN(HttpStatus.CONFLICT, "That slot was just taken, please pick another"),
    PATIENT_DOUBLE_BOOKED(HttpStatus.CONFLICT, "You already have an appointment at that time"),
    HOLD_EXPIRED(HttpStatus.CONFLICT, "Your reservation expired, please pick the slot again"),
    INVALID_STATE_TRANSITION(HttpStatus.CONFLICT, "That action is not valid for the current status"),
    DOCTOR_HAS_HISTORY(HttpStatus.CONFLICT,
            "That doctor has appointment history and cannot be deleted"),
    CONCURRENT_MODIFICATION(HttpStatus.CONFLICT, "Someone else changed this record, please retry"),
    CALENDAR_NOT_CONNECTED(HttpStatus.CONFLICT, "No Google Calendar is connected for this account"),

    // 5xx
    INTERNAL_ERROR(HttpStatus.INTERNAL_SERVER_ERROR, "Something went wrong on our side"),
    UPSTREAM_UNAVAILABLE(HttpStatus.SERVICE_UNAVAILABLE, "An upstream service is unavailable");

    private final HttpStatus status;
    private final String defaultMessage;

    ErrorCode(HttpStatus status, String defaultMessage) {
        this.status = status;
        this.defaultMessage = defaultMessage;
    }

    public HttpStatus status() {
        return status;
    }

    public String defaultMessage() {
        return defaultMessage;
    }
}
