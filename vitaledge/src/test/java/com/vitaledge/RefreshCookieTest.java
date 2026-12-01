package com.vitaledge;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.cookie;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockCookie;

/**
 * D-40 regression: the refresh token is delivered as an {@code httpOnly} cookie so a
 * browser never has to persist it in JS-visible storage (the old flow kept it in
 * {@code sessionStorage}, readable by any XSS payload).
 *
 * <p>The body copy of the refresh token is deliberately retained for non-browser API
 * clients and the rest of the suite - these tests pin the cookie channel: it is set on
 * login, is {@code httpOnly}, and a refresh with NO body succeeds purely from the
 * cookie (the browser path).</p>
 */
class RefreshCookieTest extends BaseApiTest {

    private static final String COOKIE_NAME = "vitaledge_rt";

    @Test
    void loginSetsHttpOnlyRefreshCookie() throws Exception {
        String email = newVerifiedUser();

        mockMvc.perform(post("/api/v1/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"email":"%s","password":"StrongPass123!"}
                                """.formatted(email)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.refreshToken").isNotEmpty())
                .andExpect(cookie().exists(COOKIE_NAME))
                .andExpect(cookie().httpOnly(COOKIE_NAME, true))
                .andExpect(cookie().path(COOKIE_NAME, "/api/v1/auth"));
    }

    @Test
    void refreshSucceedsFromCookieAloneWithNoBody() throws Exception {
        String email = newVerifiedUser();

        // capture the refresh cookie from login
        var loginCookie = mockMvc.perform(post("/api/v1/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"email":"%s","password":"StrongPass123!"}
                                """.formatted(email)))
                .andExpect(status().isOk())
                .andReturn()
                .getResponse()
                .getCookie(COOKIE_NAME);

        // refresh with NO body - only the httpOnly cookie (the browser path)
        mockMvc.perform(post("/api/v1/auth/refresh")
                        .cookie(new MockCookie(COOKIE_NAME, loginCookie.getValue())))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.accessToken").isNotEmpty())
                .andExpect(cookie().exists(COOKIE_NAME));
    }

    @Test
    void refreshWithoutBodyOrCookieIsRejected() throws Exception {
        mockMvc.perform(post("/api/v1/auth/refresh")
                        .contentType(MediaType.APPLICATION_JSON))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void logoutClearsTheRefreshCookie() throws Exception {
        String email = newVerifiedUser();
        var login = mockMvc.perform(post("/api/v1/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"email":"%s","password":"StrongPass123!"}
                                """.formatted(email)))
                .andExpect(status().isOk())
                .andReturn();
        String access = objectMapper.readTree(login.getResponse().getContentAsString())
                .path("accessToken").asText();
        MockCookie refresh = new MockCookie(COOKIE_NAME,
                login.getResponse().getCookie(COOKIE_NAME).getValue());

        mockMvc.perform(post("/api/v1/auth/logout")
                        .header("Authorization", "Bearer " + access)
                        .cookie(refresh))
                .andExpect(status().isOk())
                .andExpect(cookie().maxAge(COOKIE_NAME, 0));
    }
}
