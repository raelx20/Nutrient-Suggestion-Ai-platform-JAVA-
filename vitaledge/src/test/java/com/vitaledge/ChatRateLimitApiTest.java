package com.vitaledge;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.test.context.TestPropertySource;

/**
 * D-20 regression: per-USER chat rate limiting. Every message costs a provider call,
 * so before this cap a single account could pump unlimited requests through the chat
 * endpoint (only a global per-IP filter existed).
 *
 * <p>Own cached context with {@code chat-per-user-per-hour=2}; its in-memory Redis
 * starts empty, so the first two messages pass and the third is 429.</p>
 */
@SuppressWarnings("deprecation")
@TestPropertySource(properties = "vitaledge.rate-limit.chat-per-user-per-hour=2")
class ChatRateLimitApiTest extends BaseApiTest {

    private String authHeader() throws Exception {
        String email = newVerifiedUser();
        return "Bearer " + loginAndGetAccessToken(email, "StrongPass123!");
    }

    private void send(String auth, String text) throws Exception {
        mockMvc.perform(post("/api/v1/chat")
                        .header("Authorization", auth)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"message":"%s","sessionType":"general"}
                                """.formatted(text)))
                .andExpect(status().isOk());
    }

    @Test
    void thirdMessageFromSameUserIsRejected() throws Exception {
        String auth = authHeader();

        send(auth, "first message");
        send(auth, "second message");

        // third within the hour -> 429, per user regardless of conversation
        mockMvc.perform(post("/api/v1/chat")
                        .header("Authorization", auth)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"message":"third message","sessionType":"general"}
                                """))
                .andExpect(status().isTooManyRequests());
    }

    @Test
    void otherUsersAreUnaffected() throws Exception {
        String first = authHeader();
        String second = authHeader();

        send(first, "one");
        send(first, "two");
        mockMvc.perform(post("/api/v1/chat")
                        .header("Authorization", first)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"message":"three","sessionType":"general"}
                                """))
                .andExpect(status().isTooManyRequests()); // first user exhausted

        // the limit is per USER: a different account still has its own window
        send(second, "hello from another account");
    }
}
