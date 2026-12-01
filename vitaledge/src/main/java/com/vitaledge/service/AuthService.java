package com.vitaledge.service;

import com.vitaledge.common.exception.ApiException;
import com.vitaledge.common.exception.ForbiddenException;
import com.vitaledge.common.exception.UnauthorizedException;
import com.vitaledge.common.util.EmailNormalizer;
import com.vitaledge.config.ApplicationProperties;
import com.vitaledge.domain.user.RefreshToken;
import com.vitaledge.domain.user.Role;
import com.vitaledge.domain.user.User;
import com.vitaledge.repository.RefreshTokenRepository;
import com.vitaledge.repository.RoleRepository;
import com.vitaledge.repository.UserRepository;
import com.vitaledge.security.JwtService;
import com.vitaledge.web.dto.auth.LoginRequest;
import com.vitaledge.web.dto.auth.RegisterRequest;
import com.vitaledge.web.dto.auth.TokenResponse;
import com.vitaledge.web.dto.auth.UserResponse;
import java.security.SecureRandom;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.Base64;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Authentication and registration. Ports the source project's {@code auth_service.py}
 * and the {@code /api/v1/auth} router: email normalization, BCrypt hashing, JWT
 * access + rotating refresh tokens, rate limiting, email verification and logout blacklist.
 */
@SuppressWarnings("null")
@Service
public class AuthService {

    private static final String ROLE_CONSUMER = "CONSUMER";
    private static final SecureRandom SECURE_RANDOM = new SecureRandom();

    private final UserRepository userRepository;
    private final RoleRepository roleRepository;
    private final RefreshTokenRepository refreshTokenRepository;
    private final PasswordEncoder passwordEncoder;
    private final JwtService jwtService;
    private final TokenBlacklistService blacklistService;
    private final RateLimitService rateLimitService;
    private final AuditLogService auditLogService;
    private final ApplicationProperties properties;
    private final EmailSender emailSender;

    public AuthService(UserRepository userRepository, RoleRepository roleRepository,
                       RefreshTokenRepository refreshTokenRepository, PasswordEncoder passwordEncoder,
                       JwtService jwtService, TokenBlacklistService blacklistService,
                       RateLimitService rateLimitService, AuditLogService auditLogService,
                       ApplicationProperties properties, EmailSender emailSender) {
        this.userRepository = userRepository;
        this.roleRepository = roleRepository;
        this.refreshTokenRepository = refreshTokenRepository;
        this.passwordEncoder = passwordEncoder;
        this.jwtService = jwtService;
        this.blacklistService = blacklistService;
        this.rateLimitService = rateLimitService;
        this.auditLogService = auditLogService;
        this.properties = properties;
        this.emailSender = emailSender;
    }

    /**
     * D-21: registration no longer returns the verification token. A 32-byte
     * random token is generated, only its SHA-256 hash is persisted (V8), and the
     * raw token is delivered by email. If SMTP delivery fails the whole
     * registration rolls back (502 EMAIL_DELIVERY_FAILED) - an account that can
     * never receive its verification link must not exist.
     */
    @Transactional
    public User register(RegisterRequest request, String ip) {
        String email = EmailNormalizer.normalize(request.email());

        int limit = properties.getRateLimit().getRegistrationPerIpPerHour();
        rateLimitService.check("register", ip, limit, 3600);

        if (userRepository.existsByEmail(email)) {
            throw new ApiException(HttpStatus.CONFLICT, "EMAIL_ALREADY_REGISTERED",
                    "An account with this email already exists.");
        }

        Role consumerRole = roleRepository.findByName(ROLE_CONSUMER)
                .orElseThrow(() -> new IllegalStateException("CONSUMER role is not seeded"));

        User user = new User(email, passwordEncoder.encode(request.password()), request.fullName());
        user.addRole(consumerRole);

        String rawToken = generateVerificationToken();
        user.setVerificationTokenHash(JwtService.hashToken(rawToken));
        user.setVerificationTokenExpiresAt(LocalDateTime.now(ZoneOffset.UTC)
                .plusHours(properties.getSecurity().getEmailVerificationExpireHours()));
        userRepository.save(user);

        // D-09b: Do not store email (PII) in audit log metadata; userId is recorded separately
        auditLogService.record("auth.register", "user", user.getId(),
                Map.of(), ip, "Registration", user.getId());

        sendVerificationEmail(user, rawToken);
        return user;
    }

    /**
     * D-21: single-use token verification. The user is looked up by the stored
     * hash (never by a client-supplied id), the expiry is enforced, and the hash
     * is cleared on success so the same link can never be replayed. Attempts are
     * rate-limited per IP to blunt token guessing.
     */
    @Transactional
    public void verifyEmail(String token, String ip) {
        rateLimitService.check("verify-email", ip,
                properties.getRateLimit().getVerifyEmailPerIpPerHour(), 3600);

        if (token == null || token.isBlank()) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "INVALID_VERIFICATION_TOKEN",
                    "The email verification token is invalid or has expired.");
        }
        User user = userRepository.findByVerificationTokenHash(JwtService.hashToken(token))
                .orElseThrow(() -> new ApiException(HttpStatus.BAD_REQUEST, "INVALID_VERIFICATION_TOKEN",
                        "The email verification token is invalid or has expired."));

        LocalDateTime expiresAt = user.getVerificationTokenExpiresAt();
        if (expiresAt == null || !expiresAt.isAfter(LocalDateTime.now(ZoneOffset.UTC))) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "INVALID_VERIFICATION_TOKEN",
                    "The email verification token is invalid or has expired.");
        }

        user.markVerified();
        user.setVerificationTokenHash(null);
        user.setVerificationTokenExpiresAt(null);
        userRepository.save(user);

        // D-09b: Do not store email (PII) in audit log metadata; userId is recorded separately
        auditLogService.record("auth.verify_email", "user", user.getId(),
                Map.of(), ip, "Email verification", user.getId());
    }

    private static String generateVerificationToken() {
        byte[] bytes = new byte[32];
        SECURE_RANDOM.nextBytes(bytes);
        return Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
    }

    private void sendVerificationEmail(User user, String rawToken) {
        String link = properties.getMail().getVerifyBaseUrl()
                + (properties.getMail().getVerifyBaseUrl().contains("?") ? "&" : "?")
                + "token=" + rawToken;
        String body = """
                Hello %s,

                Please verify your VitalEdge email address by opening the link below:

                %s

                The link expires in %d hour(s) and can be used once. If you did not
                create this account, you can safely ignore this email.
                """.formatted(
                user.getFullName() == null ? "" : user.getFullName(),
                link,
                properties.getSecurity().getEmailVerificationExpireHours());
        // Throws 502 EMAIL_DELIVERY_FAILED on transport failure -> the surrounding
        // transaction rolls back and no unverifiable account is left behind.
        emailSender.send(user.getEmail(), "Verify your VitalEdge email", body);
    }

    @Transactional
    public TokenResponse login(LoginRequest request, String ip) {
        String email = EmailNormalizer.normalize(request.email());

        rateLimitService.check("login:ip", ip, properties.getRateLimit().getLoginPerIpPerHour(), 3600);
        rateLimitService.check("login:email", email, properties.getRateLimit().getLoginPerEmailPerHour(), 3600);

        User user = userRepository.findByEmail(email)
                .orElseThrow(() -> new UnauthorizedException("Invalid email or password."));

        if (user.isLocked()) {
            throw new ForbiddenException("Account is locked. Please contact support.");
        }
        if (!passwordEncoder.matches(request.password(), user.getPasswordHash())) {
            throw new UnauthorizedException("Invalid email or password.");
        }
        if (!user.isVerified()) {
            throw new UnauthorizedException("Email not verified. Please verify your email first.");
        }

        user.setLastLoginAt(LocalDateTime.now(ZoneOffset.UTC));
        user.setLastLoginIp(ip);
        userRepository.save(user);

        // D-09b: Do not store email (PII) in audit log metadata; userId is recorded separately
        auditLogService.record("auth.login", "user", user.getId(),
                Map.of(), ip, "Login", user.getId());

        return issueTokenPair(user);
    }

    /**
     * D-06: rotation-reuse detection. The method is marked
     * {@code noRollbackFor = UnauthorizedException} because the family revocation
     * written just before the 401 is thrown MUST be committed - otherwise the
     * rollback would hand the stolen family back to the attacker.
     */
    @Transactional(noRollbackFor = UnauthorizedException.class)
    public TokenResponse refresh(String rawRefreshToken, String ip) {
        Map<String, Object> claims = jwtService.decodeRefreshToken(rawRefreshToken);
        if (claims == null || claims.get("sub") == null) {
            throw new UnauthorizedException("Invalid or expired refresh token.");
        }
        String tokenHash = JwtService.hashToken(rawRefreshToken);
        RefreshToken stored = refreshTokenRepository.findByTokenHash(tokenHash)
                .orElseThrow(() -> new UnauthorizedException("Refresh token has been revoked."));

        if (!stored.isActive()) {
            if (stored.getReplacedBy() != null) {
                // D-06: a token that was already exchanged is being replayed - the token
                // family may be compromised. Revoke every descendant so neither the thief
                // nor the legitimate session can continue; a fresh login is required.
                refreshTokenRepository.findByFamilyId(stored.getFamilyId()).forEach(t -> {
                    t.revoke();
                    refreshTokenRepository.save(t);
                });
                auditLogService.record("auth.refresh.reuse", "user", stored.getUser().getId(),
                        Map.of("familyId", stored.getFamilyId().toString()), ip, "rotation-reuse",
                        stored.getUser().getId());
                throw new UnauthorizedException(
                        "Refresh token reuse detected. This session has been revoked; please log in again.");
            }
            throw new UnauthorizedException("Refresh token has been revoked or expired.");
        }
        UUID userId = stored.getUser().getId();
        User user = userRepository.findById(userId)
                .orElseThrow(() -> new UnauthorizedException("User not found."));
        if (!user.isActive() || user.isLocked()) {
            throw new ForbiddenException("Account is not active.");
        }

        return rotateRefreshToken(stored, user);
    }

    private TokenResponse rotateRefreshToken(RefreshToken oldToken, User user) {
        String newRefreshJwt = jwtService.createRefreshToken(user.getId().toString());
        LocalDateTime expiresAt = LocalDateTime.now(ZoneOffset.UTC)
                .plusDays(properties.getSecurity().getRefreshTokenExpireDays());
        RefreshToken newToken = new RefreshToken(user, JwtService.hashToken(newRefreshJwt),
                oldToken.getFamilyId(), expiresAt);
        refreshTokenRepository.save(newToken);

        oldToken.revokeAndReplace(newToken.getId());
        refreshTokenRepository.save(oldToken);

        return buildTokenResponse(user, newRefreshJwt);
    }

    @Transactional
    public void logout(String rawAccessToken, String rawRefreshToken, UUID userId) {
        if (rawAccessToken != null && !rawAccessToken.isBlank()) {
            String hash = JwtService.hashToken(rawAccessToken);
            long ttl = accessTokenRemainingSeconds(rawAccessToken);
            if (ttl > 0) {
                blacklistService.blacklist(hash, ttl);
            }
        }
        if (rawRefreshToken != null && !rawRefreshToken.isBlank()) {
            refreshTokenRepository.findByTokenHash(JwtService.hashToken(rawRefreshToken))
                    .ifPresent(stored -> {
                        refreshTokenRepository.findByFamilyId(stored.getFamilyId())
                                .forEach(t -> {
                                    t.revoke();
                                    refreshTokenRepository.save(t);
                                });
                    });
        }
        auditLogService.record("auth.logout", "user", userId, Map.of(), null, null, userId);
    }

    private long accessTokenRemainingSeconds(String token) {
        Map<String, Object> claims = jwtService.decodeAccessToken(token);
        if (claims == null || claims.get("exp") == null) {
            return 0;
        }
        long exp = Long.parseLong(claims.get("exp").toString());
        return Math.max(0, exp - (System.currentTimeMillis() / 1000));
    }

    private TokenResponse issueTokenPair(User user) {
        String refreshToken = jwtService.createRefreshToken(user.getId().toString());
        return issueTokens(user, refreshToken);
    }

    private TokenResponse issueTokens(User user, String refreshToken) {
        UUID familyId = UUID.randomUUID();
        LocalDateTime expiresAt = LocalDateTime.now(ZoneOffset.UTC)
                .plusDays(properties.getSecurity().getRefreshTokenExpireDays());
        refreshTokenRepository.save(new RefreshToken(user, JwtService.hashToken(refreshToken), familyId, expiresAt));
        return buildTokenResponse(user, refreshToken);
    }

    private TokenResponse buildTokenResponse(User user, String refreshJwt) {
        List<String> roles = user.getRoles().stream()
                .map(Role::getName)
                .filter(java.util.Objects::nonNull)
                .toList();
        String accessToken = jwtService.createAccessToken(user.getId().toString(), roles);
        return new TokenResponse(
                accessToken,
                refreshJwt,
                "Bearer",
                properties.getSecurity().getAccessTokenExpireMinutes() * 60,
                UserResponse.from(user));
    }

    public UserResponse me(UUID userId) {
        User user = userRepository.findWithRolesById(userId)
                .orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "USER_NOT_FOUND", "User not found."));
        return UserResponse.from(user);
    }

    /**
     * Revoke all refresh token families for the user ("revoke-all" / sign-out
     * everywhere). Called when a client detects it is below X-Minimum-Client-Version
     * or when a user wants to invalidate all sessions.
     */
    @Transactional
    public void revokeAll(UUID userId) {
        refreshTokenRepository.findAllByUserId(userId).forEach(RefreshToken::revoke);
        auditLogService.record("auth.revoke_all", "user", userId, Map.of(), null, "revoke-all", userId);
    }
}