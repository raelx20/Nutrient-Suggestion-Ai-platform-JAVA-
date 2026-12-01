package com.vitaledge.web.controller;

import com.vitaledge.service.CacheService;
import java.util.Map;
import javax.sql.DataSource;
import org.springframework.http.ResponseEntity;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
public class HealthController {

    private final CacheService cacheService;
    private final JdbcTemplate jdbcTemplate;

    public HealthController(CacheService cacheService, DataSource dataSource) {
        this.cacheService = cacheService;
        this.jdbcTemplate = new JdbcTemplate(dataSource);
    }

    /**
     * D-38: the aggregate {@code /health} route is explicitly permitAll in
     * SecurityConfig but had no mapping - a request to it fell through to the
     * NoResourceFoundException handler (404, and 500 before D-54's fix). It now
     * reports the same aggregate state as readiness (200 UP / 503 DEGRADED).
     */
    @GetMapping("/health")
    public ResponseEntity<Map<String, Object>> health() {
        return readiness();
    }

    /**
     * Liveness probe: the process is alive and able to serve requests.
     * Does NOT check DB or Redis — a transient dependency issue should not
     * cause the container to be restarted.
     */
    @GetMapping("/health/live")
    public ResponseEntity<Map<String, Object>> liveness() {
        return ResponseEntity.ok(Map.of(
                "status", "UP",
                "service", "vitaledge-api"));
    }

    /**
     * Readiness probe: the service is ready to accept traffic.
     * Checks BOTH database and Redis — if either is down, the container is
     * not ready and traffic should not be routed to it.
     */
    @GetMapping("/health/ready")
    public ResponseEntity<Map<String, Object>> readiness() {
        boolean cacheUp = false;
        try {
            cacheUp = cacheService.ping();
        } catch (Exception e) {
            cacheUp = false;
        }

        boolean dbUp = false;
        try {
            jdbcTemplate.queryForObject("SELECT 1", Integer.class);
            dbUp = true;
        } catch (Exception e) {
            dbUp = false;
        }

        boolean ready = cacheUp && dbUp;
        Map<String, Object> body = Map.of(
                "status", ready ? "UP" : "DEGRADED",
                "service", "vitaledge-api",
                "checks", Map.of(
                        "redis", cacheUp ? "UP" : "DOWN",
                        "database", dbUp ? "UP" : "DOWN"));
        return ready
                ? ResponseEntity.ok(body)
                : ResponseEntity.status(503).body(body);
    }
}
