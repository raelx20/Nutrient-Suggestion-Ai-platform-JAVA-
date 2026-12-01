package com.vitaledge;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.test.context.TestPropertySource;

/**
 * D-42 regression: the assessment answers endpoint charges one rate-limit slot PER
 * ANSWER, not per HTTP call. Previously a single batch call cost exactly 1 slot no
 * matter its size, so a client could submit hundreds of answers per hour simply by
 * batching them.
 *
 * <p>This class runs its own cached Spring context with
 * {@code assessment-answer-per-hour=2}; its {@link com.vitaledge.infra.InMemoryRedisClient}
 * is fresh per context, so the windows start empty.</p>
 */
@SuppressWarnings("deprecation")
@TestPropertySource(properties = "vitaledge.rate-limit.assessment-answer-per-hour=2")
class AnswerRateLimitApiTest extends BaseApiTest {

    private String authHeader() throws Exception {
        String email = newVerifiedUser();
        return "Bearer " + loginAndGetAccessToken(email, "StrongPass123!");
    }

    private String start(String auth) throws Exception {
        String body = mockMvc.perform(post("/api/v1/assessments/start").header("Authorization", auth))
                .andExpect(status().isCreated())
                .andReturn()
                .getResponse()
                .getContentAsString();
        return objectMapper.readTree(body).path("assessment").path("id").asText();
    }

    @Test
    void batchOfTwoExactlyExhaustsTheLimit() throws Exception {
        String auth = authHeader();
        String id = start(auth);

        // batch of 2 answers = 2 slots -> exactly the limit -> allowed
        mockMvc.perform(post("/api/v1/assessments/{id}/answers", id)
                        .header("Authorization", auth)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"answers":[
                                  {"questionId":"31000000-0000-0000-0000-000000000001","value":"adults"},
                                  {"questionId":"31000000-0000-0000-0000-000000000002","value":"female"}
                                ]}
                                """))
                .andExpect(status().isOk());

        // the next single answer exceeds the window -> 429 (was silently allowed before D-42)
        mockMvc.perform(post("/api/v1/assessments/{id}/answers", id)
                        .header("Authorization", auth)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"answers":[{"questionId":"31000000-0000-0000-0000-000000000005","value":"moderate"}]}
                                """))
                .andExpect(status().isTooManyRequests());
    }

    @Test
    void oversizedBatchIsRejectedWholesale() throws Exception {
        String auth = authHeader();
        String id = start(auth);

        // cost 3 > limit 2: all-or-nothing - the whole batch is rejected
        mockMvc.perform(post("/api/v1/assessments/{id}/answers", id)
                        .header("Authorization", auth)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"answers":[
                                  {"questionId":"31000000-0000-0000-0000-000000000001","value":"adults"},
                                  {"questionId":"31000000-0000-0000-0000-000000000002","value":"female"},
                                  {"questionId":"31000000-0000-0000-0000-000000000005","value":"moderate"}
                                ]}
                                """))
                .andExpect(status().isTooManyRequests());
    }

    @Test
    void emptyBatchIsRejectedBeforeAnyRateLimitCharge() throws Exception {
        String auth = authHeader();
        String id = start(auth);

        // @NotEmpty: 400 with the standard validation envelope, not a confusing
        // downstream error - and it happens before any slot is consumed
        mockMvc.perform(post("/api/v1/assessments/{id}/answers", id)
                        .header("Authorization", auth)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"answers\":[]}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.type")
                        .value("https://api.vitaledge.local/probs/validation_error"));

        // proof no slot was burned by the rejected empty call: a full batch of 2 still fits
        mockMvc.perform(post("/api/v1/assessments/{id}/answers", id)
                        .header("Authorization", auth)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"answers":[
                                  {"questionId":"31000000-0000-0000-0000-000000000001","value":"adults"},
                                  {"questionId":"31000000-0000-0000-0000-000000000002","value":"female"}
                                ]}
                                """))
                .andExpect(status().isOk());
    }

    @Test
    void duplicateQuestionInBatchIsRejected() throws Exception {
        String auth = authHeader();
        String id = start(auth);

        // the same question twice in one batch would otherwise apply twice with
        // order-dependent semantics
        mockMvc.perform(post("/api/v1/assessments/{id}/answers", id)
                        .header("Authorization", auth)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"answers":[
                                  {"questionId":"31000000-0000-0000-0000-000000000001","value":"adults"},
                                  {"questionId":"31000000-0000-0000-0000-000000000001","value":"seniors"}
                                ]}
                                """))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.type")
                        .value("https://api.vitaledge.local/probs/DUPLICATE_QUESTION_IN_BATCH"));
    }
}
