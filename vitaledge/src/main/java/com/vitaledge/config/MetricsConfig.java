package com.vitaledge.config;

import io.micrometer.core.instrument.Gauge;
import io.micrometer.core.instrument.MeterRegistry;
import jakarta.annotation.PostConstruct;
import java.util.concurrent.Executor;
import java.util.concurrent.ThreadPoolExecutor;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.context.annotation.Configuration;

/**
 * Registers custom metrics not covered by Micrometer auto-configuration:
 * executor queue sizes.
 *
 * <p>HTTP latency/errors ({@code http.server.requests}), JVM ({@code jvm.*}),
 * and HikariCP ({@code hikaricp.*}) metrics are provided automatically by
 * Micrometer + Spring Boot Actuator once {@code micrometer-registry-prometheus}
 * is on the classpath.</p>
 *
 * <p>Redis operation metrics are registered in LettuceRedisClient;
 * AI-provider call metrics are registered in AIOrchestratorService.</p>
 */
@Configuration
public class MetricsConfig {

    private final MeterRegistry registry;
    private final Executor auditLogExecutor;
    private final Executor aiExecutor;

    public MetricsConfig(MeterRegistry registry,
                         @Qualifier("auditLogExecutor") Executor auditLogExecutor,
                         @Qualifier("aiExecutor") Executor aiExecutor) {
        this.registry = registry;
        this.auditLogExecutor = auditLogExecutor;
        this.aiExecutor = aiExecutor;
    }

    @PostConstruct
    void init() {
        // Executor queue sizes (gauge: current queue depth)
        Gauge.builder("vitaledge.executor.queue.size", auditLogExecutor,
                e -> queueSize(e))
                .tag("executor", "audit-log")
                .register(registry);
        Gauge.builder("vitaledge.executor.queue.size", aiExecutor,
                e -> queueSize(e))
                .tag("executor", "ai")
                .register(registry);
    }

    private double queueSize(Executor executor) {
        if (executor instanceof org.springframework.scheduling.concurrent.ThreadPoolTaskExecutor ttpe) {
            return ttpe.getThreadPoolExecutor().getQueue().size();
        }
        return -1;
    }
}
