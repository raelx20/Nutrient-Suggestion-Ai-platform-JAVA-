-- VitalEdge V16 (B6): add version column to users for principal cache invalidation.
--
-- The user principal cache (JwtAuthenticationFilter) caches UserPrincipal objects
-- keyed by user ID with a 5-minute TTL. When a user's roles or permissions change
-- (e.g., admin promotes/demotes a user), the cached principal becomes stale for up
-- to 5 minutes across all instances.
--
-- Adding a version column allows the cache key to include the current version:
--   principal:{userId}:{version}
-- When roles change, the version is incremented, invalidating all cached principals
-- for that user immediately (old keys are never looked up again because subsequent
-- requests read the new version from DB).
--
-- Rollback: ALTER TABLE users DROP COLUMN version;

ALTER TABLE users ADD COLUMN version INTEGER NOT NULL DEFAULT 1;
