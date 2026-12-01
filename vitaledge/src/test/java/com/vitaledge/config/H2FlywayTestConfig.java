package com.vitaledge.config;

import org.springframework.boot.flyway.autoconfigure.FlywayConfigurationCustomizer;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * Test-scope wiring for {@link H2TypeShimsCallback} (D-18).
 *
 * <p>Registered through a {@link FlywayConfigurationCustomizer} because Spring Boot 4
 * removed the {@code spring.flyway.callbacks} property (only {@code callback-locations}
 * remains) and because {@code spring.flyway.init-sql} is silently ignored when Flyway is
 * handed an external {@code javax.sql.DataSource} — which is our case.</p>
 */
@Configuration(proxyBeanMethods = false)
public class H2FlywayTestConfig {

    @Bean
    public FlywayConfigurationCustomizer h2TypeShimsCustomizer() {
        return configuration -> configuration.callbacks(new H2TypeShimsCallback());
    }
}
