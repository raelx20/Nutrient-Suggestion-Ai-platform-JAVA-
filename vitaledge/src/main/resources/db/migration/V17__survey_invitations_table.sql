-- VitalEdge V17 (B9): survey invitation tracking for idempotent follow-up surveys.
--
-- The sendFollowUpSurveys() scheduled job sends invitations to users who completed
-- an assessment N days ago and haven't responded yet. Without tracking sent
-- invitations, duplicate scheduler executions (e.g., two app instances running the
-- same @Scheduled job concurrently) could send duplicate invitations to the same
-- users.
--
-- This table records each invitation sent, keyed by (user_id, survey_id). Before
-- sending an invitation, sendFollowUpSurveys checks whether one already exists;
-- if so, the user is skipped. This makes the job idempotent: reprocessing creates
-- no duplicate effects.
--
-- Rollback: DROP TABLE survey_invitations;

CREATE TABLE survey_invitations (
    id uuid PRIMARY KEY,
    user_id uuid NOT NULL REFERENCES users(id) ON DELETE CASCADE,
    survey_id uuid NOT NULL REFERENCES surveys(id) ON DELETE CASCADE,
    sent_at timestamptz NOT NULL,
    lock_version bigint NOT NULL DEFAULT 0,
    created_by varchar(255),
    updated_by varchar(255),
    created_at timestamptz NOT NULL,
    updated_at timestamptz NOT NULL,
    CONSTRAINT ux_survey_invitation_user_survey UNIQUE (user_id, survey_id)
);

CREATE INDEX idx_survey_invitations_survey ON survey_invitations (survey_id);
CREATE INDEX idx_survey_invitations_user ON survey_invitations (user_id);
