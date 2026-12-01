package com.vitaledge.config;

import com.vitaledge.config.ApplicationProperties.RateLimit;
import com.vitaledge.service.AuditLogService;
import com.vitaledge.service.IdempotencyService;
import com.vitaledge.service.RateLimitService;
import com.vitaledge.service.ShutdownFlag;
import com.vitaledge.web.filter.AuditLogFilter;
import com.vitaledge.web.filter.CapturingResponseWrapper;
import com.vitaledge.web.filter.CsrfFilter;
import com.vitaledge.web.filter.GlobalRateLimitFilter;
import com.vitaledge.web.filter.IdempotencyFilter;
import com.vitaledge.web.filter.RequestIdFilter;
import com.vitaledge.web.filter.SecurityHeadersFilter;
import com.vitaledge.web.filter.ShutdownDrainFilter;
import org.springframework.boot.web.servlet.FilterRegistrationBean;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.Ordered;
import tools.jackson.databind.ObjectMapper;

/**
 * Registers the servlet filter chain in a deterministic order.
 *
 * <p>All four filters are ordered <strong>before</strong> Spring Security's
 * {@code FilterChainProxy} (order {@link Ordered#HIGHEST_PRECEDENCE}, i.e. well below
 * {@code -100}). Registering them after security meant the chain stopped at the
 * authentication entry point, so every 401/403 response bypassed the request id, the
 * security headers, the rate limiter and the audit log.</p>
 *
 * <p>Order matters within the group: headers first so even a rejected request carries
 * them, then the correlation id, then the rate limiter so abusive traffic is dropped
 * before any further work, then the audit log which wraps the remainder of the chain.</p>
 */
@Configuration
public class WebConfig {

    private static final int SECURITY_HEADERS_ORDER = Ordered.HIGHEST_PRECEDENCE + 10;
    private static final int REQUEST_ID_ORDER = Ordered.HIGHEST_PRECEDENCE + 20;
    private static final int RATE_LIMIT_ORDER = Ordered.HIGHEST_PRECEDENCE + 30;
    private static final int AUDIT_ORDER = Ordered.HIGHEST_PRECEDENCE + 40;
    private static final int CSRF_ORDER = Ordered.HIGHEST_PRECEDENCE + 45;
    private static final int IDEMPOTENCY_ORDER = Ordered.HIGHEST_PRECEDENCE + 50;
    private static final int SHUTDOWN_DRAIN_ORDER = Ordered.HIGHEST_PRECEDENCE + 55;

    @Bean
    public FilterRegistrationBean<SecurityHeadersFilter> securityHeadersFilter() {
        return registration(new SecurityHeadersFilter(), SECURITY_HEADERS_ORDER);
    }

    @Bean
    public FilterRegistrationBean<RequestIdFilter> requestIdFilter() {
        return registration(new RequestIdFilter(), REQUEST_ID_ORDER);
    }

    @Bean
    public FilterRegistrationBean<GlobalRateLimitFilter> globalRateLimitFilter(
            RateLimitService rateLimitService, ApplicationProperties properties) {
        RateLimit rl = properties.getRateLimit();
        return registration(new GlobalRateLimitFilter(rateLimitService,
                rl.getGlobalRequestsPerMinute(), rl.getTrustedProxyCount()), RATE_LIMIT_ORDER);
    }

    @Bean
    public FilterRegistrationBean<AuditLogFilter> auditLogFilter(AuditLogService auditLogService) {
        FilterRegistrationBean<AuditLogFilter> bean = new FilterRegistrationBean<>(new AuditLogFilter(auditLogService));
        bean.setOrder(AUDIT_ORDER);
        return bean;
    }

    @Bean
    public FilterRegistrationBean<CsrfFilter> csrfFilter() {
        FilterRegistrationBean<CsrfFilter> bean = new FilterRegistrationBean<>(new CsrfFilter());
        bean.setOrder(CSRF_ORDER);
        return bean;
    }

    @Bean
    public FilterRegistrationBean<IdempotencyFilter> idempotencyFilter(
            IdempotencyService idempotencyService, ObjectMapper objectMapper) {
        FilterRegistrationBean<IdempotencyFilter> bean =
                new FilterRegistrationBean<>(new IdempotencyFilter(idempotencyService, objectMapper));
        bean.setOrder(IDEMPOTENCY_ORDER);
        return bean;
    }

    @Bean
    public FilterRegistrationBean<ShutdownDrainFilter> shutdownDrainFilter(ShutdownFlag shutdownFlag) {
        FilterRegistrationBean<ShutdownDrainFilter> bean =
                new FilterRegistrationBean<>(new ShutdownDrainFilter(shutdownFlag));
        bean.setOrder(SHUTDOWN_DRAIN_ORDER);
        return bean;
    }

    private <T extends jakarta.servlet.Filter> FilterRegistrationBean<T> registration(T filter, int order) {
        FilterRegistrationBean<T> bean = new FilterRegistrationBean<>(filter);
        bean.setOrder(order);
        return bean;
    }
}
