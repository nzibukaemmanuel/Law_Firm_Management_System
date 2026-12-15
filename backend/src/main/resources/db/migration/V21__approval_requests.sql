-- V21: four-eyes approval for sensitive actions. The requester proposes; a different person with APPROVAL_DECIDE
-- approves, and only then does the action run. Initially: credit notes, refunds and voiding an issued invoice.
INSERT INTO permissions (code, module, description) VALUES
 ('APPROVAL_DECIDE', 'APPROVALS', 'Approve or reject sensitive requests made by other people');
INSERT INTO role_permissions (role_id, permission_id)
SELECT r.id, p.id FROM roles r JOIN permissions p ON p.code = 'APPROVAL_DECIDE'
WHERE r.code IN ('ADMINISTRATOR', 'MANAGING_PARTNER');

CREATE TABLE approval_requests (
    id            UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    action        VARCHAR(30)  NOT NULL CHECK (action IN ('CREDIT_NOTE','REFUND','INVOICE_VOID')),
    entity_type   VARCHAR(30)  NOT NULL,
    entity_id     UUID         NOT NULL,
    entity_label  VARCHAR(100),
    summary       VARCHAR(300) NOT NULL,
    payload       JSONB        NOT NULL,
    status        VARCHAR(10)  NOT NULL DEFAULT 'PENDING' CHECK (status IN ('PENDING','APPROVED','REJECTED','CANCELLED')),
    requested_by  UUID         NOT NULL REFERENCES users(id),
    requested_at  TIMESTAMPTZ  NOT NULL DEFAULT now(),
    decided_by    UUID REFERENCES users(id),
    decided_at    TIMESTAMPTZ,
    decision_note VARCHAR(500)
);
CREATE INDEX ix_approval_requests_status ON approval_requests (status, requested_at);
CREATE INDEX ix_approval_requests_requester ON approval_requests (requested_by, requested_at);
-- Only one open request per action and record: a second one would be a duplicate of the first.
CREATE UNIQUE INDEX ux_approval_requests_open ON approval_requests (action, entity_id) WHERE status = 'PENDING';
