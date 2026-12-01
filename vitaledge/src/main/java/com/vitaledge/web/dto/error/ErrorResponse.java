package com.vitaledge.web.dto.error;

import java.net.URI;
import java.util.List;

/**
 * RFC 9457 Problem Details error response.
 *
 * Format: {@code { "type": ..., "title": ..., "status": ..., "detail": ...,
 * "instance": ..., "errors": [...] }}
 *
 * <p>Extension member {@code errors} carries structured per-field validation
 * violations (carried over from the previous {@code details} field). No stack
 * traces or internal details are ever included.
 */
public record ErrorResponse(
        URI type,
        String title,
        int status,
        String detail,
        String instance,
        List<ErrorDetail> errors
) {
    public ErrorResponse {
        if (type == null) {
            type = URI.create("https://api.vitaledge.local/probs/internal_server_error");
        }
        if (title == null) {
            title = "An unexpected error occurred";
        }
        if (detail == null) {
            detail = title;
        }
        if (instance == null) {
            instance = "";
        }
        if (errors == null) {
            errors = List.of();
        }
    }

    public static ErrorResponse of(String code, String title, int status, String detail,
                                   String instance, List<ErrorDetail> errors) {
        return new ErrorResponse(
                URI.create("https://api.vitaledge.local/probs/" + code),
                title, status, detail, instance, errors);
    }

    public static ErrorResponse of(String code, String title, int status, String detail,
                                   String instance) {
        return of(code, title, status, detail, instance, List.of());
    }

    public record ErrorDetail(
            String field,
            String message,
            String code
    ) {
    }
}
