package com.vitaledge.common.exception;

import com.vitaledge.web.dto.error.ErrorResponse;
import jakarta.servlet.http.HttpServletRequest;
import java.util.List;
import java.util.stream.Collectors;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.dao.OptimisticLockingFailureException;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.validation.FieldError;
import org.springframework.web.HttpMediaTypeNotSupportedException;
import org.springframework.web.HttpRequestMethodNotSupportedException;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;
import org.springframework.web.servlet.resource.NoResourceFoundException;

/**
 * Global exception handling producing RFC 9457 Problem Details error responses.
 * No internal details leak to clients.
 */
@RestControllerAdvice
public class GlobalExceptionHandler {

    private static final Logger log = LoggerFactory.getLogger(GlobalExceptionHandler.class);

    @ExceptionHandler(ApiException.class)
    public ResponseEntity<ErrorResponse> handleApi(ApiException ex, HttpServletRequest request) {
        // D-05: structured details (e.g. per-question validation failures) are echoed
        // back; plain exceptions keep the empty details list they always had.
        ErrorResponse body = ErrorResponse.of(
                ex.getCode(), ex.getCode(), ex.getStatus().value(), ex.getMessage(),
                request.getRequestURI(), ex.getDetails());
        if (ex instanceof RateLimitException rl) {
            return ResponseEntity.status(ex.getStatus())
                    .header("Retry-After", String.valueOf(rl.getRetryAfterSeconds()))
                    .body(body);
        }
        return ResponseEntity.status(ex.getStatus()).body(body);
    }

    @ExceptionHandler(MethodArgumentNotValidException.class)
    public ResponseEntity<ErrorResponse> handleValidation(MethodArgumentNotValidException ex,
                                                          HttpServletRequest request) {
        List<ErrorResponse.ErrorDetail> details = ex.getBindingResult().getFieldErrors().stream()
                .map(this::toDetail)
                .collect(Collectors.toList());
        return ResponseEntity.badRequest()
                .body(ErrorResponse.of("validation_error", "Validation failed",
                        400, "One or more request fields are invalid.",
                        request.getRequestURI(), details));
    }

    @ExceptionHandler(HttpMessageNotReadableException.class)
    public ResponseEntity<ErrorResponse> handleUnreadable(HttpMessageNotReadableException ex,
                                                          HttpServletRequest request) {
        return ResponseEntity.badRequest()
                .body(ErrorResponse.of("validation_error", "Invalid request body",
                        400, "The request body could not be parsed.",
                        request.getRequestURI()));
    }

    @ExceptionHandler(MethodArgumentTypeMismatchException.class)
    public ResponseEntity<ErrorResponse> handleTypeMismatch(MethodArgumentTypeMismatchException ex,
                                                            HttpServletRequest request) {
        return ResponseEntity.badRequest()
                .body(ErrorResponse.of("validation_error", "Invalid request parameter",
                        400, "Request parameter '" + ex.getName() + "' has an invalid value.",
                        request.getRequestURI()));
    }

    @ExceptionHandler(AccessDeniedException.class)
    public ResponseEntity<ErrorResponse> handleAccessDenied(AccessDeniedException ex,
                                                            HttpServletRequest request) {
        return ResponseEntity.status(HttpStatus.FORBIDDEN)
                .body(ErrorResponse.of("authorization_error", "Insufficient permissions",
                        403, "You do not have permission to access this resource.",
                        request.getRequestURI()));
    }

    @ExceptionHandler(NoResourceFoundException.class)
    public ResponseEntity<ErrorResponse> handleNoResource(NoResourceFoundException ex,
                                                          HttpServletRequest request) {
        return ResponseEntity.status(HttpStatus.NOT_FOUND)
                .body(ErrorResponse.of("not_found", "Not found",
                        404, "The requested resource does not exist.",
                        request.getRequestURI()));
    }

    @ExceptionHandler(HttpRequestMethodNotSupportedException.class)
    public ResponseEntity<ErrorResponse> handleMethodNotSupported(
            HttpRequestMethodNotSupportedException ex, HttpServletRequest request) {
        return ResponseEntity.status(HttpStatus.METHOD_NOT_ALLOWED)
                .body(ErrorResponse.of("method_not_allowed", "Method not allowed",
                        405, "HTTP method " + ex.getMethod() + " is not supported for this endpoint.",
                        request.getRequestURI()));
    }

    @ExceptionHandler(HttpMediaTypeNotSupportedException.class)
    public ResponseEntity<ErrorResponse> handleMediaTypeNotSupported(
            HttpMediaTypeNotSupportedException ex, HttpServletRequest request) {
        return ResponseEntity.status(HttpStatus.UNSUPPORTED_MEDIA_TYPE)
                .body(ErrorResponse.of("unsupported_media_type", "Unsupported media type",
                        415, "Request content type is not supported.",
                        request.getRequestURI()));
    }

    /**
     * D-16: a constraint violation (unique key, FK, CHECK) means the request raced with
     * another write or contradicts already-stored data - HTTP 409, never a 500. Covers
     * {@code DuplicateKeyException} too (it extends this type). The message is generic:
     * constraint details must not leak to clients.
     */
    @ExceptionHandler(DataIntegrityViolationException.class)
    public ResponseEntity<ErrorResponse> handleDataIntegrityConflict(DataIntegrityViolationException ex,
                                                                     HttpServletRequest request) {
        // Log the full cause chain: H2/PostgreSQL wrap the real reason (e.g. a
        // check-constraint expression failure) inside the message, and the bare
        // message has repeatedly been insufficient to diagnose test-suite failures.
        log.warn("Data integrity violation: {}", ex.getMessage(), ex);
        return ResponseEntity.status(HttpStatus.CONFLICT)
                .body(ErrorResponse.of("resource_conflict", "Conflict",
                        409, "The request conflicts with the current state of the resource.",
                        request.getRequestURI()));
    }

    /**
     * D-16: an optimistic-lock failure ({@code @Version} mismatch on
     * assessment_sessions/conversations - V5) means a concurrent write won the race;
     * the client should re-read and retry. HTTP 409, never a 500.
     */
    @ExceptionHandler(OptimisticLockingFailureException.class)
    public ResponseEntity<ErrorResponse> handleOptimisticLock(OptimisticLockingFailureException ex,
                                                              HttpServletRequest request) {
        log.warn("Optimistic lock failure: {}", ex.getMessage());
        return ResponseEntity.status(HttpStatus.CONFLICT)
                .body(ErrorResponse.of("stale_resource", "Conflict",
                        409, "The resource was modified by another request. Please re-read it and retry.",
                        request.getRequestURI()));
    }

    @ExceptionHandler(Exception.class)
    public ResponseEntity<ErrorResponse> handleGeneric(Exception ex, HttpServletRequest request) {
        log.error("Unhandled exception", ex);
        return ResponseEntity.status(HttpStatus.INTERNAL_SERVER_ERROR)
                .body(ErrorResponse.of("internal_server_error", "Internal server error",
                        500, "An unexpected error occurred. Please try again later.",
                        request.getRequestURI()));
    }

    private ErrorResponse.ErrorDetail toDetail(FieldError error) {
        return new ErrorResponse.ErrorDetail(error.getField(), error.getDefaultMessage(),
                "INVALID_FORMAT");
    }
}
