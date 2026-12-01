package com.vitaledge.web.filter;

import com.vitaledge.service.IdempotencyService;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.util.Arrays;
import java.util.List;
import org.springframework.web.filter.OncePerRequestFilter;
import tools.jackson.databind.ObjectMapper;

/**
 * Idempotency key enforcement for non-idempotent writes.
 *
 * <p>Clients send an {@code Idempotency-Key} header on POST/PUT/PATCH/DELETE
 * requests. The first execution is processed normally and its response stored.
 * Replays with the same key return the stored response without re-executing,
 * so safe retries (e.g. mobile client network timeouts) never duplicate effects.</p>
 *
 * <p>GET/HEAD/OPTIONS are exempt (safe methods). Requests without an idempotency
 * key pass through unchanged.</p>
 */
public class IdempotencyFilter extends OncePerRequestFilter {

    private static final List<String> MUTATING_METHODS =
            Arrays.asList("POST", "PUT", "PATCH", "DELETE");

    private static final String IDEMPOTENCY_KEY_HEADER = "Idempotency-Key";

    private final IdempotencyService idempotencyService;
    private final ObjectMapper mapper;

    public IdempotencyFilter(IdempotencyService idempotencyService, ObjectMapper mapper) {
        this.idempotencyService = idempotencyService;
        this.mapper = mapper;
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response,
                                    FilterChain filterChain) throws ServletException, IOException {
        String method = request.getMethod();
        String key = request.getHeader(IDEMPOTENCY_KEY_HEADER);

        if (!MUTATING_METHODS.contains(method) || key == null || key.isBlank()) {
            filterChain.doFilter(request, response);
            return;
        }

        IdempotencyService.IdempotentResponse cached = idempotencyService.get(key);
        if (cached != null) {
            response.setStatus(cached.status());
            response.setContentType("application/json");
            response.setHeader("X-Idempotent-Replay", "true");
            response.getWriter().write(cached.body());
            return;
        }

        // Wrap the response so we can capture the body for idempotency storage.
        CapturingResponseWrapper wrapper = new CapturingResponseWrapper(response);
        try {
            filterChain.doFilter(request, wrapper);
        } finally {
            byte[] content = wrapper.getContent();
            if (content != null && content.length > 0) {
                idempotencyService.put(key, wrapper.getStatus(), new String(content));
            }
        }
    }
}
