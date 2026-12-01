package com.vitaledge.config;

import com.vitaledge.ai.LlmClient;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Primary;

/**
 * D-20 test support: a capturing {@link LlmClient} that records every complete() call
 * (system prompt + turns) and answers with a fixed marker. Replaces the placeholder in
 * tests that assert WHAT the orchestrator sends to the model - the placeholder's
 * canned answers cannot reveal prompt doubles or truncation.
 */
@TestConfiguration
public class CapturingLlmConfig {

    public static final String MARKER_REPLY = "[captured-reply]";

    public static final class CapturingLlmClient implements LlmClient {

        private final List<Call> calls = Collections.synchronizedList(new ArrayList<>());

        @Override
        public String complete(String systemPrompt, List<ChatTurn> history,
                               Map<String, Object> params) {
            calls.add(new Call(systemPrompt, List.copyOf(history)));
            return MARKER_REPLY;
        }

        @Override
        public boolean isAvailable() {
            return true;
        }

        public List<Call> calls() {
            return List.copyOf(calls);
        }

        public Call lastCall() {
            return calls.get(calls.size() - 1);
        }

        /** One recorded complete() invocation. */
        public record Call(String systemPrompt, List<ChatTurn> turns) {
        }
    }

    @Bean
    @Primary
    public CapturingLlmClient capturingLlmClient() {
        return new CapturingLlmClient();
    }
}
