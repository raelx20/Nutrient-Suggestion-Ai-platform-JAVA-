package com.vitaledge.config;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.vitaledge.infra.LettuceRedisClient;
import com.vitaledge.infra.RedisClient;
import org.junit.jupiter.api.Test;
import org.springframework.boot.autoconfigure.AutoConfigurations;
import org.springframework.boot.data.redis.autoconfigure.DataRedisAutoConfiguration;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;

/**
 * Regression tests for the production {@link RedisClient} wiring.
 *
 * <p>The previous implementation guarded the bean with {@code @ConditionalOnBean} inside a
 * user {@code @Configuration}. User configurations are processed before auto-configurations,
 * so the condition always evaluated to {@code false} in a real application and the context
 * failed to start with "required a bean of type RedisClient that could not be found".
 * Unit/API tests never caught it because {@link TestRedisConfig} supplies a
 * {@code @Primary} in-memory client.</p>
 */
class RedisClientConfigTest {

    @Test
    void createsLettuceClientWhenRedisAutoConfigurationIsActive() {
        new ApplicationContextRunner()
                .withConfiguration(AutoConfigurations.of(DataRedisAutoConfiguration.class))
                .withUserConfiguration(RedisClientConfig.class)
                .run(context -> {
                    assertThat(context).hasSingleBean(RedisClient.class);
                    assertThat(context.getBean(RedisClient.class))
                            .isInstanceOf(LettuceRedisClient.class);
                });
    }

    @Test
    void createsClientWhenRedisAutoConfigurationIsAbsentAndFailsLoudlyOnUse() {
        // Mirrors the test profile: the bean is constructible without a template, ping()
        // degrades to false (readiness probe), and mutating operations throw instead of
        // silently pretending Redis is available.
        new ApplicationContextRunner()
                .withUserConfiguration(RedisClientConfig.class)
                .run(context -> {
                    assertThat(context).hasSingleBean(RedisClient.class);
                    RedisClient client = context.getBean(RedisClient.class);
                    assertThat(client).isInstanceOf(LettuceRedisClient.class);
                    assertThat(client.ping()).isFalse();
                    assertThatThrownBy(() -> client.get("any"))
                            .isInstanceOf(IllegalStateException.class);
                    assertThatThrownBy(() -> client.slidingWindowAllow("k", 1, 60))
                            .isInstanceOf(IllegalStateException.class);
                });
    }
}
