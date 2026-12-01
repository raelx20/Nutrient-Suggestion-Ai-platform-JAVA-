package com.vitaledge.web.controller;

import static org.junit.jupiter.api.Assertions.assertEquals;

import com.vitaledge.service.CacheService;
import java.sql.SQLException;
import java.util.Map;
import javax.sql.DataSource;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.mockito.Mockito;

/**
 * B10: unit tests for {@link HealthController} readiness behavior.
 *
 * <p>Hermetic: no Spring context. {@link CacheService} (Redis) is mocked and a real
 * in-memory H2 {@link DataSource} is used for the database, so both the "all
 * dependencies up" and "one dependency down" paths are exercised deterministically.
 * This verifies the B10 contract that {@code /health/ready} returns 200 only when
 * <em>both</em> database and Redis are up, and 503 otherwise.</p>
 */
class HealthControllerTest {

    @Test
    void readinessReturnsUpWhenDbAndRedisAreUp() throws Exception {
        CacheService cache = Mockito.mock(CacheService.class);
        Mockito.when(cache.ping()).thenReturn(true);

        HealthController controller = new HealthController(cache, dbUpDataSource());

        ResponseEntity<Map<String, Object>> res = controller.readiness();
        assertEquals(HttpStatus.OK, res.getStatusCode());
        assertEquals("UP", res.getBody().get("status"));

        @SuppressWarnings("unchecked")
        Map<String, Object> checks = (Map<String, Object>) res.getBody().get("checks");
        assertEquals("UP", checks.get("database"));
        assertEquals("UP", checks.get("redis"));
    }

    @Test
    void readinessReturns503WhenRedisIsDown() throws Exception {
        CacheService cache = Mockito.mock(CacheService.class);
        Mockito.when(cache.ping()).thenThrow(new RuntimeException("redis down"));

        HealthController controller = new HealthController(cache, dbUpDataSource());

        ResponseEntity<Map<String, Object>> res = controller.readiness();
        assertEquals(HttpStatus.SERVICE_UNAVAILABLE, res.getStatusCode());
        assertEquals("DEGRADED", res.getBody().get("status"));

        @SuppressWarnings("unchecked")
        Map<String, Object> checks = (Map<String, Object>) res.getBody().get("checks");
        assertEquals("UP", checks.get("database"));
        assertEquals("DOWN", checks.get("redis"));
    }

    @Test
    void readinessReturns503WhenDbIsDown() throws Exception {
        CacheService cache = Mockito.mock(CacheService.class);
        Mockito.when(cache.ping()).thenReturn(true);

        HealthController controller = new HealthController(cache, dbDownDataSource());

        ResponseEntity<Map<String, Object>> res = controller.readiness();
        assertEquals(HttpStatus.SERVICE_UNAVAILABLE, res.getStatusCode());
        assertEquals("DEGRADED", res.getBody().get("status"));
    }

    private DataSource dbUpDataSource() {
        DriverManagerDataSource ds = new DriverManagerDataSource();
        ds.setDriverClassName("org.h2.Driver");
        ds.setUrl("jdbc:h2:mem:healthtest;DB_CLOSE_DELAY=-1");
        ds.setUsername("sa");
        ds.setPassword("");
        return ds;
    }

    private DataSource dbDownDataSource() throws SQLException {
        DataSource ds = Mockito.mock(DataSource.class);
        Mockito.when(ds.getConnection()).thenThrow(new SQLException("db down"));
        return ds;
    }
}
