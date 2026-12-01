package com.vitaledge;

import static org.hamcrest.Matchers.hasSize;
import static org.hamcrest.Matchers.not;
import static org.hamcrest.Matchers.emptyOrNullString;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;

/**
 * D-10 regression: completing an assessment must produce an evidence-based
 * nutrition block in the health profile — before M7 the profileData contained
 * only bmi/scores/risk_factors/extracted (no nutrient requirements, no
 * reference data, no rule versioning).
 *
 * <p>The full 6 required answers give complete inputs, so the block must be
 * fully populated ({@code inputs_sufficient=true}, 23 nutrients) and carry the
 * ruleset version that D-10 requires for historical interpretability.</p>
 */
@SuppressWarnings("deprecation")
class NutritionProfileApiTest extends BaseApiTest {

    private String authHeader() throws Exception {
        String email = newVerifiedUser();
        return "Bearer " + loginAndGetAccessToken(email, "StrongPass123!");
    }

    private String startAndComplete(String auth) throws Exception {
        String body = mockMvc.perform(post("/api/v1/assessments/start")
                        .header("Authorization", auth))
                .andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();
        String id = objectMapper.readTree(body).path("assessment").path("id").asText();

        mockMvc.perform(post("/api/v1/assessments/{id}/answers", id)
                        .header("Authorization", auth)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"answers":[
                                  {"questionId":"31000000-0000-0000-0000-000000000001","value":"adults"},
                                  {"questionId":"31000000-0000-0000-0000-000000000002","value":"female"},
                                  {"questionId":"31000000-0000-0000-0000-000000000003","value":70},
                                  {"questionId":"31000000-0000-0000-0000-000000000004","value":170},
                                  {"questionId":"31000000-0000-0000-0000-000000000005","value":"moderate"},
                                  {"questionId":"31000000-0000-0000-0000-000000000006","value":["weight_loss"]}
                                ]}
                                """))
                .andExpect(status().isOk());

        mockMvc.perform(post("/api/v1/assessments/{id}/complete", id)
                        .header("Authorization", auth))
                .andExpect(status().isOk());
        return id;
    }

    @Test
    void completedProfileCarriesVersionedNutritionBlock() throws Exception {
        String auth = authHeader();
        String id = startAndComplete(auth);

        mockMvc.perform(get("/api/v1/assessments/{id}", id).header("Authorization", auth))
                .andExpect(status().isOk())
                // D-10 rule versioning visible through the public API
                .andExpect(jsonPath("$.healthProfile.profileData.nutrition.rule_version")
                        .value("m7-v1"))
                .andExpect(jsonPath("$.healthProfile.profileData.nutrition.inputs_sufficient")
                        .value(true))
                .andExpect(jsonPath("$.healthProfile.profileData.nutrition.missing_inputs",
                        hasSize(0)))
                // 4 computed + 19 table nutrients
                .andExpect(jsonPath("$.healthProfile.profileData.nutrition.nutrients",
                        hasSize(23)))
                .andExpect(jsonPath("$.healthProfile.profileData.nutrition.nutrients[0].key")
                        .value("energy"))
                .andExpect(jsonPath("$.healthProfile.profileData.nutrition.nutrients[0].value")
                        .value(org.hamcrest.Matchers.greaterThan(0.0)))
                .andExpect(jsonPath("$.healthProfile.profileData.nutrition.nutrients[0].low")
                        .value(org.hamcrest.Matchers.greaterThan(0.0)))
                .andExpect(jsonPath("$.healthProfile.profileData.nutrition.notes[0]",
                        not(emptyOrNullString())))
                // adult female iron RDA = 18 mg (reference data actually applied)
                .andExpect(jsonPath("$.healthProfile.profileData.nutrition.nutrients[7].key")
                        .value("iron"))
                .andExpect(jsonPath("$.healthProfile.profileData.nutrition.nutrients[7].value")
                        .value(18.0));
    }

    @Test
    void legacyProfileBlocksRemainIntact() throws Exception {
        String auth = authHeader();
        String id = startAndComplete(auth);

        mockMvc.perform(get("/api/v1/assessments/{id}", id).header("Authorization", auth))
                .andExpect(status().isOk())
                // the M5 blocks must be untouched by the M7 addition
                .andExpect(jsonPath("$.healthProfile.bmi").exists())
                .andExpect(jsonPath("$.healthProfile.scores.overall").exists())
                .andExpect(jsonPath("$.healthProfile.riskFactors").exists())
                .andExpect(jsonPath("$.healthProfile.profileData.bmi").exists())
                .andExpect(jsonPath("$.healthProfile.profileData.counsellor_recommended")
                        .exists());
    }
}
