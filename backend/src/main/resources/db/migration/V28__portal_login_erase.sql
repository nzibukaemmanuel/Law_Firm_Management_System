-- V28: erasing a client's portal login (anonymised, not deleted, so records that refer to it stay intact).
-- Irreversible, so it needs its own permission and a second person's approval.
INSERT INTO permissions (code, module, description) VALUES
 ('PORTAL_ERASE', 'PORTAL', 'Erase a client portal login (a second person must approve)');
INSERT INTO role_permissions (role_id, permission_id)
SELECT r.id, p.id FROM roles r JOIN permissions p ON p.code = 'PORTAL_ERASE'
WHERE r.code IN ('ADMINISTRATOR', 'MANAGING_PARTNER');

ALTER TABLE approval_requests DROP CONSTRAINT approval_requests_action_check;
ALTER TABLE approval_requests ADD CONSTRAINT approval_requests_action_check
    CHECK (action IN ('CREDIT_NOTE','REFUND','INVOICE_VOID','TRUST_WITHDRAWAL','TRUST_TRANSFER','TRUST_REVERSAL','DOCUMENT_DISPOSAL','CLIENT_DELETE','PORTAL_ERASE'));
