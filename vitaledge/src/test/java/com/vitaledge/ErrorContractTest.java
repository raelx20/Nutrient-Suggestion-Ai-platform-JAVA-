package com.vitaledge;

import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;

/**
 * Contract tests for the standardized error envelope on request-shape errors.
 *
 * <p>Regression: unmatched paths, unsupported methods and unsupported content types were
 * previously swallowed by the {@code Exception} catch-all in {@code GlobalExceptionHandler}
 * and returned HTTP 500 with a logged stack trace.</p>
 *
 * <p>D-16 regression: a database constraint violation (here: duplicate product SKU via
 * the unique index from V4) previously surfaced as HTTP 500; it must map to 409.</p>
 *
 * <p>D-37 regression: deleting a product that carries recommendation history must be
 * refused (HTTP 409 from the service guard, and the V6 RESTRICT foreign key as the raw
 * database backstop) instead of silently cascading away every user's history.</p>
 */
public class ErrorContractTest extends BaseApiTest {

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @Test
    void unknownPathReturns404WithStandardEnvelope() throws Exception {
        mockMvc.perform(get("/api/v1/auth/does-not-exist"))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.type").value("https://api.vitaledge.local/probs/not_found"))
                .andExpect(jsonPath("$.status").value(404));
    }

    /**
     * D-38: the aggregate /health route is permitAll in SecurityConfig but had no
     * mapping - it used to fall through as 500 (and 404 after D-54's NoResourceFound
     * handler). It must answer with the aggregate health body instead.
     */
    @Test
    void aggregateHealthEndpointReturnsAggregateBody() throws Exception {
        mockMvc.perform(get("/health"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("UP"))
                .andExpect(jsonPath("$.service").value("vitaledge-api"));
    }

    /**
     * D-38: products.name is UNIQUE since V1 - a duplicate name is a constraint
     * violation and must surface as 409 with the standard envelope, never 500.
     * (The duplicate-SKU path below proves the same for the V4 index.)
     */
    @Test
    void duplicateProductNameCreateReturns409WithStandardEnvelope() throws Exception {
        String seededName = jdbcTemplate.queryForObject(
                "SELECT name FROM products ORDER BY sku LIMIT 1", String.class);
        String email = newVerifiedUser();
        String adminToken = grantAdminAndLogin(email);

        mockMvc.perform(post("/api/v1/admin/products")
                        .header("Authorization", "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"name":"%s","sku":"SKU-DUPNAME-%s","categoryCode":"SPORTS",
                                 "category":"high","ageGroup":"adults","status":"DRAFT"}
                                """.formatted(seededName, System.nanoTime())))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.type")
                        .value("https://api.vitaledge.local/probs/resource_conflict"));
    }

    @Test
    void unsupportedMethodReturns405WithStandardEnvelope() throws Exception {
        mockMvc.perform(post("/api/v1/products"))
                .andExpect(status().isMethodNotAllowed())
                .andExpect(jsonPath("$.type")
                        .value("https://api.vitaledge.local/probs/method_not_allowed"));
    }

    @Test
    void unsupportedContentTypeReturns415WithStandardEnvelope() throws Exception {
        mockMvc.perform(post("/api/v1/auth/login")
                        .contentType(MediaType.TEXT_PLAIN)
                        .content("not-json"))
                .andExpect(status().isUnsupportedMediaType())
                .andExpect(jsonPath("$.type")
                        .value("https://api.vitaledge.local/probs/unsupported_media_type"));
    }

    @Test
    void duplicateSkuCreateReturns409WithStandardEnvelope() throws Exception {
        String email = newVerifiedUser();
        String adminToken = grantAdminAndLogin(email);

        // SKU-0001 is seeded by V2 -> ProductService.create has no pre-check, so this
        // hits ux_products_sku and must surface as 409 RESOURCE_CONFLICT, not 500.
        mockMvc.perform(post("/api/v1/admin/products")
                        .header("Authorization", "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"name":"Duplicate SKU Probe","sku":"SKU-0001","categoryCode":"SPORTS",
                                 "category":"high","ageGroup":"adults","status":"ACTIVE"}
                                """))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.type")
                        .value("https://api.vitaledge.local/probs/resource_conflict"));
    }

    @Test
    void deleteBlockedWhenRecommendationHistoryExists() throws Exception {
        String email = newVerifiedUser();
        String adminToken = grantAdminAndLogin(email);
        String productId = createDraftProduct(adminToken, "Guarded Probe", "SKU-GUARD-" + System.nanoTime());
        String userId = jdbcTemplate.queryForObject(
                "SELECT id FROM users WHERE email = ?", String.class, email);
        String sessionId = seedSessionAndRecommendation(userId, productId);

        // D-37: the service guard refuses before any row is touched
        mockMvc.perform(delete("/api/v1/admin/products/{id}", productId)
                        .header("Authorization", "Bearer " + adminToken))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.type")
                        .value("https://api.vitaledge.local/probs/PRODUCT_HAS_RECOMMENDATION_HISTORY"));

        // history and session removal lets the delete through - also restores the
        // product count so SeedStateTest's canonical count of 10 still holds
        jdbcTemplate.update("DELETE FROM recommendations WHERE product_id = CAST(? AS uuid)", productId);
        jdbcTemplate.update("DELETE FROM assessment_sessions WHERE id = CAST(? AS uuid)", sessionId);
        mockMvc.perform(delete("/api/v1/admin/products/{id}", productId)
                        .header("Authorization", "Bearer " + adminToken))
                .andExpect(status().isOk());
    }

    @Test
    void deleteSucceedsWithoutRecommendationHistory() throws Exception {
        String email = newVerifiedUser();
        String adminToken = grantAdminAndLogin(email);
        String productId = createDraftProduct(adminToken, "Uncontested Probe", "SKU-OK-" + System.nanoTime());

        mockMvc.perform(delete("/api/v1/admin/products/{id}", productId)
                        .header("Authorization", "Bearer " + adminToken))
                .andExpect(status().isOk());
    }

    @Test
    void databaseRestrictsDeletingProductsWithHistory() throws Exception {
        String email = newVerifiedUser();
        String adminToken = grantAdminAndLogin(email);
        String productId = createDraftProduct(adminToken, "Backstop Probe", "SKU-DB-" + System.nanoTime());
        String userId = jdbcTemplate.queryForObject(
                "SELECT id FROM users WHERE email = ?", String.class, email);
        String sessionId = seedSessionAndRecommendation(userId, productId);

        // V6 RESTRICT backstop: even a code path that bypasses the service guard cannot
        // delete the product row while history references it (FK was CASCADE in V1 - this
        // assertion fails if the V6 placeholder mis-expands and the old FK survives).
        assertThrows(DataIntegrityViolationException.class,
                () -> jdbcTemplate.update("DELETE FROM products WHERE id = CAST(? AS uuid)", productId),
                "V6 ON DELETE RESTRICT must block deleting a product with history");

        // cleanup: remove history, then the product is deletable again
        jdbcTemplate.update("DELETE FROM recommendations WHERE product_id = CAST(? AS uuid)", productId);
        jdbcTemplate.update("DELETE FROM assessment_sessions WHERE id = CAST(? AS uuid)", sessionId);
        jdbcTemplate.update("DELETE FROM products WHERE id = CAST(? AS uuid)", productId);
    }

    /** Grants the seeded ADMIN role (V2) and returns a token for the given user. */
    private String grantAdminAndLogin(String email) throws Exception {
        jdbcTemplate.update(
                "INSERT INTO user_roles (user_id, role_id) "
                        + "SELECT id, CAST('20000000-0000-0000-0000-000000000002' AS uuid) "
                        + "FROM users WHERE email = ?", email);
        return loginAndGetAccessToken(email, "StrongPass123!");
    }

    /** Creates a DRAFT product through the admin API (never visible to listActive). */
    private String createDraftProduct(String adminToken, String name, String sku) throws Exception {
        var result = mockMvc.perform(post("/api/v1/admin/products")
                        .header("Authorization", "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"name":"%s","sku":"%s","categoryCode":"SPORTS",
                                 "category":"high","ageGroup":"adults","status":"DRAFT"}
                                """.formatted(name, sku)))
                .andExpect(status().isCreated())
                .andReturn();
        return objectMapper.readTree(result.getResponse().getContentAsString()).path("id").asText();
    }

    /**
     * Seeds one assessment session and one recommendation row for the product (raw SQL -
     * deliberately independent of the assessment service so the test controls exactly
     * which history exists). Returns the session id for cleanup.
     */
    private String seedSessionAndRecommendation(String userId, String productId) {
        String sessionId = UUID.randomUUID().toString();
        jdbcTemplate.update(
                "INSERT INTO assessment_sessions (id, user_id, status, started_at, created_at, updated_at) "
                        + "VALUES (CAST(? AS uuid), CAST(? AS uuid), 'in_progress', now(), now(), now())",
                sessionId, userId);
        jdbcTemplate.update(
                "INSERT INTO recommendations (id, user_id, assessment_id, product_id, recommended_at, "
                        + "confidence, rank, created_at, updated_at) "
                        + "VALUES (CAST(? AS uuid), CAST(? AS uuid), CAST(? AS uuid), CAST(? AS uuid), "
                        + "now(), 0.8, 1, now(), now())",
                UUID.randomUUID().toString(), userId, sessionId, productId);
        return sessionId;
    }
}
