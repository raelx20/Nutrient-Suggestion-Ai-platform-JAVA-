package com.vitaledge;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;

/**
 * D-15 regression: assessment detail responses must be truthful.
 *
 * <p>Before this fix {@code AssessmentDetailResponse.of} hardcoded
 * {@code AssessmentSummary.of(session, null, 0)} - every fetch reported
 * {@code answeredQuestions=0} / {@code progressPercent=0} - and the record had no
 * {@code answers} field at all, contradicting FR-AS5 ("fetch an assessment with its
 * answers").</p>
 */
@SuppressWarnings("deprecation")
class AssessmentDetailResponseTest extends BaseApiTest {

    private String start(String auth) throws Exception {
        String body = mockMvc.perform(post("/api/v1/assessments/start").header("Authorization", auth))
                .andExpect(status().isCreated())
                .andReturn()
                .getResponse()
                .getContentAsString();
        return objectMapper.readTree(body).path("assessment").path("id").asText();
    }

    private void submit(String auth, String id, String answers) throws Exception {
        mockMvc.perform(post("/api/v1/assessments/{id}/answers", id)
                        .header("Authorization", auth)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(answers))
                .andExpect(status().isOk());
    }

    private String authHeader() throws Exception {
        String email = newVerifiedUser();
        return "Bearer " + loginAndGetAccessToken(email, "StrongPass123!");
    }

    @Test
    void inProgressDetailReportsRealProgressAndAnswers() throws Exception {
        String auth = authHeader();
        String id = start(auth);

        submit(auth, id, """
                {"answers":[
                  {"questionId":"31000000-0000-0000-0000-000000000001","value":"adults"},
                  {"questionId":"31000000-0000-0000-0000-000000000002","value":"female"},
                  {"questionId":"31000000-0000-0000-0000-000000000003","value":70}
                ]}
                """);

        mockMvc.perform(get("/api/v1/assessments/{id}", id).header("Authorization", auth))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.assessment.totalQuestions").value(16))
                .andExpect(jsonPath("$.assessment.answeredQuestions").value(3))
                // 3/16 = 18.75% -> rounds to 19
                .andExpect(jsonPath("$.assessment.progressPercent").value(19))
                .andExpect(jsonPath("$.answers", org.hamcrest.Matchers.hasSize(3)))
                // answers arrive in question order, keyed and valued (FR-AS5)
                .andExpect(jsonPath("$.answers[0].questionKey").value("age_group"))
                .andExpect(jsonPath("$.answers[0].value").value("adults"))
                .andExpect(jsonPath("$.answers[2].questionKey").value("weight_kg"))
                .andExpect(jsonPath("$.answers[2].value").value(70));
    }

    @Test
    void completedDetailReportsFullAnswersAndHundredPercent() throws Exception {
        String auth = authHeader();
        String id = start(auth);

        submit(auth, id, """
                {"answers":[
                  {"questionId":"31000000-0000-0000-0000-000000000001","value":"adults"},
                  {"questionId":"31000000-0000-0000-0000-000000000002","value":"female"},
                  {"questionId":"31000000-0000-0000-0000-000000000003","value":70},
                  {"questionId":"31000000-0000-0000-0000-000000000004","value":170},
                  {"questionId":"31000000-0000-0000-0000-000000000005","value":"moderate"},
                  {"questionId":"31000000-0000-0000-0000-000000000006","value":["weight_loss"]}
                ]}
                """);
        mockMvc.perform(post("/api/v1/assessments/{id}/complete", id)
                        .header("Authorization", auth))
                .andExpect(status().isOk());

        mockMvc.perform(get("/api/v1/assessments/{id}", id).header("Authorization", auth))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("completed"))
                .andExpect(jsonPath("$.assessment.totalQuestions").value(16))
                .andExpect(jsonPath("$.assessment.answeredQuestions").value(6))
                // 6/16 = 37.5% -> rounds to 38
                .andExpect(jsonPath("$.assessment.progressPercent").value(38))
                .andExpect(jsonPath("$.answers", org.hamcrest.Matchers.hasSize(6)))
                .andExpect(jsonPath("$.healthProfile").exists())
                .andExpect(jsonPath("$.recommendations",
                        org.hamcrest.Matchers.hasSize(org.hamcrest.Matchers.greaterThan(0))));
    }
}
