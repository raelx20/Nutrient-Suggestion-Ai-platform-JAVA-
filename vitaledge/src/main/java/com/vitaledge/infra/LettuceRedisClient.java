package com.vitaledge.infra;

import java.util.List;
import java.util.Set;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.data.redis.core.Cursor;
import org.springframework.data.redis.core.ScanOptions;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.script.DefaultRedisScript;
import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.Timer;

/**
 * Lettuce-backed {@link RedisClient}. The sliding-window limit runs as a single
 * atomic Lua script so concurrent requests cannot race the counter.
 *
 * <p>The {@link StringRedisTemplate} is resolved lazily through an
 * {@link ObjectProvider} because the Redis auto-configuration may be active or excluded
 * depending on the application context; when it is absent the client fails loudly instead
 * of silently degrading.</p>
 */
public class LettuceRedisClient implements RedisClient {

    private static final Logger log = LoggerFactory.getLogger(LettuceRedisClient.class);

    private static final DefaultRedisScript<Boolean> SLIDING_WINDOW_SCRIPT =
            new DefaultRedisScript<>("""
                    redis.call('ZREMRANGEBYSCORE', KEYS[1], 0, ARGV[1] - ARGV[2])
                    local count = redis.call('ZCARD', KEYS[1])
                    local cost = tonumber(ARGV[5])
                    if count + cost > tonumber(ARGV[3]) then
                        return false
                    end
                    for i = 1, cost do
                        redis.call('ZADD', KEYS[1], ARGV[1], ARGV[4] .. '-' .. i)
                    end
                    redis.call('EXPIRE', KEYS[1], ARGV[2])
                    return true
                    """, Boolean.class);

    private final ObjectProvider<StringRedisTemplate> templateProvider;
    private final ObjectProvider<MeterRegistry> meterRegistryProvider;

    public LettuceRedisClient(ObjectProvider<StringRedisTemplate> templateProvider,
                              ObjectProvider<MeterRegistry> meterRegistryProvider) {
        this.templateProvider = templateProvider;
        this.meterRegistryProvider = meterRegistryProvider;
    }

    /**
     * @throws IllegalStateException if Redis is not configured for this context
     */
    private StringRedisTemplate redis() {
        StringRedisTemplate template = templateProvider.getIfAvailable();
        if (template == null) {
            throw new IllegalStateException(
                    "StringRedisTemplate is not available; Redis auto-configuration is disabled");
        }
        return template;
    }

    @Override
    public String get(String key) {
        return time("get", () -> redis().opsForValue().get(key));
    }

    @Override
    public void setex(String key, long ttlSeconds, String value) {
        time("setex", () -> {
            redis().opsForValue().set(key, value, java.time.Duration.ofSeconds(ttlSeconds));
            return null;
        });
    }

    @Override
    public void delete(String key) {
        time("delete", () -> {
            redis().delete(key);
            return null;
        });
    }

    @Override
    public long deletePattern(String pattern) {
        return time("deletePattern", () -> {
            long deleted = 0;
            try (Cursor<String> cursor = redis().scan(ScanOptions.scanOptions().match(pattern).count(100).build())) {
                Set<String> batch = new java.util.LinkedHashSet<>();
                while (cursor.hasNext()) {
                    batch.add(cursor.next());
                    if (batch.size() >= 100) {
                        deleted += flush(batch);
                    }
                }
                deleted += flush(batch);
            } catch (Exception e) {
                log.warn("Redis SCAN/DEL for pattern {} failed: {}", pattern, e.getMessage());
            }
            return deleted;
        });
    }

    private long flush(Set<String> keys) {
        if (keys.isEmpty()) {
            return 0;
        }
        Long removed = redis().delete(keys);
        keys.clear();
        return removed == null ? 0 : removed;
    }

    @Override
    public boolean exists(String key) {
        return time("exists", () -> Boolean.TRUE.equals(redis().hasKey(key)));
    }

    @Override
    public boolean ping() {
        return time("ping", () -> {
            try {
                return "PONG".equalsIgnoreCase(
                        redis().getConnectionFactory().getConnection().ping());
            } catch (Exception e) {
                log.warn("Redis ping failed: {}", e.getMessage());
                return false;
            }
        });
    }

    @Override
    public boolean slidingWindowAllow(String key, int cost, int limit, int windowSeconds) {
        StringRedisTemplate template = redis();
        try {
            long now = System.currentTimeMillis();
            String member = java.util.UUID.randomUUID().toString();
            Boolean allowed = time("slidingWindowAllow", () -> template.execute(SLIDING_WINDOW_SCRIPT, List.of(key),
                    String.valueOf(now), String.valueOf(windowSeconds * 1000L),
                    String.valueOf(limit), member, String.valueOf(cost)));
            return Boolean.TRUE.equals(allowed);
        } catch (Exception e) {
            log.warn("Sliding window check for {} failed: {}", key, e.getMessage());
            throw new IllegalStateException("Rate limit check failed: " + e.getMessage(), e);
        }
    }

    /**
     * Times a Redis operation, recording a counter and timer tagged by operation
     * and outcome (success/error). When no {@link MeterRegistry} is available, the
     * call proceeds without recording metrics.
     */
    private <T> T time(String operation, ThrowingSupplier<T> supplier) {
        MeterRegistry registry = meterRegistryProvider.getIfAvailable();
        if (registry == null) {
            try {
                return supplier.get();
            } catch (Exception e) {
                throw new IllegalStateException("Redis operation failed: " + operation, e);
            }
        }
        Timer.Sample sample = Timer.start(registry);
        try {
            T result = supplier.get();
            registry.counter("vitaledge.redis.operations.total", "operation", operation, "outcome", "success").increment();
            sample.stop(registry.timer("vitaledge.redis.operation.duration",
                    "operation", operation, "outcome", "success"));
            return result;
        } catch (Exception e) {
            registry.counter("vitaledge.redis.operations.total", "operation", operation, "outcome", "error").increment();
            sample.stop(registry.timer("vitaledge.redis.operation.duration",
                    "operation", operation, "outcome", "error"));
            throw new IllegalStateException("Redis operation failed: " + operation, e);
        }
    }

    @FunctionalInterface
    private interface ThrowingSupplier<T> {
        T get() throws Exception;
    }
}
