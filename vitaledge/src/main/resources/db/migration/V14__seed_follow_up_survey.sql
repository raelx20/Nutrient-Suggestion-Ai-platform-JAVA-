-- VitalEdge V14 (D-12): seed default follow-up survey + survey.manage permission.
--
-- Seeds the `survey.manage` permission (assigned to ADMIN role) and a default
-- follow-up survey that is sent 7 days after a completed assessment.
INSERT INTO permissions (id, name, description, is_active, created_at, updated_at) VALUES
  ('10000000-0000-0000-0000-000000000009', 'survey.manage', 'Manage follow-up surveys', TRUE, now(), now());

INSERT INTO role_permissions (role_id, permission_id) VALUES
  ('20000000-0000-0000-0000-000000000002', '10000000-0000-0000-0000-000000000009');

INSERT INTO surveys (id, title, description, is_active, trigger_days_after_assessment, created_at, updated_at) VALUES
  ('60000000-0000-0000-0000-000000000001', 'Follow-up Survey',
   'Help us improve your recommendations - how did they work for you?',
   TRUE, 7, now(), now());

INSERT INTO survey_questions (id, survey_id, question_text, question_type, options, is_required, question_order, created_at, updated_at) VALUES
  ('70000000-0000-0000-0000-000000000001', '60000000-0000-0000-0000-000000000001', 'How helpful were the product recommendations?', 'select', '["Very helpful","Somewhat helpful","Not helpful"]', TRUE, 1, now(), now()),
  ('70000000-0000-0000-0000-000000000002', '60000000-0000-0000-0000-000000000001', 'Did you purchase any of the recommended products?', 'yes_no', NULL, TRUE, 2, now(), now()),
  ('70000000-0000-0000-0000-000000000003', '60000000-0000-0000-0000-000000000001', 'Any additional feedback?', 'text', NULL, FALSE, 3, now(), now());
