package com.vitaledge.web.filter;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.vitaledge.BaseApiTest;
import com.vitaledge.domain.operations.AuditLog;
import com.vitaledge.repository.AuditLogRepository;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

/**
 * Regression tests for D-08 / D-29 (and the audit half of D-28): the four servlet
 * filters are registered <em>before</em> Spring Security's {@code FilterChainProxy},
 * so a request rejected by security must still receive the correlation id and the
 * security headers, and must still produce an audit row.
 *
 * <p>Before the fix, {@code FilterChainProxy} (order -100) stopped the chain at the
 * authentication entry point, so every 401/403 response bypassed all four filters:
 * no {@code X-Request-ID}, no security headers, no audit record.</p>
 */
public class SecurityHeadersFilterApiTest extends BaseApiTest {

    /** Not covered by any permitAll rule in {@code SecurityConfig}. */
    private static final String PROTECTED_PATH = "/api/v1/chat/conversations";

    /** Safe, non-user-specific public read. */
    private static final String PUBLIC_PRODUCTS_PATH = "/api/v1/products?page=0&size=20";

    @Autowired
    private AuditLogRepository auditLogRepository;

    @Test
    void unauthenticated401CarriesCorrelationIdAndSecurityHeaders() throws Exception {
        String requestId = mockMvc.perform(get(PROTECTED_PATH))
                .andExpect(status().isUnauthorized())
                .andExpect(header().exists("X-Request-ID"))
                .andExpect(header().string("X-Content-Type-Options", "nosniff"))
                .andExpect(header().string("X-Frame-Options", "DENY"))
                .andExpect(header().string("Referrer-Policy", "no-referrer"))
                .andExpect(header().string("Cache-Control", "private, no-store"))
                .andExpect(header().string("Content-Security-Policy",
                        SecurityHeadersFilter.CONTENT_SECURITY_POLICY))
                // The test request is plain http; the filter only advertises HSTS over TLS.
                .andExpect(header().doesNotExist("Strict-Transport-Security"))
                .andReturn()
                .getResponse()
                .getHeader(RequestIdFilter.HEADER_NAME);

        assertThat(requestId).isNotBlank();
    }

    @Test
    void publicReadGetsCacheableHeaders() throws Exception {
        mockMvc.perform(get(PUBLIC_PRODUCTS_PATH))
                .andExpect(status().isOk())
                .andExpect(header().string("Cache-Control", "public, max-age=60"));
    }

    @Test
    void versionedApiResponseCarriesApiVersionHeaders() throws Exception {
        mockMvc.perform(get(PUBLIC_PRODUCTS_PATH))
                .andExpect(status().isOk())
                .andExpect(header().string("X-API-Version", "1"))
                .andExpect(header().string("X-Minimum-Client-Version", "1.0.0"));
    }

    @Test
    void nonVersionedPathDoesNotCarryApiVersionHeaders() throws Exception {
        mockMvc.perform(get("/health/live"))
                .andExpect(status().isOk())
                .andExpect(header().doesNotExist("X-API-Version"))
                .andExpect(header().doesNotExist("X-Minimum-Client-Version"));
    }

    @Test
    void unauthenticated401IsRecordedInAuditLog() throws Exception {
        String requestId = mockMvc.perform(get(PROTECTED_PATH))
                .andExpect(status().isUnauthorized())
                .andReturn()
                .getResponse()
                .getHeader(RequestIdFilter.HEADER_NAME);

        assertThat(requestId).isNotBlank();

        // The audit write is asynchronous by design (D-28), so poll for it.
        AuditLog entry = awaitAuditEntry(requestId);
        assertThat(entry).as("audit row for request %s", requestId).isNotNull();
        assertThat(entry.getAction()).isEqualTo("http_request");
    }

    private AuditLog awaitAuditEntry(String requestId) throws InterruptedException {
        long deadlineNanos = System.nanoTime() + TimeUnit.SECONDS.toNanos(5);
        while (System.nanoTime() < deadlineNanos) {
            for (AuditLog entry : auditLogRepository.findAll()) {
                Object loggedId = entry.getMetadata() == null ? null : entry.getMetadata().get("request_id");
                if (requestId.equals(String.valueOf(loggedId))) {
                    return entry;
                }
            }
            Thread.sleep(50);
        }
        return null;
    }
}
