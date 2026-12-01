package com.vitaledge.infra;

/**
 * Minimal Redis operations used by the application. Kept behind an interface so that
 * tests can substitute an in-memory implementation without requiring a running Redis.
 */
public interface RedisClient {

    String get(String key);

    void setex(String key, long ttlSeconds, String value);

    void delete(String key);

    /** Delete keys matching the glob pattern using SCAN semantics. Returns count deleted. */
    long deletePattern(String pattern);

    boolean exists(String key);

    boolean ping();

    /**
     * Sliding-window rate limit check (atomic). Consumes one slot.
     *
     * @return true when the request is allowed, false when the limit is exceeded
     */
    default boolean slidingWindowAllow(String key, int limit, int windowSeconds) {
        return slidingWindowAllow(key, 1, limit, windowSeconds);
    }

    /**
     * Sliding-window rate limit check charging {@code cost} slots in one atomic step
     * (D-42: the assessment answers endpoint counts per ANSWER, not per HTTP call).
     * All-or-nothing: when the window cannot fit the whole cost, {@code false} is
     * returned and <b>no</b> slots are consumed.
     *
     * @param cost how many slots this operation takes (must be &gt;= 0)
     * @return true when allowed (cost slots consumed), false otherwise (none consumed)
     */
    boolean slidingWindowAllow(String key, int cost, int limit, int windowSeconds);
}