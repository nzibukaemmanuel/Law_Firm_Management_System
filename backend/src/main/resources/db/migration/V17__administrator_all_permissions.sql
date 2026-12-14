-- V17: the Administrator role gets every permission except PORTAL_ACCESS (which belongs to client portal accounts).
-- Record-level rules still apply: HIGHLY_CONFIDENTIAL documents need the uploader, the lead lawyer or an explicit grant,
-- and changing a matter still needs an assignment to it.
INSERT INTO role_permissions (role_id, permission_id)
SELECT r.id, p.id FROM roles r CROSS JOIN permissions p
WHERE r.code = 'ADMINISTRATOR' AND p.code <> 'PORTAL_ACCESS'
ON CONFLICT DO NOTHING;
