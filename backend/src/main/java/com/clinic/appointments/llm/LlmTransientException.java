package com.clinic.appointments.llm;

/**
 * A model call failed in a way that is worth retrying: a timeout, a 429, a 5xx,
 * or a dropped connection.
 *
 * The distinction from {@link LlmPermanentException} is what makes the retry
 * policy meaningful. Resilience4j is configured to retry only this type, so a
 * malformed request or a rejected API key fails immediately instead of burning
 * three attempts and thirty seconds on an outcome that cannot change.
 */
public class LlmTransientException extends RuntimeException {

    public LlmTransientException(String message) {
        super(message);
    }

    public LlmTransientException(String message, Throwable cause) {
        super(message, cause);
    }
}
