package com.vitaledge.common.exception;

import com.vitaledge.web.dto.error.ErrorResponse;
import java.util.List;
import lombok.Getter;
import org.springframework.http.HttpStatus;

/**
 * Base API exception carrying an HTTP status and a machine-readable error code.
 * Translates the source project's FastAPI {@code HTTPException} pattern.
 *
 * <p>D-05: optionally carries structured {@code details} (per-field/per-question
 * violations) which the global handler echoes in the error envelope, so clients
 * can tell <em>which</em> answers failed validation instead of only that one did.</p>
 */
@Getter
public class ApiException extends RuntimeException {

    private final HttpStatus status;
    private final String code;
    private final List<ErrorResponse.ErrorDetail> details;

    public ApiException(HttpStatus status, String code, String message) {
        this(status, code, message, List.of());
    }

    public ApiException(HttpStatus status, String code, String message,
                        List<ErrorResponse.ErrorDetail> details) {
        super(message);
        this.status = status;
        this.code = code;
        this.details = details == null ? List.of() : List.copyOf(details);
    }
}
