package com.vitaledge.web.filter;

import com.vitaledge.service.AuditLogService;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;
import org.springframework.web.filter.OncePerRequestFilter;

/**
 * Logs an audit entry per request, including requests rejected by Spring Security.
 *
 * <p>This filter deliberately runs <em>before</em> the Spring Security filter chain
 * (see {@code WebConfig}) so 401/403 responses are audited and still carry the security
 * headers. The authenticated user id is therefore not read from
 * {@code SecurityContextHolder} — that context is populated and then cleared inside the
 * security chain, i.e. after this filter's {@code finally} block would run. Instead
 * {@code JwtAuthenticationFilter} publishes the id as a request attribute, which
 * survives the security chain.</p>
 */
public class AuditLogFilter extends OncePerRequestFilter {

    public static final String USER_ID_ATTRIBUTE = "vitaledge.authenticatedUserId";

    private static final int MAX_URI = 255;

    private final AuditLogService auditLogService;

    public AuditLogFilter(AuditLogService auditLogService) {
        this.auditLogService = auditLogService;
    }

    @Override
    protected boolean shouldNotFilter(HttpServletRequest request) {
        String path = request.getRequestURI();
        return path.startsWith("/health") || path.startsWith("/error");
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response,
                                    FilterChain filterChain) throws ServletException, IOException {
        long start = System.currentTimeMillis();
        try {
            filterChain.doFilter(request, response);
        } finally {
            long durationMs = System.currentTimeMillis() - start;
            Map<String, Object> metadata = new LinkedHashMap<>();
            metadata.put("method", request.getMethod());
            metadata.put("path", truncate(request.getRequestURI(), MAX_URI));
            metadata.put("status", response.getStatus());
            metadata.put("duration_ms", durationMs);
            metadata.put("request_id", request.getAttribute(RequestIdFilter.HEADER_NAME));

            auditLogService.record(
                    "http_request",
                    null,
                    null,
                    metadata,
                    request.getRemoteAddr(),
                    request.getHeader("User-Agent"),
                    authenticatedUserId(request));
        }
    }

    private static UUID authenticatedUserId(HttpServletRequest request) {
        Object value = request.getAttribute(USER_ID_ATTRIBUTE);
        return value instanceof UUID id ? id : null;
    }

    private static String truncate(String value, int max) {
        if (value == null) {
            return null;
        }
        return value.length() <= max ? value : value.substring(0, max);
    }
}
