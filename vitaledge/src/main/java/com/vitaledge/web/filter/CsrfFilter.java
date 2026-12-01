package com.vitaledge.web.filter;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.util.Arrays;
import java.util.List;
import java.util.Set;
import org.springframework.web.filter.OncePerRequestFilter;

/**
 * CSRF protection for cookie-authenticated state-changing endpoints.
 *
 * <p>Refresh tokens are delivered in {@code httpOnly} cookies, so a cross-site
 * attacker could otherwise forge state-changing requests that ride the user's
 * session cookie. {@code SameSite=Lax} already prevents cookies from being sent
 * on cross-site POST/PUT/DELETE requests; this filter adds defense in depth by
 * requiring a {@code X-Requested-With} header on state-changing requests.
 * Browsers will not add that header cross-origin without a CORS preflight, and
 * our CORS configuration only allows known origins and does not list the header,
 * so cross-origin state-changing requests are rejected.</p>
 *
 * <p>GET/HEAD/OPTIONS are exempt (they are safe methods). The frontend sends
 * {@code X-Requested-With: XMLHttpRequest} on every API call.</p>
 */
public class CsrfFilter extends OncePerRequestFilter {

    private static final List<String> STATE_CHANGING_METHODS =
            Arrays.asList("POST", "PUT", "PATCH", "DELETE");

    private static final String REQUESTED_WITH_HEADER = "X-Requested-With";
    private static final String REQUESTED_WITH_VALUE = "XMLHttpRequest";

    private static final Set<String> EXEMPT_PATHS = Set.of(
            "/api/v1/auth/register",
            "/api/v1/auth/login",
            "/api/v1/auth/verify-email",
            "/api/v1/auth/refresh",
            "/api/v1/auth/logout"
    );

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response,
                                    FilterChain filterChain) throws ServletException, IOException {
        String method = request.getMethod();
        String path = request.getRequestURI();

        // CSRF only matters when the request carries a cookie (cookie-based auth).
        // Without a cookie there is no session to hijack via CSRF.
        boolean hasCookie = request.getHeader("Cookie") != null;
        if (!hasCookie || !STATE_CHANGING_METHODS.contains(method) || EXEMPT_PATHS.contains(path)) {
            filterChain.doFilter(request, response);
            return;
        }

        String requestedWith = request.getHeader(REQUESTED_WITH_HEADER);
        if (!REQUESTED_WITH_VALUE.equals(requestedWith)) {
            response.setStatus(HttpServletResponse.SC_FORBIDDEN);
            response.setContentType("application/json");
            response.getWriter().write(
                    "{\"type\":\"https://api.vitaledge.local/probs/csrf_required\","
                            + "\"title\":\"CSRF token required\","
                            + "\"status\":403,"
                            + "\"detail\":\"State-changing requests must include the "
                            + REQUESTED_WITH_HEADER + " header.\","
                            + "\"instance\":\"" + path + "\","
                            + "\"errors\":[]}");
            return;
        }
        filterChain.doFilter(request, response);
    }
}
