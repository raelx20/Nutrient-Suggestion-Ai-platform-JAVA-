package com.vitaledge;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.vitaledge.domain.survey.Survey;
import com.vitaledge.domain.survey.SurveyQuestion;
import com.vitaledge.domain.survey.SurveyResponse;
import com.vitaledge.domain.user.User;
import com.vitaledge.repository.AssessmentSessionRepository;
import com.vitaledge.repository.SurveyQuestionRepository;
import com.vitaledge.repository.SurveyResponseRepository;
import com.vitaledge.repository.SurveyRepository;
import com.vitaledge.repository.UserRepository;
import com.vitaledge.service.EmailSender;
import com.vitaledge.service.SurveyService;
import java.lang.reflect.Proxy;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;

/**
 * D-12 API test: follow-up survey endpoints.
 *
 * <p>Covers:</p>
 * <ul>
 *   <li>Listing available surveys</li>
 *   <li>Getting a survey with questions</li>
 *   <li>Submitting a response (one per user per survey)</li>
 * </ul>
 */
class SurveyControllerApiTest extends BaseApiTest {

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @Autowired
    private SurveyRepository surveyRepository;

    @Autowired
    private SurveyQuestionRepository surveyQuestionRepository;

    @Autowired
    private SurveyResponseRepository surveyResponseRepository;

    @Autowired
    private AssessmentSessionRepository assessmentSessionRepository;

    @Autowired
    private UserRepository userRepository;

    @Autowired
    private EmailSender emailSender;

    private UUID insertUser(String email, String fullName) {
        UUID id = UUID.randomUUID();
        jdbcTemplate.update(
                "INSERT INTO users (id, email, password_hash, full_name, status, is_verified, "
                        + "is_active, is_locked, created_at, updated_at) "
                        + "VALUES (CAST(? AS uuid), ?, 'x', ?, 'verified', TRUE, TRUE, FALSE, now(), now())",
                id, email, fullName);
        return id;
    }

    private UUID insertCompletedAssessment(UUID userId) {
        UUID id = UUID.randomUUID();
        jdbcTemplate.update(
                "INSERT INTO assessment_sessions (id, user_id, status, started_at, completed_at, "
                        + "created_at, updated_at) "
                        + "VALUES (CAST(? AS uuid), CAST(? AS uuid), 'completed', now(), now(), now(), now())",
                id, userId);
        return id;
    }

    @Test
    void listAvailableSurveysReturnsSeededSurvey() throws Exception {
        String email = newVerifiedUser();
        String token = loginAndGetAccessToken(email, "StrongPass123!");

        mockMvc.perform(get("/api/v1/surveys/available")
                        .header("Authorization", "Bearer " + token))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content", org.hamcrest.Matchers.hasSize(org.hamcrest.Matchers.greaterThanOrEqualTo(1))))
                .andExpect(jsonPath("$.content[0].title").value("Follow-up Survey"));
    }

    @Test
    void getSurveyReturnsQuestions() throws Exception {
        String email = newVerifiedUser();
        String token = loginAndGetAccessToken(email, "StrongPass123!");

        mockMvc.perform(get("/api/v1/surveys/" + UUID.fromString("60000000-0000-0000-0000-000000000001"))
                        .header("Authorization", "Bearer " + token))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.id").value("60000000-0000-0000-0000-000000000001"))
                .andExpect(jsonPath("$.title").value("Follow-up Survey"))
                .andExpect(jsonPath("$.questions", org.hamcrest.Matchers.hasSize(3)))
                .andExpect(jsonPath("$.questions[0].questionText")
                        .value("How helpful were the product recommendations?"));
    }

    @Test
    void submitResponseRecordsAndRejectsDuplicate() throws Exception {
        String email = newVerifiedUser();
        String token = loginAndGetAccessToken(email, "StrongPass123!");
        UUID userId = jdbcTemplate.queryForObject("SELECT id FROM users WHERE email = ?",
                UUID.class, email);

        // Submit first response.
        mockMvc.perform(post("/api/v1/surveys/60000000-0000-0000-0000-000000000001/respond")
                        .header("Authorization", "Bearer " + token)
                        .contentType("application/json")
                        .content("""
                                {"answers":[
                                  {"questionId":"70000000-0000-0000-0000-000000000001","value":"Very helpful"},
                                  {"questionId":"70000000-0000-0000-0000-000000000002","value":true}
                                ]}
                                """))
                .andExpect(status().isOk());

        // Duplicate response should be rejected with 409.
        mockMvc.perform(post("/api/v1/surveys/60000000-0000-0000-0000-000000000001/respond")
                        .header("Authorization", "Bearer " + token)
                        .contentType("application/json")
                        .content("""
                                {"answers":[
                                  {"questionId":"70000000-0000-0000-0000-000000000001","value":"Not helpful"}
                                ]}
                                """))
                .andExpect(status().isConflict());

        // Verify response was stored.
        assertTrue(surveyResponseRepository.findByUserIdAndSurveyId(userId,
                UUID.fromString("60000000-0000-0000-0000-000000000001")).isPresent());
    }

    @Test
    void getSurveyNotFoundReturns404() throws Exception {
        String email = newVerifiedUser();
        String token = loginAndGetAccessToken(email, "StrongPass123!");

        mockMvc.perform(get("/api/v1/surveys/" + UUID.randomUUID())
                        .header("Authorization", "Bearer " + token))
                .andExpect(status().isNotFound());
    }
}
