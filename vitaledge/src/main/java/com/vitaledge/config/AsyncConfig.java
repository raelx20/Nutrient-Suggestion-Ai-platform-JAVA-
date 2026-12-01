package com.vitaledge.config;

import java.util.concurrent.Executor;
import java.util.concurrent.RejectedExecutionHandler;
import java.util.concurrent.ThreadPoolExecutor;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.scheduling.annotation.EnableAsync;
import org.springframework.scheduling.concurrent.ThreadPoolTaskExecutor;

/**
 * Async execution for non-blocking jobs (audit logging, AI orchestration,
 * recommendation generation). Mirrors the source project's Celery workers.
 *
 * <p>Executor backpressure (B7): each executor has an explicit rejection policy
 * and graceful shutdown. The audit log executor uses {@link
 * ThreadPoolExecutor.CallerRunsPolicy} — when the queue is full, the caller
 * thread executes the task, which is acceptable for audit logging (the request
 * thread performs the logging synchronously). The AI executor uses {@link
 * ThreadPoolExecutor.AbortPolicy} — when the queue is full, the task is
 * rejected, preventing AI generation from blocking chat response threads.
 * Both executors wait for task completion on shutdown with a bounded timeout.
 * </p>
 */
@Configuration
@EnableAsync
public class AsyncConfig {

    @Bean(name = "auditLogExecutor")
    public Executor auditLogExecutor() {
        return executor(2, 8, "audit-", new ThreadPoolExecutor.CallerRunsPolicy());
    }

    @Bean(name = "aiExecutor")
    public Executor aiExecutor() {
        return executor(2, 4, "ai-", new ThreadPoolExecutor.AbortPolicy());
    }

    private Executor executor(int core, int max, String prefix,
                              RejectedExecutionHandler rejectionPolicy) {
        ThreadPoolTaskExecutor executor = new ThreadPoolTaskExecutor();
        executor.setCorePoolSize(core);
        executor.setMaxPoolSize(max);
        executor.setQueueCapacity(100);
        executor.setThreadNamePrefix(prefix);
        executor.setRejectedExecutionHandler(rejectionPolicy);
        executor.setWaitForTasksToCompleteOnShutdown(true);
        executor.setAwaitTerminationSeconds(30);
        executor.initialize();
        return executor;
    }
}