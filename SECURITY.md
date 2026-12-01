# Security Policy

This document describes the security model of the VitalEdge API **as implemented in this
repository**. It is derived from the source code, not from the original FastAPI project.

## Reporting a Vulnerability

Report privately to the repository owner (GitHub Security Advisory preferred). Do not open a
public issue for exploitable defects. Expect an acknowledgement within 3 business days.

---

## Authentication

Implemented in `com.vitaledge.security.JwtService` and `com.vitaledge.service.AuthService`.

| Aspect | Implementation |
|---|---|
| Password storage | BCrypt (`BCryptPasswordEncoder`) |
| Password strength | Minimum length enforced by bean validation on the request DTO |
| Token format | Signed JWT (jjwt 0.12.x, HMAC) |
| Signing key | `SECRET_KEY` env var; startup **fails** if it is missing or shorter than 32 characters (`JwtService#init`) |
| Token types | `access`, `refresh`, `email_verify` — the `type` claim is checked on every decode; a refresh token is rejected where an access token is expected and vice versa |
| Access TTL | `ACCESS_TOKEN_EXPIRE_MINUTES` (default 15) |
| Refresh TTL | `REFRESH_TOKEN_EXPIRE_DAYS` (default 7) |
| Refresh rotation | `POST /api/v1/auth/refresh` revokes the presented token and issues a replacement (`RefreshToken#revokeAndReplace`) |
| Logout | Revokes the refresh token and adds the access token **hash** to a Redis blacklist (`TokenBlacklistService`) with a TTL bounded by the token's remaining lifetime |
| Blacklist enforcement | `JwtAuthenticationFilter` rejects any blacklisted access token before it reaches the application |
| Email verification | `POST /api/v1/auth/register` issues a short-lived `email_verify` token; accounts are unusable until verified |

## Authorization

- Stateless JWT bearer authentication (no HTTP sessions).
- Role-based: `CONSUMER` (default) and `ADMIN`, enforced with `@EnableMethodSecurity` /
  `@PreAuthorize` and by the URL rules in `SecurityConfig`.
- `/api/v1/admin/**` requires `ROLE_ADMIN`; all other non-public endpoints require authentication.

## Rate limiting

Sliding-window limiter backed by Redis (`RateLimitService`, `LettuceRedisClient`).

| Scope | Behaviour on Redis failure |
|---|---|
| Global per-IP (filter) | **Fail open** — traffic continues |
| `register`, `login` (per IP and per email), `assessment:*` | **Fail closed** — the request is rejected rather than unlimited |

Client IP is taken from `X-Forwarded-For` only when the number of trusted proxies
(`TRUSTED_PROXY_COUNT`, default `0`) is configured; otherwise the socket address is used, so a
client cannot spoof its way past the limiter.

## Transport and browser hardening

- `SecurityHeadersFilter` sets `X-Content-Type-Options: nosniff`, `X-Frame-Options: DENY`,
  `Referrer-Policy: no-referrer` and `Cache-Control: no-store` on every response.
- CORS is restricted to `CORS_ORIGINS` (default `http://localhost:3000,http://localhost:8080`)
  with explicit methods and headers, and `allowCredentials = true`.
- CSRF is disabled because the API is stateless and bearer-token authenticated.

## Error handling and information disclosure

All errors are returned in the standardized envelope
`{"error":{"code":"...","message":"...","details":[...]}}` by `GlobalExceptionHandler`.
Unrecognised paths, unsupported methods and unsupported content types return 404 / 405 / 415
respectively; unexpected failures return a generic 500 message with **no** stack trace or
internal detail in the response body (the stack trace is written to the server log only).

## Secrets and configuration

- No secret is hard-coded. `SECRET_KEY`, `POSTGRES_PASSWORD`, `DB_PASSWORD` are supplied via
  environment variables; `.env` is git-ignored and `.env.example` contains placeholders only.
- `docker compose` **refuses to start** if `POSTGRES_PASSWORD` or `SECRET_KEY` is unset, so a
  deployment cannot silently fall back to a default credential.
- Database and Redis are reachable only on the Compose network; only the API (8080) and web
  app (3000) publish ports.

## Data protection

- Refresh tokens are stored **hashed**, not in clear text.
- Access tokens are blacklisted by SHA-256 hash.
- Audit records are written through `AuditLogFilter` / `AuditLogService`.
- The database schema stores only the fields required for recommendations; the AI
  configuration is versioned in `ai_configurations`.

## Dependency and supply-chain policy

- **Dependabot** (`.github/dependabot.yml`) checks Maven, npm, GitHub Actions and Docker weekly.
- **CI** (`.github/workflows/ci.yml`) runs the backend test suite, the frontend lint/build, a
  production-only `npm audit --audit-level=high`, both Docker builds and a Gitleaks secret scan.
- Frontend production dependencies currently have **0 critical** advisories. Remaining high
  advisories are in the dev-only toolchain and are tracked in
  `docs/engineering/DEFECT_REGISTER.md`.

## Known limitations

Tracked as open defects in `docs/engineering/DEFECT_REGISTER.md`; do not treat this list as
exhaustive. Highlights as of milestone M1:

- `/actuator/**` is authenticated via the catch-all rule rather than an explicit allow-list.
- The configured `vitaledge.security.algorithm` / `JWT_ALGORITHM` property is currently
  **not applied** — the signing algorithm is chosen by jjwt from the key size.
- No HTTPS termination is configured in Compose; TLS is expected from an external ingress.
