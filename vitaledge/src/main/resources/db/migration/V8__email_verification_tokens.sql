-- D-21 (M4, AuthN/Z): persisted, single-use email-verification tokens.
-- Until now the token was a stateless JWT returned in the register response and
-- never persisted - replayable for its full 24h lifetime and visible to any
-- client that intercepted the response. The new model stores only a SHA-256
-- hash of a random 32-byte token on the user row, with an explicit expiry; the
-- raw token exists only in the emailed link and is cleared on first use.

ALTER TABLE users ADD COLUMN verification_token_hash varchar(64);
ALTER TABLE users ADD COLUMN verification_token_expires_at timestamptz;

-- Lookup is by hash; the unique index lets the DB (not just the app) reject a
-- collision and gives verify-email an index-backed single-row lookup. NULLs do
-- not conflict in either PostgreSQL or H2, so verified users (hash cleared)
-- coexist freely.
CREATE UNIQUE INDEX ux_users_verification_token_hash ON users (verification_token_hash);
