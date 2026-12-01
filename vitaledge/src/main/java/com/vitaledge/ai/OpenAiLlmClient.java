package com.vitaledge.ai;

import com.vitaledge.config.ApplicationProperties;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.http.MediaType;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

/**
 * Real LLM backed by an OpenAI-compatible chat-completions API (OpenAI, OpenRouter,
 * Ollama, LM Studio, ...). Activated only when {@code vitaledge.llm.enabled=true};
 * otherwise {@link PlaceholderLlmClient} answers so the platform works offline too.
 * Any provider failure degrades gracefully to the placeholder responses.
 *
 * <p>D-11 hardening (M6): {@link #isAvailable()} is truthful (enabled AND key
 * configured - it previously claimed {@code true} even with a blank key), transient
 * failures get one bounded retry before falling back, and the client is built from the
 * auto-configured {@link RestClient.Builder} so tests can bind a
 * {@code MockRestServiceServer} instead of reaching the network.</p>
 */
@Component
@ConditionalOnProperty(prefix = "vitaledge.llm", name = "enabled", havingValue = "true")
public class OpenAiLlmClient implements LlmClient {

    private static final Logger log = LoggerFactory.getLogger(OpenAiLlmClient.class);

    /** One retry for transient failures (timeouts, 5xx) - never hammer a failing provider. */
    private static final int MAX_ATTEMPTS = 2;

    private final ApplicationProperties properties;
    private final RestClient restClient;
    private final ObjectMapper mapper = new ObjectMapper();
    private final PlaceholderLlmClient fallback = new PlaceholderLlmClient();

    /**
     * Spring constructor. Uses the static {@link RestClient#builder()} factory rather
     * than an injected builder: this app does NOT auto-configure a
     * {@code RestClient.Builder} bean (live-startup proved it — gotcha 24), and a
     * {@code @ConditionalOnProperty} bean is invisible to the default test profile, so
     * a missing bean would only ever surface at live startup.
     */
    @Autowired
    public OpenAiLlmClient(ApplicationProperties properties) {
        this(properties, RestClient.builder());
    }

    /** Test seam: binds a MockRestServiceServer-controlled builder. */
    OpenAiLlmClient(ApplicationProperties properties, RestClient.Builder builder) {
        this.properties = properties;
        ApplicationProperties.Llm llm = properties.getLlm();
        this.restClient = applyTimeouts(builder.clone()
                        .baseUrl(llm.getBaseUrl())
                        .defaultHeader("Authorization", "Bearer " + llm.getApiKey()))
                .build();
    }

    /**
     * Installs the timeout-bounded request factory. Package-private seam: tests bind a
     * {@code MockRestServiceServer} factory on the builder and must not have it
     * overwritten here.
     */
    RestClient.Builder applyTimeouts(RestClient.Builder builder) {
        SimpleClientHttpRequestFactory factory = new SimpleClientHttpRequestFactory();
        factory.setConnectTimeout(Duration.ofSeconds(10));
        factory.setReadTimeout(Duration.ofSeconds(properties.getLlm().getTimeoutSeconds()));
        return builder.requestFactory(factory);
    }

    @Override
    public String complete(String systemPrompt, List<ChatTurn> history, Map<String, Object> params) {
        if (!isAvailable()) {
            log.warn("LLM enabled but vitaledge.llm.api-key is blank; using fallback responses");
            return fallback.complete(systemPrompt, history, params);
        }
        ApplicationProperties.Llm llm = properties.getLlm();

        List<Map<String, String>> messages = new ArrayList<>();
        if (systemPrompt != null && !systemPrompt.isBlank()) {
            messages.add(Map.of("role", "system", "content", systemPrompt));
        }
        for (ChatTurn turn : history) {
            if (turn.content() == null || turn.content().isBlank()) {
                continue;
            }
            messages.add(Map.of("role", normalizeRole(turn.role()), "content", turn.content()));
        }

        Map<String, Object> body = Map.of(
                "model", llm.getModel(),
                "messages", messages,
                "temperature", params.getOrDefault("temperature", 0.7),
                "max_tokens", params.getOrDefault("max_tokens", 600));

        for (int attempt = 1; attempt <= MAX_ATTEMPTS; attempt++) {
            try {
                String response = restClient.post()
                        .uri("/chat/completions")
                        .contentType(MediaType.APPLICATION_JSON)
                        .body(body)
                        .retrieve()
                        .body(String.class);
                JsonNode root = mapper.readTree(response);
                JsonNode choices = root.get("choices");
                String text = "";
                if (choices != null && choices.isArray() && !choices.isEmpty()) {
                    JsonNode message = choices.get(0).get("message");
                    if (message != null && message.get("content") != null) {
                        text = message.get("content").asString();
                    }
                }
                if (text == null || text.isBlank()) {
                    log.warn("LLM returned an empty completion; using fallback response");
                    return fallback.complete(systemPrompt, history, params);
                }
                return text.trim();
            } catch (RestClientException e) {
                if (e.getMessage() != null && e.getMessage().contains("429")) {
                    log.warn("LLM rate limited; using fallback response");
                    return fallback.complete(systemPrompt, history, params);
                }
                log.warn("LLM call failed (attempt {}/{}): {}", attempt, MAX_ATTEMPTS, e.getMessage());
            }
        }
        log.warn("LLM unavailable after {} attempts; using fallback response", MAX_ATTEMPTS);
        return fallback.complete(systemPrompt, history, params);
    }

    /** The chat-completions API only accepts system/user/assistant roles. */
    private String normalizeRole(String role) {
        if (role == null) {
            return "user";
        }
        return switch (role.toLowerCase(Locale.ROOT)) {
            case "system" -> "system";
            case "assistant", "counsellor" -> "assistant";
            default -> "user";
        };
    }

    /**
     * D-11: truthful availability - the bean existing is not enough; a configured key
     * is required to actually reach the provider.
     */
    @Override
    public boolean isAvailable() {
        ApplicationProperties.Llm llm = properties.getLlm();
        return llm.isEnabled() && llm.getApiKey() != null && !llm.getApiKey().isBlank();
    }
}
