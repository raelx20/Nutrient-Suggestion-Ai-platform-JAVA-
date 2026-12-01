package com.vitaledge.config;

import com.vitaledge.security.UserPrincipal;
import java.util.Optional;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.data.domain.AuditorAware;
import org.springframework.data.jpa.repository.config.EnableJpaAuditing;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;

/**
 * D-49: populates {@code created_by}/{@code updated_by} on every entity that extends
 * {@code BaseEntity} (mapped through {@code @CreatedBy}/{@code @LastModifiedBy}).
 *
 * <p>The auditor is the authenticated request's principal email; when no request
 * authentication exists (V2/V3-style seeds, scheduled jobs such as
 * {@code TokenMaintenanceService}, anonymous flows like registration) the value is the
 * literal {@code "system"}. The columns are nullable in the schema (V7), so rows written
 * before V7 keep NULL rather than a fabricated actor.</p>
 */
@Configuration(proxyBeanMethods = false)
@EnableJpaAuditing
public class JpaAuditingConfig {

    @Bean
    public AuditorAware<String> auditorAware() {
        return () -> {
            Authentication authentication = SecurityContextHolder.getContext().getAuthentication();
            if (authentication != null
                    && authentication.getPrincipal() instanceof UserPrincipal principal) {
                return Optional.of(principal.email());
            }
            return Optional.of("system");
        };
    }
}
