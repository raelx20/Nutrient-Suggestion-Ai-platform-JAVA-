package com.vitaledge;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.vitaledge.config.TestRedisConfig;
import com.vitaledge.domain.user.User;
import com.vitaledge.repository.UserRepository;
import java.time.Duration;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.junit.jupiter.SpringExtension;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

/**
 * Verifies the Flyway migrations (V1..V8) and the entity model against a real
 * PostgreSQL container - the same database major version the production stack runs.
 * Runs via failsafe ({@code mvn verify}); skipped automatically when the Docker
 * daemon is unavailable.
 *
 * <p>The {@code test} profile is shared with the H2 unit-test suite, so three
 * H2-specific settings must be reverted for genuine PostgreSQL parity: the H2
 * dialect, and the Flyway placeholders whose test values target H2's
 * auto-generated constraint names (V4 and V6). The placeholder values below are the
 * exact strings from {@code application.yml} (the production values).</p>
 */
@SuppressWarnings("resource")
@Tag("integration")
@Testcontainers(disabledWithoutDocker = true)
@ExtendWith(SpringExtension.class)
@SpringBootTest
@ActiveProfiles("test")
@Import(TestRedisConfig.class)
class PostgresRedisIntegrationTest {

    /** Mirrors spring.flyway.placeholders.unique_one_open_conversation in application.yml. */
    private static final String PG_UNIQUE_ONE_OPEN_CONVERSATION =
            "CREATE UNIQUE INDEX ux_conversations_one_open ON conversations (user_id) "
                    + "WHERE status IN ('active', 'awaiting_assessment');";

    /** Mirrors spring.flyway.placeholders.drop_assessment_questionnaire_fk in application.yml. */
    private static final String PG_DROP_ASSESSMENT_QUESTIONNAIRE_FK =
            "ALTER TABLE assessment_sessions DROP CONSTRAINT IF EXISTS "
                    + "assessment_sessions_questionnaire_id_fkey;";

    /** Mirrors spring.flyway.placeholders.drop_reco_product_fk in application.yml. */
    private static final String PG_DROP_RECO_PRODUCT_FK =
            "ALTER TABLE recommendations DROP CONSTRAINT IF EXISTS "
                    + "recommendations_product_id_fkey;";

    @Container
    static final PostgreSQLContainer<?> postgres = new PostgreSQLContainer<>("postgres:16-alpine")
            .withDatabaseName("vitaledge")
            .withUsername("vitaledge")
            .withPassword("vitaledge");

    @DynamicPropertySource
    static void configureDatasource(DynamicPropertyRegistry registry) {
        registry.add("spring.datasource.url", postgres::getJdbcUrl);
        registry.add("spring.datasource.username", postgres::getUsername);
        registry.add("spring.datasource.password", postgres::getPassword);
        registry.add("spring.datasource.driver-class-name", () -> "org.postgresql.Driver");
        registry.add("spring.flyway.enabled", () -> "true");
        // D-18: validate the entity model against the migrated PostgreSQL schema,
        // exactly like production (the test profile's "none" would prove nothing).
        registry.add("spring.jpa.hibernate.ddl-auto", () -> "validate");
        // The test profile pins the H2 dialect for the unit suite; the container
        // needs the real PostgreSQL one.
        registry.add("spring.jpa.database-platform", () -> "org.hibernate.dialect.PostgreSQLDialect");
        // The test profile carries H2 placeholder values for V4/V6; the container must
        // see the PostgreSQL values from application.yml (production parity). Any new
        // placeholder added to application-test.yml MUST get an override here too,
        // otherwise the H2 value leaks into the container run (this actually happened
        // with drop_reco_product_fk and left V1's CASCADE FK in place - caught by
        // v6RestrictsProductDeletionOnPostgres).
        registry.add("spring.flyway.placeholders.unique_one_open_conversation",
                () -> PG_UNIQUE_ONE_OPEN_CONVERSATION);
        registry.add("spring.flyway.placeholders.drop_assessment_questionnaire_fk",
                () -> PG_DROP_ASSESSMENT_QUESTIONNAIRE_FK);
        registry.add("spring.flyway.placeholders.drop_reco_product_fk",
                () -> PG_DROP_RECO_PRODUCT_FK);
        registry.add("spring.sql.init.mode", () -> "never");
    }

    @Autowired
    JdbcTemplate jdbcTemplate;

    @Autowired
    UserRepository userRepository;

    @Test
    void flywayAppliesMigrationsAndSeed() {
        List<String> migrations = jdbcTemplate.queryForList(
                "SELECT version FROM flyway_schema_history WHERE success = TRUE ORDER BY installed_rank",
                String.class);
        assertTrue(migrations.contains("1"), "V1 schema migration must apply");
        assertTrue(migrations.contains("2"), "V2 seed migration must apply");
        assertTrue(migrations.contains("3"), "V3 migration must apply");
        assertTrue(migrations.contains("4"), "V4 D-17 constraints must apply");
        assertTrue(migrations.contains("5"), "V5 optimistic lock columns must apply");
        assertTrue(migrations.contains("6"), "V6 product-deletion restriction must apply");
        assertTrue(migrations.contains("7"), "V7 audit columns must apply");
        assertTrue(migrations.contains("8"), "V8 email-verification tokens must apply");
        assertTrue(migrations.contains("9"), "V9 answer history + questionnaire version must apply");

        Integer products = jdbcTemplate.queryForObject("SELECT count(*) FROM products", Integer.class);
        assertEquals(10, products);

        Integer questions = jdbcTemplate.queryForObject("SELECT count(*) FROM questions", Integer.class);
        assertEquals(16, questions);

        Integer roles = jdbcTemplate.queryForObject("SELECT count(*) FROM roles", Integer.class);
        assertEquals(3, roles);
    }

    @Test
    void v4ConstraintsExistOnPostgres() {
        // unique indexes (D-17)
        for (String index : List.of("ux_products_sku", "ux_healthprofile_assessment",
                "ux_counsellor_user", "ux_reco_assessment_rank", "ux_conversations_one_open")) {
            Integer found = jdbcTemplate.queryForObject(
                    "SELECT count(*) FROM pg_indexes WHERE indexname = ?", Integer.class, index);
            assertEquals(1, found, "missing unique index: " + index);
        }

        // V1's implicit questionnaire FK is gone; the named one replaces it with SET NULL
        Integer oldFk = jdbcTemplate.queryForObject(
                "SELECT count(*) FROM pg_constraint WHERE conname = 'assessment_sessions_questionnaire_id_fkey'",
                Integer.class);
        assertEquals(0, oldFk, "V1's NO ACTION questionnaire FK must be dropped");
        String deleteRule = jdbcTemplate.queryForObject(
                "SELECT rc.delete_rule FROM pg_constraint c "
                        + "JOIN information_schema.referential_constraints rc ON rc.constraint_name = c.conname "
                        + "WHERE c.conname = 'fk_assessment_questionnaire'", String.class);
        assertEquals("SET NULL", deleteRule);

        // self-FK on the refresh-token rotation chain (D-17)
        Integer replacedByFk = jdbcTemplate.queryForObject(
                "SELECT count(*) FROM pg_constraint WHERE conname = 'fk_refresh_replaced_by'",
                Integer.class);
        assertEquals(1, replacedByFk);

        // CHECK constraints (D-17)
        for (String check : List.of("ck_assessment_status", "ck_conversation_status",
                "ck_reco_confidence", "ck_reco_confidence_upper")) {
            Integer found = jdbcTemplate.queryForObject(
                    "SELECT count(*) FROM pg_constraint WHERE conname = ?", Integer.class, check);
            assertEquals(1, found, "missing CHECK constraint: " + check);
        }
    }

    @Test
    void v4EnforcesOneOpenConversationPerUser() {
        String userId = UUID.randomUUID().toString();
        insertUser(userId);
        insertConversation(userId, "active");
        // a second OPEN conversation for the same user must be rejected by the
        // partial unique index (the invariant ChatService relies on)
        assertThrows(DataIntegrityViolationException.class, () -> {
            insertConversation(userId, "awaiting_assessment");
            // if the insert unexpectedly succeeded, force the failure surface
            throw new IllegalStateException("second open conversation was accepted");
        }, "one-open-conversation-per-user must be enforced by the database");

        // a completed conversation after the active one is fine
        insertConversation(userId, "completed");
        Integer open = jdbcTemplate.queryForObject(
                "SELECT count(*) FROM conversations WHERE user_id = CAST(? AS uuid) "
                        + "AND status IN ('active', 'awaiting_assessment')", Integer.class, userId);
        assertEquals(1, open);
    }

    @Test
    void v4QuestionnaireDeleteSetsSessionNull() {
        String userId = UUID.randomUUID().toString();
        String questionnaireId = UUID.randomUUID().toString();
        String sessionId = UUID.randomUUID().toString();
        insertUser(userId);
        jdbcTemplate.update("INSERT INTO questionnaires (id, code, title, created_at, updated_at) "
                        + "VALUES (CAST(? AS uuid), ?, 'Probe', now(), now())",
                questionnaireId, "probe_" + questionnaireId.substring(0, 8));
        jdbcTemplate.update("INSERT INTO assessment_sessions "
                        + "(id, user_id, questionnaire_id, status, started_at, created_at, updated_at) "
                        + "VALUES (CAST(? AS uuid), CAST(? AS uuid), CAST(? AS uuid), 'in_progress', now(), now(), now())",
                sessionId, userId, questionnaireId);

        jdbcTemplate.update("DELETE FROM questionnaires WHERE id = CAST(? AS uuid)", questionnaireId);

        Boolean nulled = jdbcTemplate.queryForObject(
                "SELECT questionnaire_id IS NULL FROM assessment_sessions WHERE id = CAST(? AS uuid)",
                Boolean.class, sessionId);
        assertTrue(Boolean.TRUE.equals(nulled),
                "deleting a questionnaire must SET NULL on referencing sessions (D-17)");
    }

    @Test
    void v4CheckConstraintRejectsUnknownStatus() {
        String userId = UUID.randomUUID().toString();
        insertUser(userId);
        assertThrows(DataIntegrityViolationException.class, () -> jdbcTemplate.update(
                "INSERT INTO conversations (id, user_id, status, session_type, started_at, created_at, updated_at) "
                        + "VALUES (CAST(? AS uuid), CAST(? AS uuid), 'bogus_status', 'welcome', now(), now(), now())",
                UUID.randomUUID().toString(), userId),
                "ck_conversation_status must reject values outside the enum");
    }

    private void insertUser(String userId) {
        jdbcTemplate.update(
                "INSERT INTO users (id, email, password_hash, created_at, updated_at) "
                        + "VALUES (CAST(? AS uuid), ?, 'x', now(), now())",
                userId, "it_" + userId + "@example.test");
    }

    private void insertConversation(String userId, String status) {
        jdbcTemplate.update(
                "INSERT INTO conversations (id, user_id, status, session_type, started_at, created_at, updated_at) "
                        + "VALUES (CAST(? AS uuid), CAST(? AS uuid), ?, 'welcome', now(), now(), now())",
                UUID.randomUUID().toString(), userId, status);
    }

    @Test
    void v6RestrictsProductDeletionOnPostgres() {
        // V1's CASCADE FK must be gone (if the V6 placeholder mis-expanded this stays)
        Integer oldFk = jdbcTemplate.queryForObject(
                "SELECT count(*) FROM pg_constraint WHERE conname = 'recommendations_product_id_fkey'",
                Integer.class);
        assertEquals(0, oldFk, "V1's CASCADE product FK must be dropped");

        Integer newFk = jdbcTemplate.queryForObject(
                "SELECT count(*) FROM pg_constraint WHERE conname = 'fk_reco_product'",
                Integer.class);
        assertEquals(1, newFk, "V6 must add fk_reco_product");

        String deleteRule = jdbcTemplate.queryForObject(
                "SELECT rc.delete_rule FROM pg_constraint c "
                        + "JOIN information_schema.referential_constraints rc ON rc.constraint_name = c.conname "
                        + "WHERE c.conname = 'fk_reco_product'", String.class);
        assertEquals("RESTRICT", deleteRule,
                "recommendations.product_id must be ON DELETE RESTRICT (D-37)");
    }

    @Test
    void v7AuditColumnsPopulateOnPostgres() {
        // V7 columns must exist and Hibernate + Spring Data auditing must populate them
        // through the real write path (no authenticated principal in this test thread
        // -> the auditor is the literal "system").
        User user = new User("v7-audit-" + UUID.randomUUID() + "@example.test", "x", "V7 Audit");
        userRepository.save(user);

        String createdBy = jdbcTemplate.queryForObject(
                "SELECT created_by FROM users WHERE id = CAST(? AS uuid)", String.class,
                user.getId().toString());
        assertEquals("system", createdBy,
                "created_by must be populated by Spring Data auditing on PostgreSQL (D-49)");

        OffsetDateTime createdAt = jdbcTemplate.queryForObject(
                "SELECT created_at FROM users WHERE id = CAST(? AS uuid)",
                OffsetDateTime.class, user.getId().toString());
        Duration skew = Duration.between(createdAt.toInstant(), Instant.now());
        assertTrue(Math.abs(skew.toMinutes()) < 5,
                "created_at must be within 5 min of real time on PostgreSQL, skew=" + skew);

        jdbcTemplate.update("DELETE FROM users WHERE id = CAST(? AS uuid)",
                user.getId().toString());
    }

    @Test
    void v8VerificationTokenColumnsExistOnPostgres() {
        // D-21: V8 adds the persisted single-use token columns + lookup index.
        List<String> cols = jdbcTemplate.queryForList(
                "SELECT column_name FROM information_schema.columns "
                        + "WHERE table_name = 'users' AND column_name IN "
                        + "('verification_token_hash', 'verification_token_expires_at')",
                String.class);
        assertEquals(2, cols.size(),
                "users must carry both V8 verification-token columns, found: " + cols);

        Integer idx = jdbcTemplate.queryForObject(
                "SELECT count(*) FROM pg_indexes WHERE indexname = 'ux_users_verification_token_hash'",
                Integer.class);
        assertEquals(1, idx, "V8 must add the token-hash unique index");

        // NULL hashes (verified users) must not collide - the unique index allows it.
        String a = UUID.randomUUID().toString();
        String b = UUID.randomUUID().toString();
        insertUser(a);
        insertUser(b);
        // both rows keep verification_token_hash NULL -> insert succeeds
        Integer hashed = jdbcTemplate.queryForObject(
                "SELECT count(*) FROM users WHERE email IN (?, ?)", Integer.class,
                "it_" + a + "@example.test", "it_" + b + "@example.test");
        assertEquals(2, hashed);
    }

    @Test
    void v9AnswerHistoryAndQuestionnaireVersionOnPostgres() {
        // D-14: V9 adds the session's questionnaire_version snapshot and the
        // superseded-answer archive table with its lookup index.
        List<String> cols = jdbcTemplate.queryForList(
                "SELECT column_name FROM information_schema.columns "
                        + "WHERE table_name = 'assessment_sessions' AND column_name = 'questionnaire_version'",
                String.class);
        assertEquals(1, cols.size(), "assessment_sessions.questionnaire_version must exist");

        Integer historyTable = jdbcTemplate.queryForObject(
                "SELECT count(*) FROM information_schema.tables WHERE table_name = 'assessment_answer_history'",
                Integer.class);
        assertEquals(1, historyTable, "assessment_answer_history table must exist");

        List<String> historyCols = jdbcTemplate.queryForList(
                "SELECT column_name FROM information_schema.columns "
                        + "WHERE table_name = 'assessment_answer_history' ORDER BY column_name",
                String.class);
        assertTrue(historyCols.containsAll(List.of("answer_value", "questionnaire_version",
                "superseded_at", "answer_source")), "history table columns incomplete: " + historyCols);

        Integer idx = jdbcTemplate.queryForObject(
                "SELECT count(*) FROM pg_indexes WHERE indexname = 'idx_answer_history_assessment'",
                Integer.class);
        assertEquals(1, idx, "V9 must add the history lookup index");
    }

    @Test
    void seedStateIsExactlyV2V3() {
        // D-36: the seed comes from the migrations alone - no test-only data files.
        Integer activeRules = jdbcTemplate.queryForObject(
                "SELECT count(*) FROM product_rules WHERE is_active = TRUE", Integer.class);
        assertEquals(4, activeRules, "V2 seeds exactly 4 active product rules");

        Integer medicalOptions = jdbcTemplate.queryForObject(
                "SELECT jsonb_array_length(options) FROM questions WHERE question_key = 'medical_conditions'",
                Integer.class);
        assertEquals(10, medicalOptions, "V3 expands medical_conditions to 10 options");

        // The questionnaire's stored question_ids list matches the 16 seeded questions
        // (single source of truth: V2 - no test-only seed files exist since D-36).
        Integer listedIds = jdbcTemplate.queryForObject(
                "SELECT jsonb_array_length(question_ids) FROM questionnaires WHERE code = 'q_health_baseline'",
                Integer.class);
        assertEquals(16, listedIds, "questionnaire must reference exactly the 16 seeded questions");
    }
}
