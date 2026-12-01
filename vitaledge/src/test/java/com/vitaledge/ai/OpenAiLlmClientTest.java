package com.vitaledge.ai;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.vitaledge.config.ApplicationProperties;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.test.web.client.match.MockRestRequestMatchers;
import org.springframework.test.web.client.response.MockRestResponseCreators;
import org.springframework.web.client.RestClient;

/**
 * D-11 regression: the real OpenAI-compatible client previously had ZERO test
 * coverage and a lying {@code isAvailable()} (always {@code true}, even with a blank
 * key). Now: availability is truthful, the happy path parses
 * {@code choices[0].message.content}, and failures (HTTP 5xx) degrade to the
 * placeholder answers instead of throwing.
 *
 * <p>Uses {@link MockRestServiceServer} bound to the injected {@link RestClient.Builder}
 * - no network. The client subclass skips {@code applyTimeouts} so the mock's request
 * factory survives (the production one would replace it and send real requests).</p>
 */
class OpenAiLlmClientTest {

    private ApplicationProperties properties;

    @BeforeEach
    void setUp() {
        properties = new ApplicationProperties();
        properties.getLlm().setEnabled(true);
        properties.getLlm().setApiKey("sk-test");
        properties.getLlm().setBaseUrl("https://llm.test/v1");
        properties.getLlm().setModel("test-model");
        properties.getLlm().setTimeoutSeconds(5);
    }

    /** Test client: same behavior, but keeps the MockRestServiceServer request factory. */
    private OpenAiLlmClient testClient(RestClient.Builder builder) {
        return new OpenAiLlmClient(properties, builder) {
            @Override
            RestClient.Builder applyTimeouts(RestClient.Builder b) {
                return b;
            }
        };
    }

    private static final String SYSTEM = "You are a test assistant.";
    private static final List<LlmClient.ChatTurn> TURNS =
            List.of(new LlmClient.ChatTurn("user", "hello"));

    @Test
    void isAvailableIsTruthfulAboutTheKey() {
        properties.getLlm().setApiKey("");
        assertFalse(testClient(RestClient.builder()).isAvailable(),
                "blank key must NOT claim availability");

        properties.getLlm().setApiKey("sk-test");
        assertTrue(testClient(RestClient.builder()).isAvailable());
    }

    @Test
    void parsesCompletionContent() {
        RestClient.Builder builder = RestClient.builder();
        MockRestServiceServer server = MockRestServiceServer.bindTo(builder).build();
        OpenAiLlmClient client = testClient(builder);

        server.expect(MockRestRequestMatchers.requestTo("https://llm.test/v1/chat/completions"))
                .andRespond(MockRestResponseCreators.withSuccess("""
                        {"choices":[{"message":{"role":"assistant","content":"  Hi there, I can help.  "}}]}
                        """, MediaType.APPLICATION_JSON));

        String reply = client.complete(SYSTEM, TURNS, Map.of());
        assertEquals("Hi there, I can help.", reply, "content must be parsed and trimmed");
        server.verify();
    }

    @Test
    void httpServerErrorRetriesOnceThenFallsBackToPlaceholder() {
        RestClient.Builder builder = RestClient.builder();
        MockRestServiceServer server = MockRestServiceServer.bindTo(builder).build();
        OpenAiLlmClient client = testClient(builder);

        // MAX_ATTEMPTS=2 -> exactly two calls, then the placeholder answers
        server.expect(MockRestRequestMatchers.requestTo("https://llm.test/v1/chat/completions"))
                .andRespond(MockRestResponseCreators.withServerError());
        server.expect(MockRestRequestMatchers.requestTo("https://llm.test/v1/chat/completions"))
                .andRespond(MockRestResponseCreators.withServerError());

        String reply = client.complete(SYSTEM,
                List.of(new LlmClient.ChatTurn("user", "hello there")), Map.of());
        assertFalse(reply.isBlank(), "fallback must still answer");
        assertTrue(reply.contains("Hello"), "expected a placeholder answer, got: " + reply);
        server.verify();
    }

    @Test
    void blankKeyUsesFallbackWithoutCallingTheNetwork() {
        properties.getLlm().setApiKey("");
        RestClient.Builder builder = RestClient.builder();
        MockRestServiceServer server = MockRestServiceServer.bindTo(builder).build();
        OpenAiLlmClient client = testClient(builder);

        String reply = client.complete(SYSTEM,
                List.of(new LlmClient.ChatTurn("user", "hello")), Map.of());
        assertFalse(reply.isBlank(), "fallback must answer");
        server.verify(); // no expectations registered -> passes only if zero calls made
    }

    @Test
    void rateLimited429FallsBackToPlaceholder() {
        properties.getLlm().setTimeoutSeconds(1);
        RestClient.Builder builder = RestClient.builder();
        MockRestServiceServer server = MockRestServiceServer.bindTo(builder).build();
        OpenAiLlmClient client = testClient(builder);

        // 429 rate limited -> immediate fallback (no retry in OpenAiLlmClient)
        server.expect(MockRestRequestMatchers.requestTo("https://llm.test/v1/chat/completions"))
                .andRespond(MockRestResponseCreators.withStatus(org.springframework.http.HttpStatus.TOO_MANY_REQUESTS)
                        .header("Retry-After", "1")
                        .body("{\"error\":{\"message\":\"rate limited\"}}")
                        .contentType(MediaType.APPLICATION_JSON));

        String reply = client.complete(SYSTEM, TURNS, Map.of());
        assertFalse(reply.isBlank(), "fallback must answer when rate limited");
        assertTrue(reply.contains("Hello"), "expected a placeholder answer, got: " + reply);
        server.verify();
    }

    @Test
    void slowProviderTimeoutFallsBackToPlaceholder() {
        properties.getLlm().setTimeoutSeconds(1);
        RestClient.Builder builder = RestClient.builder();
        MockRestServiceServer server = MockRestServiceServer.bindTo(builder).build();
        OpenAiLlmClient client = testClient(builder);

        // Simulate a read timeout on both attempts (MAX_ATTEMPTS=2)
        server.expect(MockRestRequestMatchers.requestTo("https://llm.test/v1/chat/completions"))
                .andRespond(request -> {
                    throw new java.io.IOException("Simulated read timeout");
                });
        server.expect(MockRestRequestMatchers.requestTo("https://llm.test/v1/chat/completions"))
                .andRespond(request -> {
                    throw new java.io.IOException("Simulated read timeout");
                });

        String reply = client.complete(SYSTEM, TURNS, Map.of());
        assertFalse(reply.isBlank(), "fallback must answer when provider times out");
        assertTrue(reply.contains("Hello"), "expected a placeholder answer, got: " + reply);
        server.verify();
    }

    @Test
    void persistentFailuresFallBackToPlaceholder() {
        RestClient.Builder builder = RestClient.builder();
        MockRestServiceServer server = MockRestServiceServer.bindTo(builder).build();
        OpenAiLlmClient client = testClient(builder);

        // MAX_ATTEMPTS=2 -> two connection failures, then placeholder
        server.expect(MockRestRequestMatchers.requestTo("https://llm.test/v1/chat/completions"))
                .andRespond(MockRestResponseCreators.withServerError());
        server.expect(MockRestRequestMatchers.requestTo("https://llm.test/v1/chat/completions"))
                .andRespond(MockRestResponseCreators.withServerError());

        String reply = client.complete(SYSTEM, TURNS, Map.of());
        assertFalse(reply.isBlank(), "fallback must answer after persistent failures");
        assertTrue(reply.contains("Hello"), "expected a placeholder answer, got: " + reply);
        server.verify();
    }

    @Test
    void placeholderDoesNotEchoSensitiveInput() {
        PlaceholderLlmClient client = new PlaceholderLlmClient();
        String sensitiveInput = "my SSN is 123-45-6789 and my credit card is 4111-1111-1111-1111";
        List<LlmClient.ChatTurn> turns = List.of(new LlmClient.ChatTurn("user", sensitiveInput));
        String reply = client.complete("You are an assistant.", turns, Map.of());
        assertFalse(reply.contains("123-45-6789"), "SSN must not be echoed in response");
        assertFalse(reply.contains("4111-1111-1111-1111"), "credit card must not be echoed in response");
        assertFalse(reply.contains(sensitiveInput), "raw input must not appear in response");
    }
}
