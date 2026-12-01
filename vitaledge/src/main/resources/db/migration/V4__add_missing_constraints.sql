-- VitalEdge V4 (D-17): missing database constraints.
--
-- Shared byte-identically by PostgreSQL (prod/tests) and H2 (test suite). Two
-- statements are Flyway-placeholder-driven because H2 2.4.240 differs from
-- PostgreSQL (both facts probe-verified on 2026-10-25):
--   * H2 has NO partial indexes (CREATE UNIQUE INDEX ... WHERE is a syntax error)
--     and no expression indexes, so the one-open-conversation invariant can only
--     be a real partial index on PostgreSQL.
--   * V1 declares assessment_sessions.questionnaire_id with an inline REFERENCES,
--     which each database auto-names: PostgreSQL -> assessment_sessions_questionnaire_id_fkey
--     (confirmed on the live volume), H2 -> CONSTRAINT_21DB (deterministic internal
--     counter, stable across fresh databases).
-- Placeholder values live in application.yml (PostgreSQL) and
-- src/test/resources/application-test.yml (H2).
--
-- Existing-data safety was verified against the live volume before writing this
-- migration: health_profiles / counsellors / recommendations / conversations are
-- empty, products has 10 rows with distinct SKUs, and the single assessment session
-- and refresh token satisfy the new constraints.

-- 1) Exactly one OPEN conversation per user. "Open" = active | awaiting_assessment,
--    matching the status lists ChatService and TokenMaintenanceService query.
--    completed/archived conversations are unconstrained (users may have many).
${unique_one_open_conversation}

-- 2) assessment_sessions.questionnaire_id: replace V1's implicit NO ACTION FK with
--    a named FK that does not block questionnaire cleanup (historical sessions keep
--    their results, they just lose the questionnaire link).
${drop_assessment_questionnaire_fk}
ALTER TABLE assessment_sessions ADD CONSTRAINT fk_assessment_questionnaire
    FOREIGN KEY (questionnaire_id) REFERENCES questionnaires(id) ON DELETE SET NULL;

-- 3) A product SKU must be unique (registration/admin create duplicates otherwise).
CREATE UNIQUE INDEX ux_products_sku ON products (sku);

-- 4) One health profile per assessment (read-then-write race in complete()).
--    Supersedes the plain index from V1.
CREATE UNIQUE INDEX ux_healthprofile_assessment ON health_profiles (assessment_id);
DROP INDEX idx_healthprofile_assessment;

-- 5) One counsellor row per user account. Supersedes the plain index from V1.
CREATE UNIQUE INDEX ux_counsellor_user ON counsellors (user_id);
DROP INDEX idx_counsellor_user;

-- 6) Recommendation ranks must be unique within an assessment.
CREATE UNIQUE INDEX ux_reco_assessment_rank ON recommendations (assessment_id, rank);

-- 7) Refresh-token rotation chain integrity: replaced_by must point at a real token.
--    ON DELETE SET NULL so TokenMaintenanceService batch cleanup is never blocked by
--    a token that an older token still references.
ALTER TABLE refresh_tokens ADD CONSTRAINT fk_refresh_replaced_by
    FOREIGN KEY (replaced_by) REFERENCES refresh_tokens(id) ON DELETE SET NULL;

-- 8) CHECK constraints. Conservative set only: every allowed value was verified
--    against the Java enums (EnumType.STRING) and the V2 seed data, and both
--    databases validate CHECKs against existing rows immediately. Stricter business
--    bounds (e.g. confidence upper bound, D-19) are deliberately NOT added here -
--    they would hard-fail code that is still knowingly sloppy until M8 fixes it.
ALTER TABLE assessment_sessions ADD CONSTRAINT ck_assessment_status
    CHECK (status IN ('in_progress', 'completed', 'abandoned'));
ALTER TABLE conversations ADD CONSTRAINT ck_conversation_status
    CHECK (status IN ('active', 'awaiting_assessment', 'completed', 'archived'));
ALTER TABLE recommendations ADD CONSTRAINT ck_reco_confidence
    CHECK (confidence >= 0);
