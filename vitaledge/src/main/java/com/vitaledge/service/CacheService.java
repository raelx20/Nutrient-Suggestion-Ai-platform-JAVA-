package com.vitaledge.service;

import com.vitaledge.infra.RedisClient;
import java.util.Optional;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutionException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

/**
 * Namespaced cache helper. Ports {@code utils/cache.py} (RedisCache) using the
 * configured namespace prefix so the cache never collides across deployments.
 *
 * <p>Cache failure policy: {@code get}, {@code set}, {@code delete}, and
 * {@code deleteByPattern} all fail open — on Redis failure they log a warning and
 * degrade gracefully (callers fall back to the database). This is acceptable because
 * the cache is a performance optimization, not a correctness dependency.</p>
 *
 * <p>Cache stampede protection: {@code get} uses single-flight semantics — if multiple
 * threads request the same missing key concurrently, only one performs the underlying
 * {@code RedisClient.get}; the others wait for the result. This prevents a cache miss
 * from causing a thundering herd of database queries.</p>
 */
@Service
public class CacheService {

    private static final Logger log = LoggerFactory.getLogger(CacheService.class);

    private final RedisClient redis;
    private final String namespace;

    /**
     * In-flight cache loads, keyed by full cache key. Used for single-flight
     * stampede protection: concurrent requests for the same missing key share one
     * underlying Redis read.
     */
    private final ConcurrentHashMap<String, CompletableFuture<Optional<String>>> inFlight = new ConcurrentHashMap<>();

    public CacheService(RedisClient redis, com.vitaledge.config.ApplicationProperties properties) {
        this.redis = redis;
        this.namespace = properties.getCache().getNamespace();
    }

    public Optional<String> get(String key) {
        String fullKey = fullKey(key);
        // Single-flight: if another thread is already loading this key, wait for it.
        CompletableFuture<Optional<String>> existing = inFlight.get(fullKey);
        if (existing != null) {
            try {
                return existing.get();
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                throw new CompletionException(e);
            } catch (ExecutionException e) {
                throw e.getCause() instanceof RuntimeException re ? re : new CompletionException(e);
            }
        }

        CompletableFuture<Optional<String>> future = CompletableFuture.supplyAsync(() -> {
            try {
                return Optional.ofNullable(redis.get(fullKey));
            } catch (Exception e) {
                log.warn("Cache get failed for {}: {}", key, e.getMessage());
                return Optional.empty();
            }
        });

        CompletableFuture<Optional<String>> previous = inFlight.putIfAbsent(fullKey, future);
        if (previous != null) {
            // Another thread registered first — wait for its result.
            try {
                return previous.get();
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                throw new CompletionException(e);
            } catch (ExecutionException e) {
                throw e.getCause() instanceof RuntimeException re ? re : new CompletionException(e);
            }
        }

        try {
            return future.get();
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new CompletionException(e);
        } catch (ExecutionException e) {
            throw e.getCause() instanceof RuntimeException re ? re : new CompletionException(e);
        } finally {
            inFlight.remove(fullKey, future);
        }
    }

    public void set(String key, String value, long ttlSeconds) {
        try {
            redis.setex(fullKey(key), ttlSeconds, value);
        } catch (Exception e) {
            log.warn("Cache set failed for {}: {}", key, e.getMessage());
        }
    }

    public void delete(String key) {
        try {
            redis.delete(fullKey(key));
        } catch (Exception e) {
            log.warn("Cache delete failed for {}: {}", key, e.getMessage());
        }
    }

    public void deleteByPattern(String pattern) {
        try {
            redis.deletePattern(fullKey(pattern));
        } catch (Exception e) {
            log.warn("Cache pattern delete failed for {}: {}", pattern, e.getMessage());
        }
    }

    public boolean ping() {
        return redis.ping();
    }

    private String fullKey(String key) {
        return namespace + ":" + key;
    }
}