package com.vitaledge.web.filter;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.util.Arrays;
import java.util.List;
import org.springframework.web.filter.OncePerRequestFilter;

/**
 * Applies baseline security headers to every response, including 401/403 responses
 * produced by Spring Security (this filter runs before the security filter chain).
 *
 * <p>P3: Cache-Control is set selectively. Safe, non-user-specific reads (product
 * catalog, health checks) are cacheable by shared caches with a short TTL; they use
 * ETag (spring.mvc.servlet.shallow-etag) for conditional revalidation. User-specific
 * responses and all mutating endpoints are marked {@code private, no-store} so they
 * are never cached by a shared cache or stored by the browser.
 *
 * <p>C2: API responses carry {@code X-API-Version} and {@code X-Minimum-Client-Version}
 * headers so clients can detect when they are too old to safely talk to the server.
 */
public class SecurityHeadersFilter extends OncePerRequestFilter {

    /** The API emits JSON only, so no resource can be loaded from anywhere. */
    static final String CONTENT_SECURITY_POLICY =
            "default-src 'none'; frame-ancestors 'none'; base-uri 'none'; form-action 'none'";

    /** Paths that are safe, non-user-specific reads eligible for public caching. */
    private static final List<String> CACHEABLE_PATH_PREFIXES = Arrays.asList(
            "/health/",
            "/api/v1/products"
    );

    /** Current API version (path prefix /api/v1). */
    private static final String API_VERSION = "1";

    /** Minimum client version the server will accept. Clients older than this
     *  should prompt the user to upgrade. */
    private static final String MIN_CLIENT_VERSION = "1.0.0";

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response,
                                    FilterChain filterChain) throws ServletException, IOException {
        response.setHeader("X-Content-Type-Options", "nosniff");
        response.setHeader("X-Frame-Options", "DENY");
        response.setHeader("Referrer-Policy", "no-referrer");
        response.setHeader("Pragma", "no-cache");
        response.setHeader("Content-Security-Policy", CONTENT_SECURITY_POLICY);
        response.setHeader("X-Permitted-Cross-Domain-Policies", "none");
        // Only advertise HSTS over TLS; sending it over plain http is meaningless and
        // would be ignored by browsers anyway.
        if (request.isSecure()) {
            response.setHeader("Strict-Transport-Security", "max-age=31536000; includeSubDomains");
        }
        setCacheControl(request, response);
        setApiVersionHeaders(request, response);
        filterChain.doFilter(request, response);
    }

    /**
     * Set Cache-Control based on request path. Safe public reads are cacheable; everything
     * else (user-specific data, auth, writes) is no-store.
     */
    private void setCacheControl(HttpServletRequest request, HttpServletResponse response) {
        String path = request.getRequestURI();
        boolean isGet = "GET".equalsIgnoreCase(request.getMethod());
        boolean isCacheable = isGet && CACHEABLE_PATH_PREFIXES.stream().anyMatch(path::startsWith);
        if (isCacheable) {
            // Products are cached in Redis with TTL 300s (list) / 600s (detail); health is
            // cheap to recompute. Short public TTL + ETag revalidation keeps clients fresh
            // without serving stale data for long.
            response.setHeader("Cache-Control", "public, max-age=60");
        } else {
            response.setHeader("Cache-Control", "private, no-store");
        }
    }

    /**
     * Set API version headers on versioned API responses so clients can detect
     * incompatibility and prompt for an upgrade (C2).
     */
    private void setApiVersionHeaders(HttpServletRequest request, HttpServletResponse response) {
        String path = request.getRequestURI();
        if (path.startsWith("/api/v1/")) {
            response.setHeader("X-API-Version", API_VERSION);
            response.setHeader("X-Minimum-Client-Version", MIN_CLIENT_VERSION);
        }
    }
}