package com.vitaledge;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.vitaledge.domain.product.Product;
import com.vitaledge.repository.ProductRepository;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.MvcResult;

/**
 * D-49 regression tests: audit columns and UTC timestamps.
 *
 * <p>V7 added {@code created_by}/{@code updated_by} (nullable) to every BaseEntity table;
 * Spring Data auditing ({@code JpaAuditingConfig}) populates them from the authenticated
 * principal, or the literal {@code "system"} when no principal exists. All timestamps are
 * written as UTC wall-clock values so they agree with the {@code timestamptz} columns
 * interpreted through {@code hibernate.jdbc.time_zone: UTC} - previously
 * {@code LocalDateTime.now()} wrote server-zone time (the dev machine runs +05:30).</p>
 *
 * <p>The timestamp is checked through BOTH read paths with full diagnostics in the
 * assertion message: the raw driver string (what is actually stored), the driver's
 * OffsetDateTime (zone-faithful instant), and the Hibernate entity round-trip (what the
 * application sees). The product row is deleted in a finally block so a failed assertion
 * can never leak a row into SeedStateTest's canonical count.</p>
 */
public class AuditTrailTest extends BaseApiTest {

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @Autowired
    private ProductRepository productRepository;

    @Test
    void adminWriteRecordsActorEmailAndUtcTimestamp() throws Exception {
        String email = newVerifiedUser();
        jdbcTemplate.update(
                "INSERT INTO user_roles (user_id, role_id) "
                        + "SELECT id, CAST('20000000-0000-0000-0000-000000000002' AS uuid) "
                        + "FROM users WHERE email = ?", email);
        String adminToken = loginAndGetAccessToken(email, "StrongPass123!");
        String sku = "SKU-AUDIT-" + System.nanoTime();

        MvcResult created = mockMvc.perform(post("/api/v1/admin/products")
                        .header("Authorization", "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"name":"Audit Probe","sku":"%s","categoryCode":"SPORTS",
                                 "category":"high","ageGroup":"adults","status":"DRAFT"}
                                """.formatted(sku)))
                .andExpect(status().isCreated())
                .andReturn();
        String productId = objectMapper.readTree(created.getResponse().getContentAsString())
                .path("id").asText();

        try {
            String createdBy = jdbcTemplate.queryForObject(
                    "SELECT created_by FROM products WHERE sku = ?", String.class, sku);
            assertEquals(email, createdBy, "created_by must carry the authenticated actor (D-49)");

            String updatedBy = jdbcTemplate.queryForObject(
                    "SELECT updated_by FROM products WHERE sku = ?", String.class, sku);
            assertEquals(email, updatedBy, "updated_by must carry the actor on insert (D-49)");

            // --- timestamp through every read path, with diagnostics -------------------
            String rawStored = jdbcTemplate.queryForObject(
                    "SELECT CAST(created_at AS VARCHAR) FROM products WHERE sku = ?",
                    String.class, sku);
            OffsetDateTime driverRead = jdbcTemplate.queryForObject(
                    "SELECT created_at FROM products WHERE sku = ?", OffsetDateTime.class, sku);
            Product reloaded = productRepository.findById(java.util.UUID.fromString(productId))
                    .orElseThrow();
            LocalDateTime entityRead = reloaded.getCreatedAt();
            LocalDateTime utcNow = LocalDateTime.now(ZoneOffset.UTC);
            Instant instantNow = Instant.now();

            assertNotNull(driverRead, "driver must read created_at");
            assertNotNull(entityRead, "Hibernate must read created_at");

            Duration driverSkew = Duration.between(driverRead.toInstant(), instantNow);
            Duration entitySkew = Duration.between(
                    entityRead.toInstant(ZoneOffset.UTC), instantNow);
            String diag = "stored=" + rawStored + " | driverInstant=" + driverRead
                    + " | entityUtc=" + entityRead + " | utcNow=" + utcNow
                    + " | instantNow=" + instantNow;

            assertTrue(Math.abs(driverSkew.toMinutes()) < 5,
                    "driver-read instant must be within 5 min of real time. skew="
                            + driverSkew + " | " + diag);
            assertTrue(Math.abs(entitySkew.toMinutes()) < 5,
                    "Hibernate-read timestamp must be within 5 min of real time. skew="
                            + entitySkew + " | " + diag);
        } finally {
            // cleanup so SeedStateTest's canonical product count of 10 still holds
            jdbcTemplate.update("DELETE FROM products WHERE sku = ?", sku);
        }
    }
}
