-- V27: deleting a client message. The message text is removed, but the audit trail keeps who deleted it, when and why.
INSERT INTO permissions (code, module, description) VALUES
 ('MESSAGE_DELETE', 'COMMUNICATIONS', 'Permanently delete a message in a client thread (recorded in the audit trail)');
INSERT INTO role_permissions (role_id, permission_id)
SELECT r.id, p.id FROM roles r JOIN permissions p ON p.code = 'MESSAGE_DELETE'
WHERE r.code IN ('ADMINISTRATOR', 'MANAGING_PARTNER');
