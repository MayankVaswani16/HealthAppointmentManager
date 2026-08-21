package com.clinic.appointments.common.exception;

import java.time.Instant;
import java.util.List;

/**
 * The single error shape every endpoint returns. Keeping it uniform means the
 * frontend needs exactly one error handler.
 */
public record ApiError(
        Instant timestamp,
        int status,
        String code,
        String message,
        String path,
        List<FieldViolation> details
) {

    public record FieldViolation(String field, String message) {}

    public static ApiError of(ErrorCode code, String message, String path) {
        return new ApiError(Instant.now(), code.status().value(), code.name(), message, path, null);
    }

    public static ApiError of(ErrorCode code, String message, String path, List<FieldViolation> details) {
        return new ApiError(Instant.now(), code.status().value(), code.name(), message, path, details);
    }
}
