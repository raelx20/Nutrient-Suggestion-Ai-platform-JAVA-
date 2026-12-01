package com.vitaledge.config;

import com.vitaledge.service.EmailSender;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Primary;

/**
 * D-21 test double: captures every outgoing email in memory so API tests can read
 * the verification link the way a user would (from the inbox), instead of from the
 * register response. Registered {@code @Primary}, it replaces {@code SmtpEmailSender}
 * wherever {@code BaseApiTest} (or any test importing this config) boots the context.
 */
@Configuration
public class TestEmailConfig {

    /** Extracts the raw token from the emailed {@code ...?token=...} link. */
    private static final Pattern TOKEN_IN_LINK = Pattern.compile("[?&]token=([^\\s&]+)");

    @Bean
    @Primary
    public CapturingEmailSender capturingEmailSender() {
        return new CapturingEmailSender();
    }

    /** Thread-safe in-memory outbox. */
    public static class CapturingEmailSender implements EmailSender {

        public record SentEmail(String to, String subject, String body) {
        }

        private final List<SentEmail> sent = new CopyOnWriteArrayList<>();

        @Override
        public void send(String to, String subject, String body) {
            sent.add(new SentEmail(to, subject, body));
        }

        /** The most recent verification token emailed to this address, if any. */
        public Optional<String> lastVerificationTokenFor(String to) {
            return sent.stream()
                    .filter(e -> e.to().equalsIgnoreCase(to))
                    .reduce((first, last) -> last)
                    .flatMap(e -> {
                        Matcher m = TOKEN_IN_LINK.matcher(e.body());
                        return m.find() ? Optional.of(m.group(1)) : Optional.empty();
                    });
        }

        public List<SentEmail> allSent() {
            return List.copyOf(sent);
        }

        public void clear() {
            sent.clear();
        }
    }
}
