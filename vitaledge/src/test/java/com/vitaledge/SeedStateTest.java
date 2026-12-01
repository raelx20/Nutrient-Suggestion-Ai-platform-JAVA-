package com.vitaledge;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;
import tools.jackson.databind.JsonNode;

/**
 * D-36 regression: V2/V3 are the single canonical seed for tests AND production.
 *
 * <p>The divergent {@code src/test/resources/test-data.sql} was deleted during M3; these
 * assertions pin the exact seed state the migrations must produce, so a future migration
 * that drifts from the canonical seed (or a resurrected test-only seed file that shadows
 * it) fails this test. Only tables that no test mutates are counted. Runs in the plain
 * {@code mvn test} suite on H2 - no Docker required - so CI without a daemon still
 * enforces the contract ({@code PostgresRedisIntegrationTest.seedStateIsExactlyV2V3}
 * does the same on real PostgreSQL when Docker is available).</p>
 */
public class SeedStateTest extends BaseApiTest {

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @Test
    void v2SeedRowCountsAreCanonical() {
        assertEquals(10, count("products"), "V2 seeds exactly 10 products");
        assertEquals(0, count("products WHERE nutritional_info IS NULL"),
                "every product must carry nutritional_info (the deleted test seed left it NULL)");
        assertEquals(3, count("roles"), "V2 seeds 3 roles");
        assertEquals(9, count("permissions"),
                "V2 seeds 7 permissions; V11 (M9) adds counsellor.manage, V14 (M11) adds survey.manage -> 9 total");
        assertEquals(4, count("product_rules WHERE is_active = TRUE"),
                "V2 seeds exactly 4 active product rules (test seed had 3)");
        assertEquals(16, count("questions"), "V2 seeds exactly 16 questions");
        assertEquals(1, count("questionnaires"), "V2 seeds exactly 1 questionnaire");
        assertEquals(1, count("ai_configurations"), "V2 seeds exactly 1 AI configuration");
        // NOTE: conversations / health_profiles / recommendations are deliberately NOT
        // counted - ChatFlowTest and AssessmentFlowTest create rows in the shared
        // in-memory database, so their totals are order-dependent, not seed state.
    }

    @Test
    void v3ExpandedConditionOptionsArePresent() throws Exception {
        String options = jdbcTemplate.queryForObject(
                "SELECT options FROM questions WHERE question_key = 'medical_conditions'",
                String.class);
        JsonNode parsed = parseJson(options);
        assertEquals(10, parsed.size(), "V3 expands medical_conditions to exactly 10 options");
        assertTrue(parsed.toString().contains("high_cholesterol"),
                "V3 marker option high_cholesterol must be present");

        String chronic = jdbcTemplate.queryForObject(
                "SELECT options FROM questions WHERE question_key = 'chronic_diseases'",
                String.class);
        assertEquals(10, parseJson(chronic).size(),
                "V3 expands chronic_diseases to exactly 10 options");
    }

    @Test
    void questionnaireReferencesExactlyTheSeededQuestions() throws Exception {
        String questionIds = jdbcTemplate.queryForObject(
                "SELECT question_ids FROM questionnaires WHERE code = 'q_health_baseline'",
                String.class);
        JsonNode parsed = parseJson(questionIds);
        assertEquals(16, parsed.size(),
                "questionnaire must reference exactly the 16 seeded questions");
    }

    /**
     * Raw JDBC reads bypass Hibernate's JSON FormatMapper, and H2's jsonb returns a
     * JSON <em>string</em> wrapping the document through {@code getString} (the same
     * double-encoding D-18 repairs on the Hibernate read path). Unwrap once here so the
     * same assertions hold on H2 (tests) and PostgreSQL (integration test).
     */
    private JsonNode parseJson(String raw) throws Exception {
        JsonNode parsed = objectMapper.readTree(raw);
        return parsed.isTextual() ? objectMapper.readTree(parsed.textValue()) : parsed;
    }

    private int count(String from) {
        Integer n = jdbcTemplate.queryForObject("SELECT count(*) FROM " + from, Integer.class);
        return n == null ? 0 : n;
    }
}
