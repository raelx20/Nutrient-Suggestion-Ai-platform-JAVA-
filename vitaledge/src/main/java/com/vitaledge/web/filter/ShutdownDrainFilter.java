package com.vitaledge.web.filter;

import com.vitaledge.service.ShutdownFlag;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import org.springframework.web.filter.OncePerRequestFilter;

/**
 * B10: drains requests on shutdown.
 *
 * When the application is shutting down (ShutdownFlag.isShuttingDown() == true),
 * this filter returns 503 for all new requests, allowing in-flight requests to
 * complete while preventing new ones from being accepted. Health check endpoints
 * are exempt so the container can still detect the instance is shutting down.
 */
public class ShutdownDrainFilter extends OncePerRequestFilter {

    private final ShutdownFlag shutdownFlag;

    public ShutdownDrainFilter(ShutdownFlag shutdownFlag) {
        this.shutdownFlag = shutdownFlag;
    }

    @Override
    protected boolean shouldNotFilter(HttpServletRequest request) {
        // Health check endpoints are exempt from drain — they must still respond
        // so the container can detect the instance state.
        String path = request.getRequestURI();
        return path.startsWith("/health/");
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response,
                                    FilterChain filterChain) throws ServletException, IOException {
        if (shutdownFlag.isShuttingDown()) {
            response.setStatus(HttpServletResponse.SC_SERVICE_UNAVAILABLE);
            response.setContentType("application/json");
            response.getWriter().write(
                    "{\"type\":\"https://api.vitaledge.local/probs/service_unavailable\","
                            + "\"title\":\"Service unavailable\","
                            + "\"status\":503,"
                            + "\"detail\":\"Service is shutting down. Please try again later.\","
                            + "\"instance\":\"" + request.getRequestURI() + "\","
                            + "\"errors\":[]}");
            return;
        }
        filterChain.doFilter(request, response);
    }
}
