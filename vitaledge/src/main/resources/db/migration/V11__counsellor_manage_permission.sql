-- VitalEdge V11 (D-23/D-50): counsellor.manage permission for admin counsellor management.
--
-- Grants the ADMIN role the authority to create/update/deactivate nutrition
-- counsellors, enforced at method level by @PreAuthorize("hasAuthority('counsellor.manage')")
-- in CounsellorController. Authorities derive from role->permission mapping (UserPrincipal,
-- D-35), so the permission must exist and be linked to the ADMIN role before any
-- @PreAuthorize check can succeed.
INSERT INTO permissions (id, name, description, is_active, created_at, updated_at) VALUES
  ('10000000-0000-0000-0000-000000000008', 'counsellor.manage', 'Manage nutrition counsellors', TRUE, now(), now());

INSERT INTO role_permissions (role_id, permission_id) VALUES
  ('20000000-0000-0000-0000-000000000002', '10000000-0000-0000-0000-000000000008');
