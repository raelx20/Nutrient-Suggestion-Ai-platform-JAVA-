package com.vitaledge.config;

import com.vitaledge.common.util.EmailNormalizer;
import com.vitaledge.domain.user.Role;
import com.vitaledge.domain.user.User;
import com.vitaledge.repository.RoleRepository;
import com.vitaledge.repository.UserRepository;
import com.vitaledge.security.JwtAuthenticationFilter;
import java.util.Optional;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Component;

/**
 * D-04: provisions the first ADMIN principal from configuration.
 *
 * <p>Registration hardcodes the CONSUMER role and no endpoint grants ADMIN, so without
 * this runner every {@code /api/v1/admin/**} route is unreachable (the seeded ADMIN role
 * from V2 has no member). The account is created - or an existing account with the same
 * email is promoted - only when BOTH {@code vitaledge.security.bootstrap-admin.email}
 * and {@code ...password} are non-blank (env vars {@code SEED_ADMIN_EMAIL} /
 * {@code SEED_ADMIN_PASSWORD}); the empty defaults make the runner a no-op and keep
 * credentials out of the repository. Runs after Flyway (ApplicationRunner fires once the
 * context is fully started), so V2's roles are guaranteed to exist.</p>
 */
@Component
public class AdminBootstrap implements ApplicationRunner {

    private static final Logger log = LoggerFactory.getLogger(AdminBootstrap.class);
    private static final String ROLE_ADMIN = "ADMIN";

    private final UserRepository userRepository;
    private final RoleRepository roleRepository;
    private final PasswordEncoder passwordEncoder;
    private final ApplicationProperties properties;
    private final JwtAuthenticationFilter jwtAuthenticationFilter;

    public AdminBootstrap(UserRepository userRepository, RoleRepository roleRepository,
                          PasswordEncoder passwordEncoder, ApplicationProperties properties,
                          JwtAuthenticationFilter jwtAuthenticationFilter) {
        this.userRepository = userRepository;
        this.roleRepository = roleRepository;
        this.passwordEncoder = passwordEncoder;
        this.properties = properties;
        this.jwtAuthenticationFilter = jwtAuthenticationFilter;
    }

    @Override
    public void run(ApplicationArguments args) {
        ApplicationProperties.Security.BootstrapAdmin config = properties.getSecurity().getBootstrapAdmin();
        String rawEmail = config.getEmail();
        String rawPassword = config.getPassword();
        if (rawEmail == null || rawEmail.isBlank() || rawPassword == null || rawPassword.isBlank()) {
            return;
        }
        String email = EmailNormalizer.normalize(rawEmail);
        Role adminRole = roleRepository.findByName(ROLE_ADMIN)
                .orElseThrow(() -> new IllegalStateException(
                        "ADMIN role is not seeded (V2) - cannot bootstrap an admin"));

        Optional<User> existing = userRepository.findByEmail(email);
        if (existing.isEmpty()) {
            User user = new User(email, passwordEncoder.encode(rawPassword), config.getFullName());
            user.addRole(adminRole);
            user.markVerified();
            userRepository.save(user);
            log.info("D-04 bootstrap: created ADMIN account {}", email);
            return;
        }

        User user = existing.get();
        boolean hasAdmin = user.getRoles().stream().anyMatch(r -> ROLE_ADMIN.equals(r.getName()));
        if (!hasAdmin) {
            user.addRole(adminRole);
            user.incrementVersion();
            userRepository.save(user);
            jwtAuthenticationFilter.invalidatePrincipalCache(user.getId());
            log.info("D-04 bootstrap: promoted {} to ADMIN", email);
        }
        if (!user.isVerified()) {
            user.markVerified();
            userRepository.save(user);
        }
    }
}
