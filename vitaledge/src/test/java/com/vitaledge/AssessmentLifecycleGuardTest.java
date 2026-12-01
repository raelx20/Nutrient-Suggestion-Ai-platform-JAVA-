package com.vitaledge;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import tools.jackson.databind.JsonNode;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * D-13 regression: answers must be immutable once the assessment leaves
 * {@code in_progress}. Previously {@code requireActiveSession} checked ownership
 * only, so a completed (or abandoned) assessment could still be edited - stored
 * answers would silently diverge from the health profile and recommendations
 * computed at completion time.
 *
 * <p>Reads stay allowed on finished sessions (history view).</p>
 */
@SuppressWarnings("deprecation")
class AssessmentLifecycleGuardTest extends BaseApiTest {

    /** The six seeded {@code is_required} questions - enough to complete (D-05 onwards). */
    private static final String REQUIRED_ANSWERS = """
            {"answers":[
              {"questionId":"31000000-0000-0000-0000-000000000001","value":"adults"},
              {"questionId":"31000000-0000-0000-0000-000000000002","value":"female"},
              {"questionId":"31000000-0000-0000-0000-000000000003","value":70},
              {"questionId":"31000000-0000-0000-0000-000000000004","value":170},
              {"questionId":"31000000-0000-0000-0000-000000000005","value":"moderate"},
              {"questionId":"31000000-0000-0000-0000-000000000006","value":["weight_loss"]}
            ]}
            """;

    private String startAssessment(String auth) throws Exception {
        String body = mockMvc.perform(post("/api/v1/assessments/start").header("Authorization", auth))
                .andExpect(status().isCreated())
                .andReturn()
                .getResponse()
                .getContentAsString();
        return objectMapper.readTree(body).path("assessment").path("id").asText();
    }

    @Test
    void answersRejectedAfterCompletion() throws Exception {
        String email = newVerifiedUser();
        String auth = "Bearer " + loginAndGetAccessToken(email, "StrongPass123!");
        String id = startAssessment(auth);

        mockMvc.perform(post("/api/v1/assessments/{id}/answers", id)
                        .header("Authorization", auth)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(REQUIRED_ANSWERS))
                .andExpect(status().isOk());

        mockMvc.perform(post("/api/v1/assessments/{id}/complete", id)
                        .header("Authorization", auth))
                .andExpect(status().isOk());

        // Post-completion edit attempt must be a 409, not a silent overwrite.
        mockMvc.perform(post("/api/v1/assessments/{id}/answers", id)
                        .header("Authorization", auth)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"answers":[
                                  {"questionId":"31000000-0000-0000-0000-000000000003","value":120}
                                ]}
                                """))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.type")
                        .value("https://api.vitaledge.local/probs/ASSESSMENT_NOT_IN_PROGRESS"));

        // Reads remain allowed - the completed assessment is history, not gone.
        mockMvc.perform(get("/api/v1/assessments/{id}", id).header("Authorization", auth))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("completed"));
    }

    @Test
    void answersRejectedOnAbandonedSession() throws Exception {
        String email = newVerifiedUser();
        String auth = "Bearer " + loginAndGetAccessToken(email, "StrongPass123!");
        String firstId = startAssessment(auth);

        // Starting a second assessment abandons the first (start() mass-abandons).
        String secondId = startAssessment(auth);
        org.junit.jupiter.api.Assertions.assertNotEquals(firstId, secondId);

        mockMvc.perform(post("/api/v1/assessments/{id}/answers", firstId)
                        .header("Authorization", auth)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(REQUIRED_ANSWERS))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.type")
                        .value("https://api.vitaledge.local/probs/ASSESSMENT_NOT_IN_PROGRESS"));
    }

    @Test
    void completionRejectedOnAlreadyCompletedSession() throws Exception {
        String email = newVerifiedUser();
        String auth = "Bearer " + loginAndGetAccessToken(email, "StrongPass123!");
        String id = startAssessment(auth);

        mockMvc.perform(post("/api/v1/assessments/{id}/answers", id)
                        .header("Authorization", auth)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(REQUIRED_ANSWERS))
                .andExpect(status().isOk());
        mockMvc.perform(post("/api/v1/assessments/{id}/complete", id)
                        .header("Authorization", auth))
                .andExpect(status().isOk());

        // Double-complete stays a 409 (no duplicate health profile / recommendations).
        mockMvc.perform(post("/api/v1/assessments/{id}/complete", id)
                        .header("Authorization", auth))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.type")
                        .value("https://api.vitaledge.local/probs/ASSESSMENT_NOT_IN_PROGRESS"));
    }

    @Test
    void reCompleteDoesNotDestroyRecommendationHistory() throws Exception {
        // D-37 regression: generate() (the only path that deletes recommendations +
        // score history) runs inside complete(), which requires an in_progress
        // session. Re-completing must be a 409 and leave the history byte-identical.
        String email = newVerifiedUser();
        String auth = "Bearer " + loginAndGetAccessToken(email, "StrongPass123!");
        String id = startAssessment(auth);

        mockMvc.perform(post("/api/v1/assessments/{id}/answers", id)
                        .header("Authorization", auth)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(REQUIRED_ANSWERS))
                .andExpect(status().isOk());

        // First complete: capture recommendations + their score history.
        String firstBody = mockMvc.perform(post("/api/v1/assessments/{id}/complete", id)
                        .header("Authorization", auth))
                .andExpect(status().isOk())
                .andReturn()
                .getResponse()
                .getContentAsString();
        JsonNode firstRecos = objectMapper.readTree(firstBody).path("recommendations");
        assertTrue(firstRecos.isArray() && firstRecos.size() > 0,
                "obese/normal user must receive at least one recommendation");

        Map<String, JsonNode> firstById = scoreComponentsByReco(firstRecos);

        // Re-complete must be rejected - no regeneration, no deletion.
        mockMvc.perform(post("/api/v1/assessments/{id}/complete", id)
                        .header("Authorization", auth))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.type")
                        .value("https://api.vitaledge.local/probs/ASSESSMENT_NOT_IN_PROGRESS"));

        // History is byte-identical: same recommendations, same score components.
        String secondBody = mockMvc.perform(get("/api/v1/assessments/{id}", id)
                        .header("Authorization", auth))
                .andExpect(status().isOk())
                .andReturn()
                .getResponse()
                .getContentAsString();
        JsonNode secondRecos = objectMapper.readTree(secondBody).path("recommendations");
        assertEquals(firstById, scoreComponentsByReco(secondRecos),
                "re-complete must not regenerate or delete recommendations / score history");
    }

    private static Map<String, JsonNode> scoreComponentsByReco(JsonNode recommendations) {
        Map<String, JsonNode> map = new LinkedHashMap<>();
        for (JsonNode reco : recommendations) {
            map.put(reco.path("id").asText(), reco.path("scoreComponents"));
        }
        return map;
    }
}
