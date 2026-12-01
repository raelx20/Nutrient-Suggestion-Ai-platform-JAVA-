package com.vitaledge;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.vitaledge.domain.user.User;
import com.vitaledge.repository.UserRepository;
import com.vitaledge.security.UserPrincipal;
import java.util.stream.Collectors;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;

/**
 * D-35 regression: the seeded permission machinery is now live.
 *
 * <p>V2 seeds 7 permissions and 12 role-permission joins, but nothing ever read them -
 * authorization was role-name-only and the {@code Permission} entity was dead. The
 * principal now carries permission authorities (from the seeded mapping) and the admin
 * product endpoints enforce them with {@code @PreAuthorize}.</p>
 *
 * <p>The last test also carries the D-34 evidence: admin routes must answer 401 for
 * anonymous callers and 403 for consumers, and - because the route rule
 * ({@code hasRole("ADMIN")}) would otherwise mask the method-level check - it revokes
 * product.manage from the ADMIN role temporarily to prove the permission layer rejects
 * even a role-passing request.</p>
 */
class PermissionEnforcementTest extends BaseApiTest {

    private static final String ADMIN_ROLE_ID = "20000000-0000-0000-0000-000000000002";
    private static final String PRODUCT_MANAGE_ID = "10000000-0000-0000-0000-000000000002";

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @Autowired
    private UserRepository userRepository;

    @Test
    void adminPrincipalCarriesAllSevenSeededPermissionAuthorities() throws Exception {
        String email = newVerifiedUser();
        grantRole(email, ADMIN_ROLE_ID);

        UserPrincipal principal = principalFor(email);

        assertTrue(principal.hasRole("ADMIN"), "coarse role authority must remain");
        var authorities = principal.authorities().stream()
                .map(a -> a.getAuthority())
                .collect(Collectors.toSet());
        for (String expected : new String[] {
                "product.view", "product.manage", "assessment.view", "assessment.manage",
                "conversation.manage", "user.manage", "audit.view"}) {
            assertTrue(authorities.contains(expected),
                    "ADMIN must carry seeded permission '" + expected + "' (V2 role_permissions)");
        }
    }

    @Test
    void consumerPrincipalCarriesOnlyTheConsumerGrants() throws Exception {
        String email = newVerifiedUser();

        UserPrincipal principal = principalFor(email);

        var authorities = principal.authorities().stream()
                .map(a -> a.getAuthority())
                .collect(Collectors.toSet());
        assertTrue(authorities.contains("ROLE_CONSUMER"));
        assertTrue(authorities.contains("product.view"), "V2 grants CONSUMER product.view");
        assertTrue(authorities.contains("assessment.view"), "V2 grants CONSUMER assessment.view");
        assertFalse(authorities.contains("product.manage"),
                "CONSUMER must NOT carry product.manage");
    }

    /** D-34 evidence: the admin surface answers 401 anonymous / 403 for consumers. */
    @Test
    void adminRoutesRejectAnonymousAndConsumerCallers() throws Exception {
        String body = """
                {"name":"Rejected Probe","sku":"SKU-REJ-%s","categoryCode":"SPORTS",
                 "category":"high","ageGroup":"adults","status":"DRAFT"}
                """.formatted(System.nanoTime());

        mockMvc.perform(post("/api/v1/admin/products")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.type")
                        .value("https://api.vitaledge.local/probs/authentication_error"));

        String consumerToken = loginAndGetAccessToken(newVerifiedUser(), "StrongPass123!");
        mockMvc.perform(post("/api/v1/admin/products")
                        .header("Authorization", "Bearer " + consumerToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.type")
                        .value("https://api.vitaledge.local/probs/authorization_error"));
    }

    @Test
    void permissionLayerRejectsAdminRoleMissingThePermission() throws Exception {
        String email = newVerifiedUser();
        grantRole(email, ADMIN_ROLE_ID);

        // temporarily revoke product.manage from ADMIN (V2 rows restored in finally -
        // other tests and SeedState expectations depend on the seeded mapping)
        jdbcTemplate.update(
                "DELETE FROM role_permissions WHERE role_id = CAST(? AS uuid) "
                        + "AND permission_id = CAST(? AS uuid)",
                ADMIN_ROLE_ID, PRODUCT_MANAGE_ID);
        String sku = "SKU-PERMLEVEL-" + System.nanoTime();
        try {
            String adminToken = loginAndGetAccessToken(email, "StrongPass123!");

            // the coarse route rule still passes (ROLE_ADMIN) - only the D-35
            // @PreAuthorize("hasAuthority('product.manage')") layer can reject this
            mockMvc.perform(post("/api/v1/admin/products")
                            .header("Authorization", "Bearer " + adminToken)
                            .contentType(MediaType.APPLICATION_JSON)
                            .content("""
                                    {"name":"Perm Layer Probe","sku":"%s","categoryCode":"SPORTS",
                                     "category":"high","ageGroup":"adults","status":"DRAFT"}
                                    """.formatted(sku)))
                    .andExpect(status().isForbidden())
                    .andExpect(jsonPath("$.type")
                            .value("https://api.vitaledge.local/probs/authorization_error"));
        } finally {
            jdbcTemplate.update(
                    "INSERT INTO role_permissions (role_id, permission_id) "
                            + "VALUES (CAST(? AS uuid), CAST(? AS uuid))",
                    ADMIN_ROLE_ID, PRODUCT_MANAGE_ID);
            jdbcTemplate.update("DELETE FROM products WHERE sku = ?", sku);
        }
    }

    private void grantRole(String email, String roleId) {
        jdbcTemplate.update(
                "INSERT INTO user_roles (user_id, role_id) "
                        + "SELECT id, CAST(? AS uuid) FROM users WHERE email = ?",
                roleId, email);
    }

    private UserPrincipal principalFor(String email) {
        User user = userRepository.findByEmail(email).orElseThrow();
        User loaded = userRepository.findWithRolesAndPermissionsById(user.getId()).orElseThrow();
        return UserPrincipal.from(loaded);
    }
}
