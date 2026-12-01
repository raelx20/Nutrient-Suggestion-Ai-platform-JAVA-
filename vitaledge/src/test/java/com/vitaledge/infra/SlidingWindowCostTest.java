package com.vitaledge.infra;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

/**
 * D-42 unit coverage for cost-aware sliding-window rate limiting (the in-memory twin
 * of the production Lua script in {@code LettuceRedisClient} - both must implement the
 * same all-or-nothing semantics):
 *
 * <ul>
 *   <li>a batch of cost N consumes N slots,</li>
 *   <li>a REJECTED batch consumes ZERO slots (otherwise a client hammering the endpoint
 *       would exhaust its own window even when every request was rejected),</li>
 *   <li>cost greater than the limit is always rejected (a single batch can never fit).</li>
 * </ul>
 */
class SlidingWindowCostTest {

    private final InMemoryRedisClient redis = new InMemoryRedisClient();

    @Test
    void batchConsumesNSlots() {
        assertTrue(redis.slidingWindowAllow("k", 3, 10, 3600), "cost 3 within limit 10");
        assertTrue(redis.slidingWindowAllow("k", 5, 10, 3600), "3+5=8 within limit 10");
        // 8 slots used: 2 left - a cost-3 batch no longer fits
        assertFalse(redis.slidingWindowAllow("k", 3, 10, 3600));
        // ...but a cost-2 batch still does
        assertTrue(redis.slidingWindowAllow("k", 2, 10, 3600));
    }

    @Test
    void rejectedBatchConsumesNothing() {
        assertTrue(redis.slidingWindowAllow("k", 9, 10, 3600));
        // 9/10 used; cost 2 does not fit -> rejected, and must NOT eat a slot
        assertFalse(redis.slidingWindowAllow("k", 2, 10, 3600));
        assertFalse(redis.slidingWindowAllow("k", 2, 10, 3600), "rejections must not accumulate");
        // exactly one slot is free - only cost 1 fits now
        assertTrue(redis.slidingWindowAllow("k", 1, 10, 3600));
        assertFalse(redis.slidingWindowAllow("k", 1, 10, 3600), "window now full");
    }

    @Test
    void costExceedingLimitIsAlwaysRejected() {
        assertFalse(redis.slidingWindowAllow("k", 11, 10, 3600), "cost > limit can never fit");
        assertFalse(redis.slidingWindowAllow("k", 10, 9, 3600));
        // nothing was consumed by the two rejections: a full-limit batch still fits
        assertTrue(redis.slidingWindowAllow("k", 10, 10, 3600));
    }

    @Test
    void defaultThreeArgDelegateChargesOneSlot() {
        // the pre-cost API (used by every other limiter) must keep charging exactly 1
        assertTrue(redis.slidingWindowAllow("k", 2, 60));
        assertTrue(redis.slidingWindowAllow("k", 2, 60));
        assertFalse(redis.slidingWindowAllow("k", 2, 60), "third single-slot call exceeds limit 2");
    }

    @Test
    void windowExpiryFreesCostSlots() throws InterruptedException {
        assertTrue(redis.slidingWindowAllow("k", 10, 10, 1), "fills the window");
        assertFalse(redis.slidingWindowAllow("k", 1, 10, 1));
        Thread.sleep(1200); // 1s window + slack
        assertTrue(redis.slidingWindowAllow("k", 10, 10, 1), "expired slots are reclaimed");
    }

    @Test
    void costZeroIsAllowedEvenWhenWindowFull() {
        assertTrue(redis.slidingWindowAllow("k", 5, 5, 3600));
        // degenerate cost 0: nothing charged, always allowed (defensive; callers pass >= 1)
        assertTrue(redis.slidingWindowAllow("k", 0, 5, 3600));
        // and it genuinely charged nothing - a full window is still full
        assertFalse(redis.slidingWindowAllow("k", 1, 5, 3600));
    }
}
