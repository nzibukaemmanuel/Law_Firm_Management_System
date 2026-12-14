-- V18: two explicit override permissions, held by the Administrator role only.
--   MATTER_WRITE_ALL    change any matter without being assigned to it (together with MATTER_WRITE)
--   CONFIDENTIAL_ACCESS open HIGHLY_CONFIDENTIAL documents without being the uploader, the lead lawyer or granted access;
--                       each such opening is written to the audit log as DOCUMENT_CONFIDENTIAL_OVERRIDE
INSERT INTO permissions (code, module, description) VALUES
 ('MATTER_WRITE_ALL',    'MATTERS',   'Change any matter without being assigned to it'),
 ('CONFIDENTIAL_ACCESS', 'DOCUMENTS', 'Open highly confidential documents without an individual grant (audited)');
INSERT INTO role_permissions (role_id, permission_id)
SELECT r.id, p.id FROM roles r JOIN permissions p ON p.code IN ('MATTER_WRITE_ALL', 'CONFIDENTIAL_ACCESS')
WHERE r.code = 'ADMINISTRATOR';
