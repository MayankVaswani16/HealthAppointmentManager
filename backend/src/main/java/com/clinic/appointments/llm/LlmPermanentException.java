package com.clinic.appointments.llm;

/**
 * A model call failed in a way that retrying cannot fix: a rejected API key, a
 * malformed request, a model name that does not exist, or a response that does
 * not satisfy the requested JSON schema.
 *
 * Deliberately not in the Resilience4j retry list. Both this and
 * {@link LlmTransientException} end in the same place from the caller point of
 * view — a deterministic fallback summary — but only one of them is worth
 * waiting on.
 */
public class LlmPermanentException extends RuntimeException {

    public LlmPermanentException(String message) {
        super(message);
    }

    public LlmPermanentException(String message, Throwable cause) {
        super(message, cause);
    }
}
