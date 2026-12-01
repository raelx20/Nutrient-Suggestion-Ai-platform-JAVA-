package com.vitaledge.security;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.vitaledge.config.ApplicationProperties;
import java.nio.charset.StandardCharsets;
import java.util.Base64;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

class JwtServiceTest {

    private JwtService jwtService;

    @BeforeEach
    void setUp() {
        ApplicationProperties props = new ApplicationProperties();
        props.getSecurity().setSecretKey("unit-test-secret-key-0123456789abcdef01234567");
        props.getSecurity().setAccessTokenExpireMinutes(15);
        jwtService = new JwtService(props);
        jwtService.init();
    }

    @Test
    void createsAndDecodesAccessToken() {
        String token = jwtService.createAccessToken("user-123", List.of("CONSUMER"));
        Map<String, Object> claims = jwtService.decodeAccessToken(token);
        assertNotNull(claims);
        assertEquals("user-123", claims.get("sub"));
        assertEquals(List.of("CONSUMER"), claims.get("roles"));
        assertEquals(JwtService.TYPE_ACCESS, claims.get("type"));
    }

    @Test
    void rejectsWrongTokenType() {
        String refresh = jwtService.createRefreshToken("user-123");
        assertNull(jwtService.decodeAccessToken(refresh));
        assertNotNull(jwtService.decodeRefreshToken(refresh));
    }

    @Test
    void rejectsTamperedToken() {
        String token = jwtService.createAccessToken("user-123", List.of("CONSUMER"));
        String tampered = token.substring(0, token.length() - 4) + "AAAA";
        assertNull(jwtService.decodeAccessToken(tampered));
    }

    @Test
    void rejectsExpiredToken() throws InterruptedException {
        String token = jwtService.createAccessToken("user-123", List.of("CONSUMER"), 1);
        Thread.sleep(1500);
        assertNull(jwtService.decodeAccessToken(token));
    }

    @Test
    void hashTokenIsDeterministic() {
        String hash1 = JwtService.hashToken("abc-token");
        String hash2 = JwtService.hashToken("abc-token");
        assertEquals(hash1, hash2);
        assertTrue(hash1.length() == 64);
    }

    // --- D-30: JWT_ALGORITHM / vitaledge.security.algorithm is applied, not merely read ---

    @Test
    void mintedTokensCarryTheConfiguredAlgorithmHeader() {
        String hs384 = serviceFor("HS384", SECRET_64).createAccessToken("user-123", List.of("CONSUMER"));
        String hs512 = serviceFor("HS512", SECRET_64).createAccessToken("user-123", List.of("CONSUMER"));

        assertTrue(rawHeader(hs384).contains("\"alg\":\"HS384\""),
                "token minted with algorithm=HS384 must declare alg=HS384, header was: " + rawHeader(hs384));
        assertTrue(rawHeader(hs512).contains("\"alg\":\"HS512\""),
                "token minted with algorithm=HS512 must declare alg=HS512, header was: " + rawHeader(hs512));
    }

    @Test
    void configuredAlgorithmStillRoundTrips() {
        for (String algorithm : new String[] {"HS256", "HS384", "HS512"}) {
            JwtService service = serviceFor(algorithm, SECRET_64);
            String token = service.createAccessToken("user-123", List.of("CONSUMER"));
            Map<String, Object> claims = service.decodeAccessToken(token);
            assertNotNull(claims, algorithm + " token must decode under its own configuration");
            assertEquals("user-123", claims.get("sub"));
        }
    }

    @Test
    void rejectsTokenSignedUnderADifferentConfiguredAlgorithm() {
        // Same secret on both sides: only the configured algorithm differs. Before D-30
        // was fixed the algorithm config was ignored, so both tokens decoded anywhere.
        String mintedUnderHs256 = serviceFor("HS256", SECRET_64).createAccessToken("user-123", List.of("CONSUMER"));
        String mintedUnderHs512 = serviceFor("HS512", SECRET_64).createAccessToken("user-123", List.of("CONSUMER"));

        JwtService configuredHs256 = serviceFor("HS256", SECRET_64);
        JwtService configuredHs512 = serviceFor("HS512", SECRET_64);

        assertNull(configuredHs256.decodeAccessToken(mintedUnderHs512),
                "an HS512 token must be rejected when only HS256 is configured");
        assertNull(configuredHs512.decodeAccessToken(mintedUnderHs256),
                "an HS256 token must be rejected when only HS512 is configured");

        // control: correctly configured services still accept their own tokens
        assertNotNull(configuredHs256.decodeAccessToken(mintedUnderHs256));
        assertNotNull(configuredHs512.decodeAccessToken(mintedUnderHs512));
    }

    @Test
    void unsupportedAlgorithmFailsStartupInsteadOfBeingIgnored() {
        IllegalStateException ex = assertThrows(IllegalStateException.class,
                () -> serviceFor("RS256", SECRET_64));
        assertTrue(ex.getMessage().contains("HS256, HS384, HS512"),
                "error must name the supported algorithms, was: " + ex.getMessage());
    }

    @Test
    void keyTooShortForConfiguredAlgorithmFailsStartup() {
        // 42 bytes satisfies HS256 (>=32) but not HS512 (>=64).
        assertNotNull(serviceFor("HS256", SECRET_42));

        IllegalStateException ex = assertThrows(IllegalStateException.class,
                () -> serviceFor("HS512", SECRET_42));
        assertTrue(ex.getMessage().contains("HS512"),
                "error must name the configured algorithm, was: " + ex.getMessage());
        assertTrue(ex.getMessage().contains("64 bytes"),
                "error must state the required key length, was: " + ex.getMessage());
    }

    @Test
    void missingSecretFailsStartup() {
        assertThrows(IllegalStateException.class, () -> serviceFor("HS256", ""));
    }

    /** 64 bytes: valid for HS256 (32), HS384 (48) and HS512 (64). */
    private static final String SECRET_64 =
            "0123456789abcdef0123456789abcdef0123456789abcdef0123456789abcdef";

    /** 42 bytes: valid for HS256 only. */
    private static final String SECRET_42 = "0123456789abcdef0123456789abcdef0123456789";

    private static JwtService serviceFor(String algorithm, String secret) {
        ApplicationProperties props = new ApplicationProperties();
        props.getSecurity().setSecretKey(secret);
        props.getSecurity().setAlgorithm(algorithm);
        JwtService service = new JwtService(props);
        service.init();
        return service;
    }

    /** Returns the decoded JWS header JSON of a compact token. */
    private static String rawHeader(String jwt) {
        String encoded = jwt.split("\\.", 2)[0];
        return new String(Base64.getUrlDecoder().decode(encoded), StandardCharsets.UTF_8);
    }
}