package com.vitaledge;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.vitaledge.domain.conversation.Counsellor;
import com.vitaledge.domain.conversation.UserCounsellorAssignment;
import com.vitaledge.domain.user.User;
import com.vitaledge.repository.CounsellorRepository;
import com.vitaledge.repository.UserCounsellorAssignmentRepository;
import com.vitaledge.repository.UserRepository;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.http.MediaType;

/**
 * D-23/D-50: counsellor escalation workflow.
 *
 * <p>Covers:</p>
 * <ul>
 *   <li>Admin counsellor CRUD: create, get, update, deactivate ({@code counsellor.manage}).</li>
 *   <li>Consumer-facing listing and {@code /assigned} (wires {@code counsellorRecommended}).</li>
 *   <li>403 for non-admin on admin endpoints.</li>
 *   <li>D-50 regression: {@code UserCounsellorAssignmentRepository#findCounsellorByUserIdAndActiveTrue}
 *       returns {@code Optional<UserCounsellorAssignment>}, not {@code Optional<Counsellor>} —
 *       invoking it no longer maps assignment rows onto a mismatched entity.</li>
 * </ul>
 */
class CounsellorControllerApiTest extends BaseApiTest {

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @Autowired
    private UserCounsellorAssignmentRepository assignmentRepository;

    @Autowired
    private CounsellorRepository counsellorRepository;

    @Autowired
    private UserRepository userRepository;

    private static final UUID COUNSELLOR_ROLE_ID =
            UUID.fromString("20000000-0000-0000-0000-000000000003");
    private static final UUID ADMIN_ROLE_ID =
            UUID.fromString("20000000-0000-0000-0000-000000000002");

    private String[] newAdmin() throws Exception {
        String email = newVerifiedUser();
        // Grant ADMIN role (carries the V11-seeded counsellor.manage permission).
        jdbcTemplate.update(
                "INSERT INTO user_roles (user_id, role_id) "
                        + "SELECT id, CAST(? AS uuid) FROM users WHERE email = ?",
                ADMIN_ROLE_ID, email);
        String token = loginAndGetAccessToken(email, "StrongPass123!");
        return new String[]{email, "Bearer " + token};
    }

    /** Inserts a plain consumer user (verified, active) and returns its id + email. */
    private String[] newConsumer() throws Exception {
        String email = newVerifiedUser();
        UUID id = jdbcTemplate.queryForObject("SELECT id FROM users WHERE email = ?",
                UUID.class, email);
        return new String[]{email, id.toString()};
    }

    /** Inserts a counsellor user row (COUNSELLOR role) and returns its id. */
    private UUID insertCounsellorUser(String email, String fullName) {
        UUID id = UUID.randomUUID();
        jdbcTemplate.update(
                "INSERT INTO users (id, email, password_hash, full_name, status, is_verified, "
                        + "is_active, is_locked, created_at, updated_at) "
                        + "VALUES (CAST(? AS uuid), ?, 'x', ?, 'verified', TRUE, TRUE, FALSE, now(), now())",
                id, email, fullName);
        jdbcTemplate.update(
                "INSERT INTO user_roles (user_id, role_id) VALUES (CAST(? AS uuid), CAST(? AS uuid))",
                id, COUNSELLOR_ROLE_ID);
        return id;
    }

    /** Inserts a counsellor row linked to a user and returns its id. */
    private UUID insertCounsellorRow(UUID userId, String specialty, String qualification,
                                     boolean active) {
        UUID id = UUID.randomUUID();
        jdbcTemplate.update(
                "INSERT INTO counsellors (id, user_id, specialty, qualification, is_active, "
                        + "created_at, updated_at) "
                        + "VALUES (CAST(? AS uuid), CAST(? AS uuid), ?, ?, ?, now(), now())",
                id, userId, specialty, qualification, active);
        return id;
    }

    /** Inserts an assignment linking consumer → counsellor and returns its id. */
    private UUID insertAssignment(UUID consumerId, UUID counsellorId) {
        UUID id = UUID.randomUUID();
        jdbcTemplate.update(
                "INSERT INTO user_counsellor_assignments (id, user_id, counsellor_id, "
                        + "assigned_at, is_active, created_at, updated_at) "
                        + "VALUES (CAST(? AS uuid), CAST(? AS uuid), CAST(? AS uuid), now(), TRUE, now(), now())",
                id, consumerId, counsellorId);
        return id;
    }

    @Test
    void d50FindCounsellorByUserIdAndActiveTrueReturnsAssignmentNotCounsellor() throws Exception {
        String[] consumer = newConsumer();
        UUID consumerId = UUID.fromString(consumer[1]);
        UUID counsellorUserId = insertCounsellorUser("counsellor-1@example.com", "Counsellor One");
        UUID counsellorId = insertCounsellorRow(counsellorUserId, "Diabetes", "RD, CDN", true);
        insertAssignment(consumerId, counsellorId);

        // Pre-M9 this method returned Optional<Counsellor> and mapped assignment rows onto
        // a Counsellor entity → runtime mapping failure. Post-fix it returns the assignment.
        UserCounsellorAssignment assignment = assignmentRepository
                .findCounsellorByUserIdAndActiveTrue(consumerId)
                .orElseThrow(() -> new AssertionError("expected an active assignment"));
        assertEquals(consumerId, assignment.getUser().getId());
        assertEquals(counsellorId, assignment.getCounsellor().getId());
        assertTrue(assignment.isActive());
    }

    @Test
    void adminCounsellorCrud() throws Exception {
        String[] admin = newAdmin();
        String auth = admin[1];

        // Isolate this test from counsellor rows other test methods inserted (shared H2).
        jdbcTemplate.execute("UPDATE counsellors SET is_active = FALSE");
        jdbcTemplate.execute("DELETE FROM user_counsellor_assignments");

        // Empty list initially.
        mockMvc.perform(get("/api/v1/counsellors").header("Authorization", auth))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content", org.hamcrest.Matchers.hasSize(0)));

        // Create: needs an existing user to link the counsellor to.
        UUID counsellorUserId = insertCounsellorUser("counsellor-2@example.com", "Counsellor Two");
        String createBody = """
                {"userId":"%s","specialty":"Diabetes","qualification":"RD, CDN","phone":"+1-555-0100","active":true}
                """.formatted(counsellorUserId);
        String created = mockMvc.perform(post("/api/v1/admin/counsellors")
                        .header("Authorization", auth)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(createBody))
                .andExpect(status().isCreated())
                .andReturn()
                .getResponse()
                .getContentAsString();
        String counsellorId = objectMapper.readTree(created).path("id").asText();

        // Get detail.
        mockMvc.perform(get("/api/v1/counsellors/" + counsellorId).header("Authorization", auth))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.name").value("Counsellor Two"))
                .andExpect(jsonPath("$.email").value("counsellor-2@example.com"))
                .andExpect(jsonPath("$.specialty").value("Diabetes"))
                .andExpect(jsonPath("$.phone").value("+1-555-0100"))
                .andExpect(jsonPath("$.active").value(true));

        // List now contains the counsellor.
        mockMvc.perform(get("/api/v1/counsellors").header("Authorization", auth))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content", org.hamcrest.Matchers.hasSize(1)));

        // Update specialty + deactivate.
        mockMvc.perform(put("/api/v1/admin/counsellors/" + counsellorId)
                        .header("Authorization", auth)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"userId":"%s","specialty":"Heart Health","qualification":"RD","phone":"+1-555-0101","active":true}
                                """.formatted(counsellorUserId)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.specialty").value("Heart Health"));

        mockMvc.perform(delete("/api/v1/admin/counsellors/" + counsellorId)
                        .header("Authorization", auth))
                .andExpect(status().isNoContent());

        // Deactivated counsellor is not returned by get (active filter) nor list.
        mockMvc.perform(get("/api/v1/counsellors/" + counsellorId).header("Authorization", auth))
                .andExpect(status().isNotFound());
        mockMvc.perform(get("/api/v1/counsellors").header("Authorization", auth))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content", org.hamcrest.Matchers.hasSize(0)));
    }

    @Test
    void consumerGetsAssignedCounsellor() throws Exception {
        String[] admin = newAdmin();
        String adminAuth = admin[1];

        String[] consumer = newConsumer();
        String consumerToken = loginAndGetAccessToken(consumer[0], "StrongPass123!");
        String consumerAuth = "Bearer " + consumerToken;
        UUID consumerId = UUID.fromString(consumer[1]);

        // No assignment yet → 404.
        mockMvc.perform(get("/api/v1/counsellors/assigned").header("Authorization", consumerAuth))
                .andExpect(status().isNotFound());

        // Admin creates a counsellor and assigns it to the consumer.
        UUID counsellorUserId = insertCounsellorUser("counsellor-3@example.com", "Counsellor Three");
        UUID counsellorId = insertCounsellorRow(counsellorUserId, "Renal", "RD, CSR", true);
        insertAssignment(consumerId, counsellorId);

        mockMvc.perform(get("/api/v1/counsellors/assigned").header("Authorization", consumerAuth))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.name").value("Counsellor Three"))
                .andExpect(jsonPath("$.email").value("counsellor-3@example.com"))
                .andExpect(jsonPath("$.specialty").value("Renal"))
                .andExpect(jsonPath("$.active").value(true));
    }

    @Test
    void nonAdminCannotManageCounsellors() throws Exception {
        String[] consumer = newConsumer();
        String consumerToken = loginAndGetAccessToken(consumer[0], "StrongPass123!");
        String consumerAuth = "Bearer " + consumerToken;

        UUID counsellorUserId = insertCounsellorUser("counsellor-4@example.com", "Counsellor Four");

        mockMvc.perform(post("/api/v1/admin/counsellors")
                        .header("Authorization", consumerAuth)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"userId":"%s","specialty":"X","qualification":"Y"}
                                """.formatted(counsellorUserId)))
                .andExpect(status().isForbidden());
        mockMvc.perform(delete("/api/v1/admin/counsellors/" + UUID.randomUUID())
                        .header("Authorization", consumerAuth))
                .andExpect(status().isForbidden());
    }
}
