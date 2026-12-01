-- VitalEdge V5 (D-16): optimistic locking columns.
--
-- assessment_sessions and conversations are the two entities with read-then-write
-- races named in the defect register (answer submission / complete(), conversation
-- find-or-create). A dedicated lock_version column is used instead of the natural
-- name "version" because other tables (questionnaires, health_profiles,
-- ai_configurations) already carry an unrelated business version number.
--
-- DEFAULT 0 backfills the rows that exist on the live volume; Hibernate manages the
-- value from then on (inserts 0, increments on every update). On PostgreSQL 11+
-- adding a NOT NULL column with a default is a metadata-only change (no rewrite).
-- Verified on H2 2.4.240 as well (both databases: ALTER TABLE ... ADD COLUMN).

ALTER TABLE assessment_sessions ADD COLUMN lock_version BIGINT NOT NULL DEFAULT 0;
ALTER TABLE conversations ADD COLUMN lock_version BIGINT NOT NULL DEFAULT 0;
