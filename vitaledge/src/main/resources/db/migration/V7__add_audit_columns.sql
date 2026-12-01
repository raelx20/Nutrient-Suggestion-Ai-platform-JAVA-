-- VitalEdge V7 (D-49): created_by / updated_by audit columns.
--
-- Every entity extends BaseEntity (created_at/updated_at already exist); D-49 adds the
-- acting-user dimension so writes are attributable. Columns are nullable because:
--   * V2/V3 seed rows are inserted by SQL and have no acting user,
--   * anonymous flows (registration) and scheduled jobs have no authenticated principal.
-- Values are populated by Spring Data JPA auditing (JpaAuditConfig): the authenticated
-- user's email, or the literal "system" when no principal exists.
--
-- All 20 BaseEntity tables (the two join tables user_roles/role_permissions have no
-- entity and are intentionally excluded). PostgreSQL 11+ adds nullable columns as a
-- metadata-only change; H2 ALTER TABLE ADD COLUMN was probe-verified in M3.

ALTER TABLE users ADD COLUMN created_by varchar(255);
ALTER TABLE users ADD COLUMN updated_by varchar(255);
ALTER TABLE roles ADD COLUMN created_by varchar(255);
ALTER TABLE roles ADD COLUMN updated_by varchar(255);
ALTER TABLE permissions ADD COLUMN created_by varchar(255);
ALTER TABLE permissions ADD COLUMN updated_by varchar(255);
ALTER TABLE refresh_tokens ADD COLUMN created_by varchar(255);
ALTER TABLE refresh_tokens ADD COLUMN updated_by varchar(255);
ALTER TABLE questionnaires ADD COLUMN created_by varchar(255);
ALTER TABLE questionnaires ADD COLUMN updated_by varchar(255);
ALTER TABLE questions ADD COLUMN created_by varchar(255);
ALTER TABLE questions ADD COLUMN updated_by varchar(255);
ALTER TABLE assessment_sessions ADD COLUMN created_by varchar(255);
ALTER TABLE assessment_sessions ADD COLUMN updated_by varchar(255);
ALTER TABLE assessment_answers ADD COLUMN created_by varchar(255);
ALTER TABLE assessment_answers ADD COLUMN updated_by varchar(255);
ALTER TABLE health_profiles ADD COLUMN created_by varchar(255);
ALTER TABLE health_profiles ADD COLUMN updated_by varchar(255);
ALTER TABLE products ADD COLUMN created_by varchar(255);
ALTER TABLE products ADD COLUMN updated_by varchar(255);
ALTER TABLE product_rules ADD COLUMN created_by varchar(255);
ALTER TABLE product_rules ADD COLUMN updated_by varchar(255);
ALTER TABLE recommendations ADD COLUMN created_by varchar(255);
ALTER TABLE recommendations ADD COLUMN updated_by varchar(255);
ALTER TABLE recommendation_score_history ADD COLUMN created_by varchar(255);
ALTER TABLE recommendation_score_history ADD COLUMN updated_by varchar(255);
ALTER TABLE counsellors ADD COLUMN created_by varchar(255);
ALTER TABLE counsellors ADD COLUMN updated_by varchar(255);
ALTER TABLE user_counsellor_assignments ADD COLUMN created_by varchar(255);
ALTER TABLE user_counsellor_assignments ADD COLUMN updated_by varchar(255);
ALTER TABLE conversations ADD COLUMN created_by varchar(255);
ALTER TABLE conversations ADD COLUMN updated_by varchar(255);
ALTER TABLE messages ADD COLUMN created_by varchar(255);
ALTER TABLE messages ADD COLUMN updated_by varchar(255);
ALTER TABLE audit_logs ADD COLUMN created_by varchar(255);
ALTER TABLE audit_logs ADD COLUMN updated_by varchar(255);
ALTER TABLE analytics_events ADD COLUMN created_by varchar(255);
ALTER TABLE analytics_events ADD COLUMN updated_by varchar(255);
ALTER TABLE ai_configurations ADD COLUMN created_by varchar(255);
ALTER TABLE ai_configurations ADD COLUMN updated_by varchar(255);
