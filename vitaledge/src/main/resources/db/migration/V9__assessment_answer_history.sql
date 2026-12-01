-- D-14 (M5, Assessment): answer history + questionnaire version snapshot.
--
-- Two related gaps:
--   1. questionnaires.version has existed since V1, but assessment_sessions never
--      recorded WHICH version a session was answered against - after any question
--      edit the stored answers become uninterpretable (is "70" the old kg scale or
--      the new one? did this option still exist?).
--   2. answers were upserted in place (UNIQUE(assessment_id, question_id)), so an
--      edit silently destroyed the previous value with no trace.
--
-- Fix: snapshot the questionnaire version onto the session at start, and archive
-- every superseded answer value here before the current row is overwritten.
-- Identical-value replays (idempotent submits) write no history row.

ALTER TABLE assessment_sessions ADD COLUMN questionnaire_version integer;
-- Existing sessions: backfill with the current default rather than joining
-- questionnaires (portable across PostgreSQL and H2, no placeholder needed).
UPDATE assessment_sessions SET questionnaire_version = 1 WHERE questionnaire_version IS NULL;

CREATE TABLE assessment_answer_history (
    id uuid PRIMARY KEY,
    assessment_id uuid NOT NULL REFERENCES assessment_sessions(id) ON DELETE CASCADE,
    question_id uuid NOT NULL REFERENCES questions(id) ON DELETE CASCADE,
    answer_value jsonb NOT NULL,
    answer_source varchar(20) NOT NULL DEFAULT 'user',
    questionnaire_version integer,
    superseded_at timestamptz NOT NULL,
    created_at timestamptz NOT NULL,
    updated_at timestamptz NOT NULL,
    created_by varchar(255),
    updated_by varchar(255),
    -- one archive per question per instant: a racing double-overwrite becomes a
    -- mapped 409 (DataIntegrityViolationException) instead of a duplicate row
    UNIQUE (assessment_id, question_id, superseded_at)
);
CREATE INDEX idx_answer_history_assessment ON assessment_answer_history (assessment_id);
