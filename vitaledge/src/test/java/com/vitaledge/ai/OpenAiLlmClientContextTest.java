package com.vitaledge.ai;

import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.vitaledge.config.ApplicationProperties;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.ApplicationContext;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.TestPropertySource;

/**
 * D-11 wiring regression: {@code OpenAiLlmClient} is {@code @ConditionalOnProperty},
 * so with the default test profile ({@code llm.enabled=false}) it NEVER instantiates -
 * constructor/wiring bugs in it are invisible to the whole H2 suite. That is exactly
 * how a missing {@code RestClient.Builder} dependency passed every test and only
 * failed at live startup (M6 gotcha 24). This test flips the property on and asserts
 * the bean is created and truthful, WITHOUT making any network call.
 */
@SpringBootTest
@ActiveProfiles("test")
@TestPropertySource(properties = {
        "vitaledge.llm.enabled=true",
        "vitaledge.llm.api-key=sk-wiring-test"
})
class OpenAiLlmClientContextTest {

    @Autowired
    private ApplicationContext context;

    @Autowired
    private ApplicationProperties properties;

    @Test
    void clientBeanIsCreatedWhenLlmEnabled() {
        assertTrue(properties.getLlm().isEnabled());
        Object bean = context.getBean(OpenAiLlmClient.class);
        assertNotNull(bean, "enabling vitaledge.llm must produce a real client bean "
                + "(constructor dependencies must all be satisfiable)");
        assertTrue(((OpenAiLlmClient) bean).isAvailable(),
                "configured key must yield isAvailable()==true");
    }
}
