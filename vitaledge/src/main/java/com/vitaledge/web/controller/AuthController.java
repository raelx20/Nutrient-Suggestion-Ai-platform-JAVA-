package com.vitaledge.web.controller;

import com.vitaledge.common.exception.UnauthorizedException;
import com.vitaledge.config.ApplicationProperties;
import com.vitaledge.domain.user.User;
import com.vitaledge.security.SecurityUtils;
import com.vitaledge.service.AuthService;
import com.vitaledge.web.dto.auth.LoginRequest;
import com.vitaledge.web.dto.auth.RefreshTokenRequest;
import com.vitaledge.web.dto.auth.RegisterRequest;
import com.vitaledge.web.dto.auth.TokenResponse;
import com.vitaledge.web.dto.auth.UserResponse;
import com.vitaledge.web.dto.auth.VerifyEmailRequest;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import java.time.Duration;
import java.util.Map;
import java.util.UUID;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseCookie;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.CookieValue;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1/auth")
public class AuthController {

    private final AuthService authService;
    private final ApplicationProperties properties;

    public AuthController(AuthService authService, ApplicationProperties properties) {
        this.authService = authService;
        this.properties = properties;
    }

    /**
     * D-21: the response no longer contains the verification token - it is only
     * delivered by email. The body still echoes the user so the frontend can
     * show "check your email" with the address.
     */
    @PostMapping("/register")
    public ResponseEntity<Map<String, Object>> register(@Valid @RequestBody RegisterRequest request,
                                                        HttpServletRequest http) {
        User user = authService.register(request, clientIp(http));
        return ResponseEntity.status(HttpStatus.CREATED).body(Map.of(
                "user", UserResponse.from(user),
                "message", "Verification email sent. Please check your inbox."));
    }

    @PostMapping("/verify-email")
    public ResponseEntity<Map<String, String>> verifyEmail(@Valid @RequestBody VerifyEmailRequest request,
                                                           HttpServletRequest http) {
        authService.verifyEmail(request.token(), clientIp(http));
        return ResponseEntity.ok(Map.of("message", "Email verified successfully."));
    }

    /**
     * D-40: the refresh token is ALSO delivered as an {@code httpOnly} cookie, so a
     * browser never has to hold it in JS-visible storage (the body copy remains for
     * non-browser API clients and the existing test suite).
     */
    @PostMapping("/login")
    public ResponseEntity<TokenResponse> login(@Valid @RequestBody LoginRequest request,
                                               HttpServletRequest http) {
        TokenResponse tokens = authService.login(request, clientIp(http));
        return ResponseEntity.ok()
                .header(HttpHeaders.SET_COOKIE, refreshCookie(tokens.refreshToken()).toString())
                .body(tokens);
    }

    /**
     * D-40: accepts the refresh token from the request body (API clients) OR from the
     * {@code httpOnly} cookie (browsers - body is empty). Rotation issues a fresh cookie.
     */
    @PostMapping("/refresh")
    public ResponseEntity<TokenResponse> refresh(
            @Valid @RequestBody(required = false) RefreshTokenRequest request,
            @CookieValue(name = "${vitaledge.security.cookie-name:vitaledge_rt}", required = false)
            String cookieToken,
            HttpServletRequest http) {
        String raw = request != null && request.refreshToken() != null && !request.refreshToken().isBlank()
                ? request.refreshToken()
                : cookieToken;
        if (raw == null || raw.isBlank()) {
            throw new UnauthorizedException("No refresh token provided.");
        }
        TokenResponse tokens = authService.refresh(raw, clientIp(http));
        return ResponseEntity.ok()
                .header(HttpHeaders.SET_COOKIE, refreshCookie(tokens.refreshToken()).toString())
                .body(tokens);
    }

    /** D-40: clears the refresh cookie; a body-supplied token is still honoured. */
    @PostMapping("/logout")
    public ResponseEntity<Map<String, String>> logout(
            @RequestBody(required = false) RefreshTokenRequest request,
            @CookieValue(name = "${vitaledge.security.cookie-name:vitaledge_rt}", required = false)
            String cookieToken,
            HttpServletRequest http) {
        UUID userId = SecurityUtils.currentUserId();
        String accessToken = bearerToken(http);
        String refreshToken = request != null && request.refreshToken() != null
                && !request.refreshToken().isBlank() ? request.refreshToken() : cookieToken;
        authService.logout(accessToken, refreshToken, userId);
        return ResponseEntity.ok()
                .header(HttpHeaders.SET_COOKIE, clearRefreshCookie().toString())
                .body(Map.of("message", "Logged out successfully."));
    }

    private ResponseCookie refreshCookie(String rawRefreshToken) {
        ApplicationProperties.Security security = properties.getSecurity();
        return ResponseCookie.from(security.getCookieName(), rawRefreshToken)
                .httpOnly(true)
                .secure(security.isCookieSecure())
                // SameSite=Lax is safe here: the browser calls the API same-origin
                // (Next.js rewrites proxy /api/* to the backend).
                .sameSite("Lax")
                .path(security.getCookiePath())
                .maxAge(Duration.ofDays(security.getRefreshTokenExpireDays()))
                .build();
    }

    private ResponseCookie clearRefreshCookie() {
        ApplicationProperties.Security security = properties.getSecurity();
        return ResponseCookie.from(security.getCookieName(), "")
                .httpOnly(true)
                .secure(security.isCookieSecure())
                .sameSite("Lax")
                .path(security.getCookiePath())
                .maxAge(0)
                .build();
    }

    @GetMapping("/me")
    public ResponseEntity<UserResponse> me() {
        return ResponseEntity.ok(authService.me(SecurityUtils.currentUserId()));
    }

    /** C4: revoke all refresh token families for the current user (sign-out everywhere). */
    @PostMapping("/revoke-all")
    public ResponseEntity<Map<String, String>> revokeAll() {
        authService.revokeAll(SecurityUtils.currentUserId());
        return ResponseEntity.ok(Map.of("message", "All sessions revoked."));
    }

    private String bearerToken(HttpServletRequest request) {
        String header = request.getHeader("Authorization");
        if (header == null || !header.startsWith("Bearer ")) {
            throw new UnauthorizedException("Not authenticated.");
        }
        return header.substring(7).trim();
    }

    private String clientIp(HttpServletRequest request) {
        return request.getRemoteAddr();
    }
}