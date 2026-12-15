-- V26: permanently deleting an archived client that has no records at all (for example one created by mistake).
-- Irreversible, so it needs its own permission and a second person's approval (see the approvals module).
INSERT INTO permissions (code, module, description) VALUES
 ('CLIENT_DELETE', 'CLIENTS', 'Permanently delete an archived client that has no records (a second person must approve)');
INSERT INTO role_permissions (role_id, permission_id)
SELECT r.id, p.id FROM roles r JOIN permissions p ON p.code = 'CLIENT_DELETE'
WHERE r.code IN ('ADMINISTRATOR', 'MANAGING_PARTNER');

-- The approvals table lists the actions that may wait for a second person.
ALTER TABLE approval_requests DROP CONSTRAINT approval_requests_action_check;
ALTER TABLE approval_requests ADD CONSTRAINT approval_requests_action_check
    CHECK (action IN ('CREDIT_NOTE','REFUND','INVOICE_VOID','TRUST_WITHDRAWAL','TRUST_TRANSFER','TRUST_REVERSAL','DOCUMENT_DISPOSAL','CLIENT_DELETE'));
