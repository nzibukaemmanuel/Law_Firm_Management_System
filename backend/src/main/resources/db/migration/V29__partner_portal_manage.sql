-- V29: the Managing Partner could erase a client's portal login (PORTAL_ERASE) but could not see the portal card,
-- invite or revoke one. Give the role the same portal management as Administrators and Lawyers.
INSERT INTO role_permissions (role_id, permission_id)
SELECT r.id, p.id FROM roles r JOIN permissions p ON p.code = 'PORTAL_MANAGE'
WHERE r.code = 'MANAGING_PARTNER'
ON CONFLICT DO NOTHING;
