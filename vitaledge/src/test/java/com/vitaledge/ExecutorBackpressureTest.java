package com.vitaledge;

import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executor;
import java.util.concurrent.Future;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.scheduling.concurrent.ThreadPoolTaskExecutor;

/**
 * B-7 regression: executor backpressure.
 *
 * <p>Verifies that when executor queues are full, the rejection policy kicks in
 * instead of silently dropping tasks:
 * - {@code auditLogExecutor} uses {@link
 *   java.util.concurrent.ThreadPoolExecutor.CallerRunsPolicy} — when the queue
 *   is full, the caller thread executes the task (synchronous logging is
 *   acceptable).
 * - {@code aiExecutor} uses {@link
 *   java.util.concurrent.ThreadPoolExecutor.AbortPolicy} — when the queue is
 *   full, the task is rejected with {@link RejectedExecutionException} (AI
 *   generation is best-effort, blocking the chat reply is worse than dropping).
 * </p>
 */
@SpringBootTest
@ActiveProfiles("test")
class ExecutorBackpressureTest {

    @Autowired
    @org.springframework.beans.factory.annotation.Qualifier("auditLogExecutor")
    private Executor auditLogExecutor;

    @Autowired
    @org.springframework.beans.factory.annotation.Qualifier("aiExecutor")
    private Executor aiExecutor;

    @Test
    void auditLogExecutorCallerRunsPolicyUnderLoad() throws Exception {
        ThreadPoolTaskExecutor auditExecutor = (ThreadPoolTaskExecutor) auditLogExecutor;
        java.util.concurrent.ExecutorService auditExecutorService = auditExecutor.getThreadPoolExecutor();

        // Queue capacity is 100. Submit 110 instant tasks.
        // First 2 go to core threads, next 98 go to queue, last 10 are executed
        // by the caller thread (CallerRunsPolicy). No task is silently dropped.
        int totalTasks = 110;
        CountDownLatch latch = new CountDownLatch(totalTasks);
        List<Future<?>> futures = new ArrayList<>();

        for (int i = 0; i < totalTasks; i++) {
            final int taskId = i;
            futures.add(auditExecutorService.submit(() -> {
                latch.countDown();
                return taskId;
            }));
        }

        // All tasks complete quickly (instant tasks)
        latch.await(10, TimeUnit.SECONDS);
        assertTrue(latch.getCount() == 0, "Some tasks were not completed");

        // All futures should complete successfully
        for (Future<?> f : futures) {
            f.get();
        }
    }

    @Test
    void aiExecutorAbortPolicyUnderLoad() throws Exception {
        ThreadPoolTaskExecutor aiExecutorBean = (ThreadPoolTaskExecutor) aiExecutor;
        java.util.concurrent.ExecutorService aiExecutorService = aiExecutorBean.getThreadPoolExecutor();

        // Queue capacity is 100. Submit 100 slow tasks to fill the queue,
        // then submit 10 more immediately - they should be rejected.
        int queueSize = 100;
        int extraTasks = 10;

        for (int i = 0; i < queueSize; i++) {
            aiExecutorService.submit(() -> {
                try {
                    Thread.sleep(5000); // slow task to keep queue full
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                }
            });
        }

        // Immediately submit more tasks - queue should be full
        int rejectedCount = 0;
        for (int i = 0; i < extraTasks; i++) {
            try {
                aiExecutorService.submit(() -> {
                    try {
                        Thread.sleep(10);
                    } catch (InterruptedException e) {
                        Thread.currentThread().interrupt();
                    }
                });
            } catch (RejectedExecutionException e) {
                rejectedCount++;
            }
        }

        // At least some tasks should be rejected (queue is full)
        assertTrue(rejectedCount > 0, "Expected some rejections under load");

        // Let queued tasks complete
        Thread.sleep(6000);
    }
}
