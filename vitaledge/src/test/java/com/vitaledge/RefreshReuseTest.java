package com.vitaledge;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MvcResult;
import tools.jackson.databind.JsonNode;

/**
 * D-06 regression: refresh-token reuse detection.
 *
 * <p>Rotating a refresh token used to leave the rest of the token family alive, so a
 * stolen (already-exchanged) token could be replayed while the thief's replacement kept
 * working - contradicting REQUIREMENTS.md and SECURITY.md, both of which require the
 * family to be revoked on reuse.</p>
 */
class RefreshReuseTest extends BaseApiTest {

    @Test
    void reuseOfRotatedRefreshTokenRevokesTheWholeFamily() throws Exception {
        String email = newVerifiedUser();
        String firstRefresh = loginAndGetRefreshToken(email, "StrongPass123!");

        // rotate: first -> second (first is now revoked AND replaced)
        String secondRefresh = rotate(firstRefresh);

        // replaying the already-exchanged token must be refused...
        mockMvc.perform(post("/api/v1/auth/refresh")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"refreshToken":"%s"}
                                """.formatted(firstRefresh)))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.type")
                        .value("https://api.vitaledge.local/probs/AUTHENTICATION_ERROR"));

        // ...and must have revoked the entire family: the legitimate replacement
        // is dead too, so the session requires a fresh login (D-06).
        mockMvc.perform(post("/api/v1/auth/refresh")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"refreshToken":"%s"}
                                """.formatted(secondRefresh)))
                .andExpect(status().isUnauthorized());

        // a fresh login still works (it starts a NEW family, unaffected by the revocation)
        mockMvc.perform(post("/api/v1/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"email":"%s","password":"StrongPass123!"}
                                """.formatted(email)))
                .andExpect(status().isOk());
    }

    @Test
    void expiredOrRevokedTokenWithoutReplacementIsPlain401() throws Exception {
        String email = newVerifiedUser();
        String refresh = loginAndGetRefreshToken(email, "StrongPass123!");

        // logout revokes the family without replacement -> replaying it later is a
        // plain 401 (no reuse semantics: nothing was rotated away)
        String accessToken = loginAndGetAccessToken(email, "StrongPass123!");
        mockMvc.perform(post("/api/v1/auth/logout")
                        .header("Authorization", "Bearer " + accessToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"refreshToken":"%s"}
                                """.formatted(refresh)))
                .andExpect(status().isOk());

        mockMvc.perform(post("/api/v1/auth/refresh")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"refreshToken":"%s"}
                                """.formatted(refresh)))
                .andExpect(status().isUnauthorized());
    }

    private String rotate(String refreshToken) throws Exception {
        MvcResult result = mockMvc.perform(post("/api/v1/auth/refresh")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"refreshToken":"%s"}
                                """.formatted(refreshToken)))
                .andExpect(status().isOk())
                .andReturn();
        JsonNode json = objectMapper.readTree(result.getResponse().getContentAsString());
        return json.path("refreshToken").asText();
    }
}
