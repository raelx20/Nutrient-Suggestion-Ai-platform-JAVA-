package com.vitaledge.config;

import java.util.ArrayList;
import java.util.List;
import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * Application-specific configuration. Maps to the {@code vitaledge.*} prefix and
 * is populated from environment variables with relaxed binding.
 */
@ConfigurationProperties(prefix = "vitaledge")
public class ApplicationProperties {

    private final Security security = new Security();
    private final Cors cors = new Cors();
    private final RateLimit rateLimit = new RateLimit();
    private final Cache cache = new Cache();
    private final Llm llm = new Llm();
    private final Mail mail = new Mail();

    /** External LLM (OpenAI-compatible chat completions API). */
    public static class Llm {
        /** When false (default) the deterministic placeholder client answers chats. */
        private boolean enabled = false;
        private String apiKey = "";
        private String baseUrl = "https://api.openai.com/v1";
        private String model = "gpt-4o-mini";
        private int timeoutSeconds = 60;

        public boolean isEnabled() {
            return enabled;
        }

        public void setEnabled(boolean enabled) {
            this.enabled = enabled;
        }

        public String getApiKey() {
            return apiKey;
        }

        public void setApiKey(String apiKey) {
            this.apiKey = apiKey;
        }

        public String getBaseUrl() {
            return baseUrl;
        }

        public void setBaseUrl(String baseUrl) {
            this.baseUrl = baseUrl;
        }

        public String getModel() {
            return model;
        }

        public void setModel(String model) {
            this.model = model;
        }

        public int getTimeoutSeconds() {
            return timeoutSeconds;
        }

        public void setTimeoutSeconds(int timeoutSeconds) {
            this.timeoutSeconds = timeoutSeconds;
        }
    }

    public static class Security {
        /** JWT signing key (min 32 characters). */
        private String secretKey = "";
        private String algorithm = "HS256";
        private int accessTokenExpireMinutes = 15;
        private int refreshTokenExpireDays = 7;
        private int emailVerificationExpireHours = 24;

        /**
         * D-40: the refresh token is delivered as an {@code httpOnly} cookie so it is
         * never readable (or persistable) by JavaScript. {@code false} for local HTTP
         * dev; production sets COOKIE_SECURE=true so the cookie is HTTPS-only.
         */
        private boolean cookieSecure = false;
        /** Cookie scope - restricted to the auth endpoints to limit exposure. */
        private String cookiePath = "/api/v1/auth";
        private String cookieName = "vitaledge_rt";

        public boolean isCookieSecure() {
            return cookieSecure;
        }

        public void setCookieSecure(boolean cookieSecure) {
            this.cookieSecure = cookieSecure;
        }

        public String getCookiePath() {
            return cookiePath;
        }

        public void setCookiePath(String cookiePath) {
            this.cookiePath = cookiePath;
        }

        public String getCookieName() {
            return cookieName;
        }

        public void setCookieName(String cookieName) {
            this.cookieName = cookieName;
        }

        /**
         * D-04: the first ADMIN is provisioned at startup from configuration instead of
         * being baked into a migration. Empty by default -> the runner is a no-op (and no
         * credentials exist anywhere in the repository); Compose/production set
         * SEED_ADMIN_EMAIL / SEED_ADMIN_PASSWORD to create or promote the admin.
         *
         * <p>Nested class on purpose: the yml keys are {@code bootstrap-admin.email}
         * etc., and relaxed binding only maps a dotted path onto a nested object - flat
         * {@code bootstrapAdminEmail} fields would expect {@code bootstrap-admin-email}
         * and silently bind nothing.</p>
         */
        private final BootstrapAdmin bootstrapAdmin = new BootstrapAdmin();

        public static class BootstrapAdmin {
            private String email = "";
            private String password = "";
            private String fullName = "Platform Administrator";

            public String getEmail() {
                return email;
            }

            public void setEmail(String email) {
                this.email = email;
            }

            public String getPassword() {
                return password;
            }

            public void setPassword(String password) {
                this.password = password;
            }

            public String getFullName() {
                return fullName;
            }

            public void setFullName(String fullName) {
                this.fullName = fullName;
            }
        }

        public BootstrapAdmin getBootstrapAdmin() {
            return bootstrapAdmin;
        }

        public String getSecretKey() {
            return secretKey;
        }

        public void setSecretKey(String secretKey) {
            this.secretKey = secretKey;
        }

        public String getAlgorithm() {
            return algorithm;
        }

        public void setAlgorithm(String algorithm) {
            this.algorithm = algorithm;
        }

        public int getAccessTokenExpireMinutes() {
            return accessTokenExpireMinutes;
        }

        public void setAccessTokenExpireMinutes(int accessTokenExpireMinutes) {
            this.accessTokenExpireMinutes = accessTokenExpireMinutes;
        }

        public int getRefreshTokenExpireDays() {
            return refreshTokenExpireDays;
        }

        public void setRefreshTokenExpireDays(int refreshTokenExpireDays) {
            this.refreshTokenExpireDays = refreshTokenExpireDays;
        }

        public int getEmailVerificationExpireHours() {
            return emailVerificationExpireHours;
        }

        public void setEmailVerificationExpireHours(int emailVerificationExpireHours) {
            this.emailVerificationExpireHours = emailVerificationExpireHours;
        }
    }

    public static class Cors {
        private List<String> allowedOrigins = new ArrayList<>(List.of("http://localhost:3000", "http://localhost:8080"));
        private boolean allowCredentials = true;
        private List<String> allowedMethods = new ArrayList<>(List.of("GET", "POST", "PUT", "DELETE", "OPTIONS"));
        // X-Request-ID must be listed explicitly: browsers refuse to send a
        // cross-origin header that is not in Access-Control-Allow-Headers.
        private List<String> allowedHeaders = new ArrayList<>(
                List.of("Authorization", "Content-Type", "Accept", "X-Request-ID", "X-Requested-With"));
        // ...and listed here too, otherwise cross-origin JavaScript may send the
        // correlation id but cannot read it back from the response.
        private List<String> exposedHeaders = new ArrayList<>(List.of("X-Request-ID", "X-Requested-With"));

        public List<String> getAllowedOrigins() {
            return allowedOrigins;
        }

        public void setAllowedOrigins(List<String> allowedOrigins) {
            this.allowedOrigins = allowedOrigins;
        }

        public boolean isAllowCredentials() {
            return allowCredentials;
        }

        public void setAllowCredentials(boolean allowCredentials) {
            this.allowCredentials = allowCredentials;
        }

        public List<String> getAllowedMethods() {
            return allowedMethods;
        }

        public void setAllowedMethods(List<String> allowedMethods) {
            this.allowedMethods = allowedMethods;
        }

        public List<String> getAllowedHeaders() {
            return allowedHeaders;
        }

        public void setAllowedHeaders(List<String> allowedHeaders) {
            this.allowedHeaders = allowedHeaders;
        }

        public List<String> getExposedHeaders() {
            return exposedHeaders;
        }

        public void setExposedHeaders(List<String> exposedHeaders) {
            this.exposedHeaders = exposedHeaders;
        }
    }

    public static class RateLimit {
        private int globalRequestsPerMinute = 60;
        private int registrationPerIpPerHour = 2;
        private int loginPerIpPerHour = 10;
        private int loginPerEmailPerHour = 5;
        private int assessmentCreatePerHour = 5;
        private int assessmentAnswerPerHour = 30;
        private int assessmentCompletePerHour = 5;
        /** D-21: brute-force cap on verify-email attempts from one IP (token guessing). */
        private int verifyEmailPerIpPerHour = 20;
        /** D-20: per-user chat cap - each message costs an LLM call, so abuse is expensive. */
        private int chatPerUserPerHour = 30;
        private int trustedProxyCount = 0;

        public int getGlobalRequestsPerMinute() {
            return globalRequestsPerMinute;
        }

        public void setGlobalRequestsPerMinute(int globalRequestsPerMinute) {
            this.globalRequestsPerMinute = globalRequestsPerMinute;
        }

        public int getRegistrationPerIpPerHour() {
            return registrationPerIpPerHour;
        }

        public void setRegistrationPerIpPerHour(int registrationPerIpPerHour) {
            this.registrationPerIpPerHour = registrationPerIpPerHour;
        }

        public int getLoginPerIpPerHour() {
            return loginPerIpPerHour;
        }

        public void setLoginPerIpPerHour(int loginPerIpPerHour) {
            this.loginPerIpPerHour = loginPerIpPerHour;
        }

        public int getLoginPerEmailPerHour() {
            return loginPerEmailPerHour;
        }

        public void setLoginPerEmailPerHour(int loginPerEmailPerHour) {
            this.loginPerEmailPerHour = loginPerEmailPerHour;
        }

        public int getAssessmentCreatePerHour() {
            return assessmentCreatePerHour;
        }

        public void setAssessmentCreatePerHour(int assessmentCreatePerHour) {
            this.assessmentCreatePerHour = assessmentCreatePerHour;
        }

        public int getAssessmentAnswerPerHour() {
            return assessmentAnswerPerHour;
        }

        public void setAssessmentAnswerPerHour(int assessmentAnswerPerHour) {
            this.assessmentAnswerPerHour = assessmentAnswerPerHour;
        }

        public int getAssessmentCompletePerHour() {
            return assessmentCompletePerHour;
        }

        public void setAssessmentCompletePerHour(int assessmentCompletePerHour) {
            this.assessmentCompletePerHour = assessmentCompletePerHour;
        }

        public int getVerifyEmailPerIpPerHour() {
            return verifyEmailPerIpPerHour;
        }

        public void setVerifyEmailPerIpPerHour(int verifyEmailPerIpPerHour) {
            this.verifyEmailPerIpPerHour = verifyEmailPerIpPerHour;
        }

        public int getChatPerUserPerHour() {
            return chatPerUserPerHour;
        }

        public void setChatPerUserPerHour(int chatPerUserPerHour) {
            this.chatPerUserPerHour = chatPerUserPerHour;
        }

        public int getTrustedProxyCount() {
            return trustedProxyCount;
        }

        public void setTrustedProxyCount(int trustedProxyCount) {
            this.trustedProxyCount = trustedProxyCount;
        }
    }

    public static class Cache {
        private String namespace = "vitaledge";
        private int productsTtlSeconds = 300;
        private int productDetailTtlSeconds = 600;

        public String getNamespace() {
            return namespace;
        }

        public void setNamespace(String namespace) {
            this.namespace = namespace;
        }

        public int getProductsTtlSeconds() {
            return productsTtlSeconds;
        }

        public void setProductsTtlSeconds(int productsTtlSeconds) {
            this.productsTtlSeconds = productsTtlSeconds;
        }

        public int getProductDetailTtlSeconds() {
            return productDetailTtlSeconds;
        }

        public void setProductDetailTtlSeconds(int productDetailTtlSeconds) {
            this.productDetailTtlSeconds = productDetailTtlSeconds;
        }
    }

    /** D-21: outbound email (SMTP delivery of email-verification links). */
    public static class Mail {
        /** From-address on outgoing mail. */
        private String from = "VitalEdge <no-reply@vitaledge.local>";
        /** Public base URL of the frontend verify page; the raw token is appended as ?token=. */
        private String verifyBaseUrl = "http://localhost:3000/verify";

        public String getFrom() {
            return from;
        }

        public void setFrom(String from) {
            this.from = from;
        }

        public String getVerifyBaseUrl() {
            return verifyBaseUrl;
        }

        public void setVerifyBaseUrl(String verifyBaseUrl) {
            this.verifyBaseUrl = verifyBaseUrl;
        }
    }

    public boolean isDebug() {
        return Boolean.parseBoolean(System.getenv().getOrDefault("DEBUG", "false"));
    }

    public Security getSecurity() {
        return security;
    }

    public Cors getCors() {
        return cors;
    }

    public RateLimit getRateLimit() {
        return rateLimit;
    }

    public Cache getCache() {
        return cache;
    }

    public Llm getLlm() {
        return llm;
    }

    public Mail getMail() {
        return mail;
    }
}