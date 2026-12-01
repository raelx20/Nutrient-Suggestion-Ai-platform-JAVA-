package com.vitaledge;

import static org.hamcrest.Matchers.hasItem;
import static org.hamcrest.Matchers.hasSize;
import static org.hamcrest.Matchers.lessThanOrEqualTo;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;

/**
 * D-19 API test: recommendation targeting and confidence after the D-19 core fix.
 *
 * <p>Both cases fail on pre-fix code:</p>
 * <ul>
 *   <li>D-19a: pre-fix reads {@code bmi} from {@code extracted} (null there) so every
 *       user targets {@code medium}; an obese user would NOT get product 0004
 *       (low category) at rank 1 with category 100.</li>
 *   <li>D-19b: pre-fix confidence denominator is 100, so confidence exceeds 1.</li>
 * </ul>
 *
 * <p>The seeded obese path: weight 100 kg / height 160 cm → BMI ≈ 39 → obese_class_ii
 * → target category {@code low} → product 0004 (Low-Calorie Meal Replacement, low,
 * adults) scores category 100 and ranks first.</p>
 */
class RecommendationTargetingApiTest extends BaseApiTest {

    private static final String REQUIRED_ANSWERS = """
        {"answers":[
          {"questionId":"31000000-0000-0000-0000-000000000001","value":"adults"},
          {"questionId":"31000000-0000-0000-0000-000000000002","value":"female"},
          {"questionId":"31000000-0000-0000-0000-000000000003","value":100},
          {"questionId":"31000000-0000-0000-0000-000000000004","value":160},
          {"questionId":"31000000-0000-0000-0000-000000000005","value":"moderate"},
          {"questionId":"31000000-0000-0000-0000-000000000006","value":["weight_loss"]}
        ]}
        """;

    private String[] completeObeseAssessment() throws Exception {
        String email = newVerifiedUser();
        String token = loginAndGetAccessToken(email, "StrongPass123!");
        String auth = "Bearer " + token;

        String sessionId = mockMvc.perform(post("/api/v1/assessments/start").header("Authorization", auth))
                .andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();
        String id = objectMapper.readTree(sessionId).path("assessment").path("id").asText();

        mockMvc.perform(post("/api/v1/assessments/{id}/answers", id)
                        .header("Authorization", auth)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(REQUIRED_ANSWERS))
                .andExpect(status().isOk());

        mockMvc.perform(post("/api/v1/assessments/{id}/complete", id).header("Authorization", auth))
                .andExpect(status().isOk());
        return new String[]{id, auth};
    }

    @Test
    void obeseUserGetsLowCategoryProductRankOneWithConfidenceAtMostOne() throws Exception {
        String[] result = completeObeseAssessment();
        String id = result[0];
        String auth = result[1];

        mockMvc.perform(get("/api/v1/assessments/{id}", id).header("Authorization", auth))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.recommendations[0].productSku").value("SKU-0004"))
                .andExpect(jsonPath("$.recommendations[0].rank").value(1))
                // D-19a: low-category product vs obese user scores category 100.
                .andExpect(jsonPath("$.recommendations[0].scoreComponents[?(@.metric=='category')].value",
                        hasItem(100.0)))
                // D-19b: confidence monotone, always <= 1 (theoretical max 140).
                .andExpect(jsonPath("$.recommendations[0].confidence", lessThanOrEqualTo(1.0)));
    }

    @Test
    void mediumProductsShowCategory70() throws Exception {
        String[] result = completeObeseAssessment();
        String id = result[0];
        String auth = result[1];

        // Target is low, so every medium product scores category 70.
        mockMvc.perform(get("/api/v1/assessments/{id}", id).header("Authorization", auth))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.recommendations[*].productCategory", hasItem("medium")))
                .andExpect(jsonPath("$.recommendations[?(@.productCategory=='medium')]"
                        + ".scoreComponents[?(@.metric=='category')].value", hasItem(70.0)));
    }
}
