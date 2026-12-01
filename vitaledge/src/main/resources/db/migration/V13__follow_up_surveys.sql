-- VitalEdge V13 (D-12): follow-up survey mechanism (journey step 10).
--
-- Creates the survey infrastructure: survey templates, their questions, and user
-- responses. A survey has a `trigger_days_after_assessment` that controls how many
-- days after a completed assessment the follow-up survey invitation is sent.
-- One response per user per survey (UNIQUE constraint).
--
-- created_by / updated_by are populated by Spring Data JPA auditing
-- (BaseEntity + JpaAuditingConfig). lock_version is the optimistic-lock column.
CREATE TABLE surveys (
    id uuid PRIMARY KEY,
    title varchar(200) NOT NULL,
    description varchar(500),
    is_active boolean NOT NULL DEFAULT TRUE,
    trigger_days_after_assessment integer NOT NULL DEFAULT 7,
    lock_version bigint NOT NULL DEFAULT 0,
    created_by varchar(255),
    updated_by varchar(255),
    created_at timestamptz NOT NULL,
    updated_at timestamptz NOT NULL
);

CREATE TABLE survey_questions (
    id uuid PRIMARY KEY,
    survey_id uuid NOT NULL REFERENCES surveys(id) ON DELETE CASCADE,
    question_text varchar(500) NOT NULL,
    question_type varchar(30) NOT NULL,
    options jsonb,
    is_required boolean NOT NULL DEFAULT TRUE,
    question_order integer NOT NULL,
    lock_version bigint NOT NULL DEFAULT 0,
    created_by varchar(255),
    updated_by varchar(255),
    created_at timestamptz NOT NULL,
    updated_at timestamptz NOT NULL
);

CREATE TABLE survey_responses (
    id uuid PRIMARY KEY,
    user_id uuid NOT NULL REFERENCES users(id) ON DELETE CASCADE,
    survey_id uuid NOT NULL REFERENCES surveys(id) ON DELETE CASCADE,
    answers jsonb NOT NULL,
    submitted_at timestamptz NOT NULL,
    lock_version bigint NOT NULL DEFAULT 0,
    created_by varchar(255),
    updated_by varchar(255),
    created_at timestamptz NOT NULL,
    updated_at timestamptz NOT NULL,
    CONSTRAINT ux_survey_response_user_survey UNIQUE (user_id, survey_id)
);

CREATE INDEX idx_survey_questions_survey ON survey_questions (survey_id);
CREATE INDEX idx_survey_responses_user ON survey_responses (user_id);
CREATE INDEX idx_survey_responses_survey ON survey_responses (survey_id);
