package com.vitaledge.config;

import com.vitaledge.infra.LettuceRedisClient;
import com.vitaledge.infra.RedisClient;
import io.micrometer.core.instrument.MeterRegistry;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.data.redis.core.StringRedisTemplate;

/**
 * Registers the production {@link RedisClient}.
 *
 * <p>The template is injected through an {@link ObjectProvider} rather than a constructor
 * dependency with {@code @ConditionalOnBean}: {@code @ConditionalOnBean} on a user
 * {@code @Configuration} is evaluated before auto-configuration registers
 * {@link StringRedisTemplate}, so the condition silently evaluated to {@code false} and the
 * bean was never created in a real (non-test) application context.</p>
 *
 * <p>Tests provide an in-memory {@link RedisClient} named {@code redisClient} and marked
 * {@code @Primary}. The production bean therefore uses a distinct bean name
 * ({@code lettuceRedisClient}) so the two definitions never collide when both are present;
 * by-type injection resolves to the test client. {@code application-test.yml} also excludes
 * the Redis auto-configuration, in which case the provider resolves to {@code null} and the
 * client fails loudly on use rather than pretending to be available.</p>
 */
@Configuration(proxyBeanMethods = false)
public class RedisClientConfig {

    @Bean
    public RedisClient lettuceRedisClient(ObjectProvider<StringRedisTemplate> redisTemplate,
                                          ObjectProvider<MeterRegistry> meterRegistry) {
        return new LettuceRedisClient(redisTemplate, meterRegistry);
    }
}
