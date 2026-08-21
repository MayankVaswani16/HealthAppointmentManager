package com.clinic.appointments.common.exception;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.ConstraintViolationException;
import lombok.extern.slf4j.Slf4j;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.dao.OptimisticLockingFailureException;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.core.AuthenticationException;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.MissingServletRequestParameterException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;
import org.springframework.web.servlet.resource.NoResourceFoundException;

import java.util.List;
import java.util.Locale;

/**
 * Translates everything thrown below the controller layer into the single
 * {@link ApiError} shape.
 *
 * The interesting part is {@link #handleDataIntegrity}: the booking path
 * deliberately lets the database be the authority on double-booking, so a
 * constraint violation is an expected outcome of a race, not a bug. Mapping the
 * constraint name back to a domain error code is what turns a raw 500 into a
 * meaningful 409 the frontend can act on.
 */
@Slf4j
@RestControllerAdvice
public class GlobalExceptionHandler {

    @ExceptionHandler(AppException.class)
    public ResponseEntity<ApiError> handleApp(AppException ex, HttpServletRequest request) {
        ErrorCode code = ex.code();
        // 5xx means we broke something and want the stack trace; 4xx is routine.
        if (code.status().is5xxServerError()) {
            log.error("{} at {}", code, request.getRequestURI(), ex);
        } else {
            log.debug("{} at {}: {}", code, request.getRequestURI(), ex.getMessage());
        }
        return ResponseEntity.status(code.status())
                .body(ApiError.of(code, ex.getMessage(), request.getRequestURI()));
    }

    @ExceptionHandler(MethodArgumentNotValidException.class)
    public ResponseEntity<ApiError> handleValidation(MethodArgumentNotValidException ex,
                                                     HttpServletRequest request) {
        List<ApiError.FieldViolation> details = ex.getBindingResult().getFieldErrors().stream()
                .map(fe -> new ApiError.FieldViolation(fe.getField(), fe.getDefaultMessage()))
                .toList();
        return ResponseEntity.badRequest().body(ApiError.of(
                ErrorCode.VALIDATION_FAILED,
                ErrorCode.VALIDATION_FAILED.defaultMessage(),
                request.getRequestURI(),
                details));
    }

    @ExceptionHandler(ConstraintViolationException.class)
    public ResponseEntity<ApiError> handleConstraintViolation(ConstraintViolationException ex,
                                                              HttpServletRequest request) {
        List<ApiError.FieldViolation> details = ex.getConstraintViolations().stream()
                .map(v -> new ApiError.FieldViolation(
                        String.valueOf(v.getPropertyPath()), v.getMessage()))
                .toList();
        return ResponseEntity.badRequest().body(ApiError.of(
                ErrorCode.VALIDATION_FAILED,
                ErrorCode.VALIDATION_FAILED.defaultMessage(),
                request.getRequestURI(),
                details));
    }

    /**
     * A unique or exclusion constraint fired. Which one tells us what actually
     * happened, so we map the constraint name rather than returning a generic
     * conflict.
     */
    @ExceptionHandler(DataIntegrityViolationException.class)
    public ResponseEntity<ApiError> handleDataIntegrity(DataIntegrityViolationException ex,
                                                        HttpServletRequest request) {
        String constraint = extractConstraintName(ex);
        ErrorCode code = switch (constraint) {
            case "uq_appointment_active_slot", "appt_no_overlap" -> ErrorCode.SLOT_ALREADY_TAKEN;
            case "appt_patient_no_overlap" -> ErrorCode.PATIENT_DOUBLE_BOOKED;
            case "uq_users_email" -> ErrorCode.EMAIL_ALREADY_REGISTERED;
            case "uq_leave" -> ErrorCode.INVALID_REQUEST;
            default -> null;
        };

        if (code == null) {
            log.error("Unmapped integrity violation ({}) at {}", constraint, request.getRequestURI(), ex);
            return ResponseEntity.status(HttpStatus.CONFLICT).body(ApiError.of(
                    ErrorCode.INVALID_STATE_TRANSITION,
                    "The request conflicts with existing data",
                    request.getRequestURI()));
        }

        // Expected under contention: log at debug, not as an error.
        log.debug("Integrity violation {} mapped to {}", constraint, code);
        return ResponseEntity.status(code.status())
                .body(ApiError.of(code, code.defaultMessage(), request.getRequestURI()));
    }

    @ExceptionHandler(OptimisticLockingFailureException.class)
    public ResponseEntity<ApiError> handleOptimisticLock(OptimisticLockingFailureException ex,
                                                         HttpServletRequest request) {
        log.debug("Optimistic lock clash at {}", request.getRequestURI());
        return ResponseEntity.status(HttpStatus.CONFLICT).body(ApiError.of(
                ErrorCode.CONCURRENT_MODIFICATION,
                ErrorCode.CONCURRENT_MODIFICATION.defaultMessage(),
                request.getRequestURI()));
    }

    @ExceptionHandler({
            HttpMessageNotReadableException.class,
            MissingServletRequestParameterException.class,
            MethodArgumentTypeMismatchException.class
    })
    public ResponseEntity<ApiError> handleMalformed(Exception ex, HttpServletRequest request) {
        return ResponseEntity.badRequest().body(ApiError.of(
                ErrorCode.INVALID_REQUEST,
                "Request body or parameters could not be read",
                request.getRequestURI()));
    }

    @ExceptionHandler(AccessDeniedException.class)
    public ResponseEntity<ApiError> handleAccessDenied(AccessDeniedException ex,
                                                       HttpServletRequest request) {
        return ResponseEntity.status(HttpStatus.FORBIDDEN).body(ApiError.of(
                ErrorCode.FORBIDDEN, ErrorCode.FORBIDDEN.defaultMessage(), request.getRequestURI()));
    }

    @ExceptionHandler(AuthenticationException.class)
    public ResponseEntity<ApiError> handleAuthentication(AuthenticationException ex,
                                                         HttpServletRequest request) {
        return ResponseEntity.status(HttpStatus.UNAUTHORIZED).body(ApiError.of(
                ErrorCode.INVALID_CREDENTIALS,
                ErrorCode.INVALID_CREDENTIALS.defaultMessage(),
                request.getRequestURI()));
    }

    /** Unknown route: let it 404 cleanly instead of falling into the 500 handler. */
    @ExceptionHandler(NoResourceFoundException.class)
    public ResponseEntity<ApiError> handleNoResource(NoResourceFoundException ex,
                                                     HttpServletRequest request) {
        return ResponseEntity.status(HttpStatus.NOT_FOUND).body(ApiError.of(
                ErrorCode.NOT_FOUND, "No endpoint at that path", request.getRequestURI()));
    }

    @ExceptionHandler(Exception.class)
    public ResponseEntity<ApiError> handleUnexpected(Exception ex, HttpServletRequest request) {
        log.error("Unhandled exception at {}", request.getRequestURI(), ex);
        return ResponseEntity.status(HttpStatus.INTERNAL_SERVER_ERROR).body(ApiError.of(
                ErrorCode.INTERNAL_ERROR,
                ErrorCode.INTERNAL_ERROR.defaultMessage(),
                request.getRequestURI()));
    }

    /**
     * Digs the Postgres constraint name out of the exception chain. Hibernate
     * wraps the driver exception, and the message format differs between
     * unique-index and exclusion-constraint violations, so we scan the whole
     * cause chain for a known constraint name rather than parsing rigidly.
     */
    private String extractConstraintName(DataIntegrityViolationException ex) {
        Throwable cursor = ex;
        while (cursor != null) {
            String message = cursor.getMessage();
            if (message != null) {
                String lower = message.toLowerCase(Locale.ROOT);
                for (String known : KNOWN_CONSTRAINTS) {
                    if (lower.contains(known)) {
                        return known;
                    }
                }
            }
            cursor = cursor.getCause();
        }
        return "unknown";
    }

    private static final String[] KNOWN_CONSTRAINTS = {
            "uq_appointment_active_slot",
            "appt_no_overlap",
            "appt_patient_no_overlap",
            "uq_users_email",
            "uq_leave"
    };
}
