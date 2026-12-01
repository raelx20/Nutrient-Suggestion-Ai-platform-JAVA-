package com.vitaledge.service;

import com.vitaledge.infra.RedisClient;
import org.springframework.stereotype.Service;
import tools.jackson.databind.ObjectMapper;

import java.time.Duration;

/**
 * Idempotency key store for non-idempotent writes (POST/PUT/PATCH/DELETE).
 *
 * <p>Clients send an {@code Idempotency-Key} header on mutating requests. The
 * server stores the (status, body, headers) of the first response keyed by
 * {@code idempotency:<key>}. Replays of the same key return the stored response
 * without re-executing, so safe retries (e.g. mobile network timeouts) never
 * duplicate effects.</p>
 *
 * <p>Entries are TTL-bound (24h) so the store does not grow unboundedly.</p>
 */
@Service
public class IdempotencyService {

    private static final long TTL_SECONDS = Duration.ofHours(24).getSeconds();
    private static final String PREFIX = "idempotency:";

    private final RedisClient redis;
    private final ObjectMapper mapper;

    public IdempotencyService(RedisClient redis, ObjectMapper mapper) {
        this.redis = redis;
        this.mapper = mapper;
    }

    /**
     * Check whether an idempotency key has already been processed. If so, return
     * the stored response; otherwise return {@code null} and the caller proceeds.
     */
    public IdempotentResponse get(String key) {
        if (key == null || key.isBlank()) {
            return null;
        }
        String raw = redis.get(PREFIX + key);
        if (raw == null) {
            return null;
        }
        try {
            return mapper.readValue(raw, IdempotentResponse.class);
        } catch (Exception e) {
            return null;
        }
    }

    /**
     * Store the response for an idempotency key. Call this after successfully
     * processing a mutating request.
     */
    public void put(String key, int status, String body) {
        if (key == null || key.isBlank()) {
            return;
        }
        try {
            IdempotentResponse entry = new IdempotentResponse(status, body);
            redis.setex(PREFIX + key, TTL_SECONDS, mapper.writeValueAsString(entry));
        } catch (Exception e) {
            // Best effort: failure to store idempotency record must not block the request.
        }
    }

    public record IdempotentResponse(int status, String body) {
    }
}
