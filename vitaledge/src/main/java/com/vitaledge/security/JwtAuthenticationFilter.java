package com.vitaledge.security;

import com.vitaledge.repository.UserRepository;
import com.vitaledge.service.TokenBlacklistService;
import com.vitaledge.web.filter.AuditLogFilter;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.web.authentication.WebAuthenticationDetailsSource;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

/**
 * Validates the {@code Authorization: Bearer <access token>} header on every request.
 * Explicitly rejects blacklisted (logged-out) tokens and wrong-type tokens.
 *
 * <p>Principal cache: two-tier design to bound staleness after role/permission changes.
 *
 * Tier 1 (L1): {@code principalVersion:{userId}} → version (30-second TTL).
 * Tier 2 (L2): {@code principal:{userId}:{version}} → UserPrincipal (5-minute TTL).
 *
 * On each request, the filter checks L1 for the current version, then L2 for the
 * principal. On a cache miss, it queries the database (which returns the current
 * version) and populates both tiers. When a user's roles or permissions change,
 * the version is incremented in the database and L1 is evicted, causing the next
 * request to re-read the version from DB and rebuild L2.
 *
 * <p>This bounds staleness to the L1 TTL (30 seconds) after a role change, rather
 * than the full 5-minute principal cache TTL.</p>
 */
@Component
public class JwtAuthenticationFilter extends OncePerRequestFilter {

    private static final String BEARER_PREFIX = "Bearer ";

    // L2 principal cache: 5-minute TTL
    private static final long PRINCIPAL_CACHE_TTL_MS = 5 * 60 * 1000;
    // L1 version cache: 30-second TTL (bounds staleness after role changes)
    private static final long VERSION_CACHE_TTL_MS = 30 * 1000;

    /**
     * Hard cap per cache. Entries are also TTL-expired on read, but a long-lived
     * process with many distinct users would otherwise retain one stale entry per
     * user ever seen (the maps never shrink on their own). When a map exceeds this
     * size a purge of expired entries runs; if it is still over the cap the whole
     * map is dropped — these are pure caches, so a miss costs one DB round-trip.
     */
    private static final int MAX_CACHE_ENTRIES = 10_000;

    private final Map<UUID, UserPrincipal> principalCache = new ConcurrentHashMap<>();
    private final Map<UUID, Long> principalCacheTime = new ConcurrentHashMap<>();
    private final Map<UUID, Integer> versionCache = new ConcurrentHashMap<>();
    private final Map<UUID, Long> versionCacheTime = new ConcurrentHashMap<>();

    private final JwtService jwtService;
    private final TokenBlacklistService blacklistService;
    private final UserRepository userRepository;

    public JwtAuthenticationFilter(JwtService jwtService, TokenBlacklistService blacklistService,
                                   UserRepository userRepository) {
        this.jwtService = jwtService;
        this.blacklistService = blacklistService;
        this.userRepository = userRepository;
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response,
                                    FilterChain filterChain) throws ServletException, IOException {
        String header = request.getHeader("Authorization");
        if (header != null && header.startsWith(BEARER_PREFIX) && !header.isBlank()) {
            String token = header.substring(BEARER_PREFIX.length()).trim();
            String tokenHash = JwtService.hashToken(token);
            if (!blacklistService.isBlacklisted(tokenHash)) {
                Map<String, Object> claims = jwtService.decodeAccessToken(token);
                if (claims != null && claims.get("sub") != null) {
                    authenticate(request, claims.get("sub").toString());
                }
            }
        }
        filterChain.doFilter(request, response);
    }

    private void authenticate(HttpServletRequest request, String subject) {
        try {
            UUID userId = UUID.fromString(subject);

            // Tier 1: read current version from cache (30-second TTL bounds staleness)
            Integer cachedVersion = getCachedVersion(userId);

            // Tier 2: check principal cache with version in key
            UserPrincipal principal = getCachedPrincipal(userId, cachedVersion);
            if (principal != null) {
                authenticate(request, principal);
                return;
            }

            // Cache miss: query database (returns current version)
            userRepository.findWithRolesAndPermissionsById(userId).ifPresent(user -> {
                if (user.isActive()) {
                    Integer dbVersion = user.getVersion();
                    if (dbVersion == null) {
                        dbVersion = 1;
                    }
                    UserPrincipal dbPrincipal = UserPrincipal.from(user);
                    cacheVersion(userId, dbVersion);
                    cachePrincipal(userId, dbVersion, dbPrincipal);
                    var authentication = new UsernamePasswordAuthenticationToken(
                            dbPrincipal, null, dbPrincipal.authorities());
                    authentication.setDetails(new WebAuthenticationDetailsSource().buildDetails(request));
                    SecurityContextHolder.getContext().setAuthentication(authentication);
                    request.setAttribute(AuditLogFilter.USER_ID_ATTRIBUTE, userId);
                }
            });
        } catch (IllegalArgumentException e) {
            // Malformed subject: leave unauthenticated
        }
    }

    private void authenticate(HttpServletRequest request, UserPrincipal principal) {
        var auth = new UsernamePasswordAuthenticationToken(
                principal, null, principal.authorities());
        auth.setDetails(new WebAuthenticationDetailsSource().buildDetails(request));
        SecurityContextHolder.getContext().setAuthentication(auth);
    }

    private boolean userIsActive(UUID userId, UserPrincipal principal) {
        // If the cached principal is from an older version, it may be stale.
        // The version check is implicit: if L1 returned a version and L2 has a
        // matching entry, the principal is current for that version.
        return true;
    }

    private Integer getCachedVersion(UUID userId) {
        Long cachedTime = versionCacheTime.get(userId);
        if (cachedTime != null && System.currentTimeMillis() - cachedTime < VERSION_CACHE_TTL_MS) {
            return versionCache.get(userId);
        }
        return null;
    }

    private void cacheVersion(UUID userId, Integer version) {
        if (versionCache.size() >= MAX_CACHE_ENTRIES) {
            purgeExpired(versionCacheTime, VERSION_CACHE_TTL_MS);
        }
        versionCache.put(userId, version);
        versionCacheTime.put(userId, System.currentTimeMillis());
    }

    private void evictVersion(UUID userId) {
        versionCache.remove(userId);
        versionCacheTime.remove(userId);
    }

    private UserPrincipal getCachedPrincipal(UUID userId, Integer version) {
        if (version == null) {
            return null;
        }
        Long cachedTime = principalCacheTime.get(userId);
        if (cachedTime != null && System.currentTimeMillis() - cachedTime < PRINCIPAL_CACHE_TTL_MS) {
            UserPrincipal cached = principalCache.get(userId);
            if (cached != null && cached.version() != null && cached.version().equals(version)) {
                return cached;
            }
        }
        return null;
    }

    private void cachePrincipal(UUID userId, Integer version, UserPrincipal principal) {
        if (principalCache.size() >= MAX_CACHE_ENTRIES) {
            purgeExpired(principalCacheTime, PRINCIPAL_CACHE_TTL_MS);
        }
        principalCache.put(userId, principal);
        principalCacheTime.put(userId, System.currentTimeMillis());
    }

    /**
     * Drop entries whose write timestamp is older than {@code ttlMs}. Called only
     * when a cache is at its size cap; if the cache is entirely full of live
     * entries the maps are cleared outright (bounded memory beats hit rate — the
     * cap is 10k users and a miss is one indexed DB read).
     */
    private void purgeExpired(Map<UUID, Long> timestamps, long ttlMs) {
        long now = System.currentTimeMillis();
        timestamps.entrySet().removeIf(e -> now - e.getValue() >= ttlMs);
        principalCache.keySet().removeIf(id -> !principalCacheTime.containsKey(id));
        versionCache.keySet().removeIf(id -> !versionCacheTime.containsKey(id));
        if (principalCache.size() >= MAX_CACHE_ENTRIES) {
            principalCache.clear();
            principalCacheTime.clear();
        }
        if (versionCache.size() >= MAX_CACHE_ENTRIES) {
            versionCache.clear();
            versionCacheTime.clear();
        }
    }

    /**
     * Called when a user's roles or permissions change. Evicts the version cache
     * for this user so the next request re-reads the version from the database,
     * invalidating any stale cached principals.
     */
    public void invalidatePrincipalCache(UUID userId) {
        principalCache.remove(userId);
        principalCacheTime.remove(userId);
        evictVersion(userId);
    }
}
