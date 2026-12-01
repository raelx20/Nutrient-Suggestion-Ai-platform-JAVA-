package com.vitaledge;

import static org.hamcrest.Matchers.everyItem;
import static org.hamcrest.Matchers.hasItem;
import static org.hamcrest.Matchers.is;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;

/**
 * D-05 regression: server-side answer validation.
 *
 * <p>Before this milestone {@code submitAnswers} accepted any JSON value for any
 * question - type, options, validationRules and isRequired were never read on the
 * server - and {@code complete()} fired with as little as one answer. Now every
 * value is checked against its question's contract (400 {@code INVALID_ANSWER}
 * with per-question {@code details}), and completion requires every active
 * required question to be answered (400 {@code INCOMPLETE_ASSESSMENT}).</p>
 */
@SuppressWarnings("deprecation")
class AnswerValidationTest extends BaseApiTest {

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

    @Test
    void selectRejectsUnknownOption() throws Exception {
        String auth = authHeader();
        String id = start(auth);

        mockMvc.perform(post("/api/v1/assessments/{id}/answers", id)
                        .header("Authorization", auth)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"answers":[{"questionId":"31000000-0000-0000-0000-000000000001","value":"teenagers"}]}
                                """))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.type")
                        .value("https://api.vitaledge.local/probs/INVALID_ANSWER"))
                .andExpect(jsonPath("$.errors[0].field").value("age_group"))
                .andExpect(jsonPath("$.errors[0].code").value("INVALID_OPTION"));
    }

    @Test
    void numberRejectsNonNumericAndOutOfRangeValues() throws Exception {
        String auth = authHeader();
        String id = start(auth);

        // wrong type: weight_kg rule {"min":2,"max":300} but value is not a number
        mockMvc.perform(post("/api/v1/assessments/{id}/answers", id)
                        .header("Authorization", auth)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"answers":[{"questionId":"31000000-0000-0000-0000-000000000003","value":"seventy"}]}
                                """))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors[0].field").value("weight_kg"))
                .andExpect(jsonPath("$.errors[0].code").value("INVALID_TYPE"));

        // below min
        mockMvc.perform(post("/api/v1/assessments/{id}/answers", id)
                        .header("Authorization", auth)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"answers":[{"questionId":"31000000-0000-0000-0000-000000000003","value":1}]}
                                """))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors[0].code").value("OUT_OF_RANGE"));

        // above max (height_cm {"min":50,"max":250})
        mockMvc.perform(post("/api/v1/assessments/{id}/answers", id)
                        .header("Authorization", auth)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"answers":[{"questionId":"31000000-0000-0000-0000-000000000004","value":300}]}
                                """))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors[0].code").value("OUT_OF_RANGE"));
    }

    @Test
    void multiSelectRejectsUnknownSelectionsAndEmptyRequired() throws Exception {
        String auth = authHeader();
        String id = start(auth);

        mockMvc.perform(post("/api/v1/assessments/{id}/answers", id)
                        .header("Authorization", auth)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"answers":[{"questionId":"31000000-0000-0000-0000-000000000008","value":["pizza"]}]}
                                """))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors[0].field").value("allergies"))
                .andExpect(jsonPath("$.errors[0].code").value("INVALID_OPTION"));

        // required multi_select answered with [] -> the required rule fires first
        mockMvc.perform(post("/api/v1/assessments/{id}/answers", id)
                        .header("Authorization", auth)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"answers":[{"questionId":"31000000-0000-0000-0000-000000000006","value":[]}]}
                                """))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors[0].field").value("health_goals"))
                .andExpect(jsonPath("$.errors[0].code").value("ANSWER_REQUIRED"));
    }

    @Test
    void booleanRejectsLooseStrings() throws Exception {
        String auth = authHeader();
        String id = start(auth);

        mockMvc.perform(post("/api/v1/assessments/{id}/answers", id)
                        .header("Authorization", auth)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"answers":[{"questionId":"31000000-0000-0000-0000-000000000015","value":"yes"}]}
                                """))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors[0].field").value("smoker"))
                .andExpect(jsonPath("$.errors[0].code").value("INVALID_TYPE"));

        submit(auth, id, """
                {"answers":[{"questionId":"31000000-0000-0000-0000-000000000015","value":false}]}
                """);
    }

    @Test
    void invalidBatchPersistsNothing() throws Exception {
        String auth = authHeader();
        String id = start(auth);

        // one valid + one invalid in the same batch -> whole batch rejected
        mockMvc.perform(post("/api/v1/assessments/{id}/answers", id)
                        .header("Authorization", auth)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"answers":[
                                  {"questionId":"31000000-0000-0000-0000-000000000003","value":70},
                                  {"questionId":"31000000-0000-0000-0000-000000000001","value":"nope"}
                                ]}
                                """))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.type")
                        .value("https://api.vitaledge.local/probs/INVALID_ANSWER"));

        // prove the valid half did NOT land: only the next valid answer counts
        mockMvc.perform(post("/api/v1/assessments/{id}/answers", id)
                        .header("Authorization", auth)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"answers":[{"questionId":"31000000-0000-0000-0000-000000000001","value":"adults"}]}
                                """))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.assessment.answeredQuestions").value(1));
    }

    @Test
    void completeRequiresEveryRequiredQuestion() throws Exception {
        String auth = authHeader();
        String id = start(auth);

        // answer only optional questions - not completable
        submit(auth, id, """
                {"answers":[{"questionId":"31000000-0000-0000-0000-000000000012","value":"O+"}]}
                """);

        mockMvc.perform(post("/api/v1/assessments/{id}/complete", id)
                        .header("Authorization", auth))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.type")
                        .value("https://api.vitaledge.local/probs/INCOMPLETE_ASSESSMENT"))
                .andExpect(jsonPath("$.errors[*].field", hasItem("age_group")))
                .andExpect(jsonPath("$.errors[*].field", hasItem("weight_kg")))
                .andExpect(jsonPath("$.errors[*].code", everyItem(is("REQUIRED_MISSING"))));

        // now answer all six required questions -> completable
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
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("completed"));
    }

    @Test
    void startReturnsValidationRules() throws Exception {
        String auth = authHeader();

        // FR-AS2: the start response carries the rules the server enforces
        mockMvc.perform(post("/api/v1/assessments/start").header("Authorization", auth))
                .andExpect(status().isCreated())
                // weight_kg (order 3 -> index 2): {"min":2,"max":300}
                .andExpect(jsonPath("$.questions[2].key").value("weight_kg"))
                .andExpect(jsonPath("$.questions[2].validationRules.min").value(2))
                .andExpect(jsonPath("$.questions[2].validationRules.max").value(300));
    }

    private String authHeader() throws Exception {
        String email = newVerifiedUser();
        return "Bearer " + loginAndGetAccessToken(email, "StrongPass123!");
    }
}
