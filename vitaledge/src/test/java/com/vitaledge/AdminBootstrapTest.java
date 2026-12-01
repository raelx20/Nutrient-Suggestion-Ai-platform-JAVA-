package com.vitaledge;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.vitaledge.common.util.EmailNormalizer;
import com.vitaledge.config.AdminBootstrap;
import com.vitaledge.config.TestRedisConfig;
import com.vitaledge.config.H2FlywayTestConfig;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

/**
 * D-04 regression: the config-driven ADMIN bootstrap.
 *
 * <p>Registration hardcodes CONSUMER and no code path grants ADMIN, so without the
 * startup runner every {@code /api/v1/admin/**} route is unreachable. With
 * {@code vitaledge.security.bootstrap-admin.*} set (env SEED_ADMIN_*), the runner must
 * create a verified ADMIN that can actually authenticate and use the admin surface.</p>
 *
 * <p>The properties are declared on this class only - every other test context boots the
 * same runner with empty defaults, so it stays a no-op for the rest of the suite.</p>
 */
@SpringBootTest(properties = {
        "vitaledge.security.bootstrap-admin.email=BootstrapAdmin@Example.TEST",
        "vitaledge.security.bootstrap-admin.password=BootstrapPass123!",
        "vitaledge.security.bootstrap-admin.full-name=Bootstrap Admin"
})
@AutoConfigureMockMvc
@ActiveProfiles("test")
@Import({TestRedisConfig.class, H2FlywayTestConfig.class})
class AdminBootstrapTest {

    /** Must match the email after EmailNormalizer (lowercases) - asserted below. */
    private static final String EMAIL = "bootstrapadmin@example.test";

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private ObjectMapper objectMapper;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @Autowired
    private AdminBootstrap adminBootstrap;

    @Autowired
    private com.vitaledge.config.ApplicationProperties properties;

    @Test
    void bootstrapCreatesVerifiedAdminThatReachesTheAdminSurface() throws Exception {
        String sku = "SKU-BOOTSTRAP-" + System.nanoTime();
        String productId = null;
        try {
            // diagnostic first: prove whether the @SpringBootTest properties actually
            // reached the bound ApplicationProperties (runner depends on them)
            assertEquals("BootstrapAdmin@Example.TEST",
                    properties.getSecurity().getBootstrapAdmin().getEmail(),
                    "bootstrap-admin.email must bind from @SpringBootTest properties (actual: '"
                            + properties.getSecurity().getBootstrapAdmin().getEmail() + "')");
            // the runner fired during context startup with the configured properties
            assertEquals(EMAIL, EmailNormalizer.normalize("BootstrapAdmin@Example.TEST"),
                    "test property must normalize to the asserted email");
            assertEquals(1, countUsers(), "bootstrap admin must exist exactly once");
            assertTrue(jdbcTemplate.queryForObject(
                            "SELECT is_verified FROM users WHERE email = ?", Boolean.class, EMAIL),
                    "bootstrap admin must be verified without any email round-trip");
            assertEquals(1, adminRoleCount(), "bootstrap admin must hold the seeded ADMIN role");

            // authenticate end-to-end (password from the property, BCrypt round-trip)
            MvcResult login = mockMvc.perform(post("/api/v1/auth/login")
                            .contentType(MediaType.APPLICATION_JSON)
                            .content("""
                                    {"email":"%s","password":"BootstrapPass123!"}
                                    """.formatted(EMAIL)))
                    .andExpect(status().isOk())
                    .andReturn();
            JsonNode loginJson = objectMapper.readTree(login.getResponse().getContentAsString());
            String accessToken = loginJson.path("accessToken").asText();

            // D-04 acceptance: the previously unreachable admin surface answers 201
            MvcResult created = mockMvc.perform(post("/api/v1/admin/products")
                            .header("Authorization", "Bearer " + accessToken)
                            .contentType(MediaType.APPLICATION_JSON)
                            .content("""
                                    {"name":"Bootstrap Probe","sku":"%s","categoryCode":"SPORTS",
                                     "category":"high","ageGroup":"adults","status":"DRAFT"}
                                    """.formatted(sku)))
                    .andExpect(status().isCreated())
                    .andReturn();
            productId = objectMapper.readTree(created.getResponse().getContentAsString())
                    .path("id").asText();

            // idempotence: a second run must not create duplicates or re-promote
            adminBootstrap.run(null);
            assertEquals(1, countUsers(), "re-running the runner must not duplicate the user");
            assertEquals(1, adminRoleCount(), "re-running the runner must not duplicate the role");
        } finally {
            // products are pinned by SeedStateTest/ProductCatalogTest (count must stay 10);
            // the user row is deliberately left behind - users are not pinned anywhere and
            // the runner is idempotent against it.
            if (productId != null) {
                jdbcTemplate.update("DELETE FROM products WHERE id = CAST(? AS uuid)", productId);
            }
            jdbcTemplate.update("DELETE FROM products WHERE sku = ?", sku);
        }
    }

    private int countUsers() {
        return jdbcTemplate.queryForObject("SELECT count(*) FROM users WHERE email = ?",
                Integer.class, EMAIL);
    }

    private int adminRoleCount() {
        return jdbcTemplate.queryForObject(
                "SELECT count(*) FROM user_roles ur "
                        + "JOIN users u ON u.id = ur.user_id "
                        + "JOIN roles r ON r.id = ur.role_id "
                        + "WHERE u.email = ? AND r.name = 'ADMIN'",
                Integer.class, EMAIL);
    }
}
