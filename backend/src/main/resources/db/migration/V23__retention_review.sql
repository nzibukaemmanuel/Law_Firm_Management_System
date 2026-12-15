-- V23: retention review. A document carries a retention date (set from its retention policy). Nothing is ever deleted
-- automatically: once the date passes, the document appears in a review queue where an authorised person can extend
-- the date, place a legal hold, or request disposal, which needs a second person's approval.
INSERT INTO permissions (code, module, description) VALUES
 ('RETENTION_MANAGE', 'PRIVACY', 'Review documents past their retention date: extend, place a legal hold, or request disposal');
INSERT INTO role_permissions (role_id, permission_id)
SELECT r.id, p.id FROM roles r JOIN permissions p ON p.code = 'RETENTION_MANAGE'
WHERE r.code IN ('ADMINISTRATOR', 'MANAGING_PARTNER');

-- A legal hold stops disposal (and shortening of retention) until it is released.
ALTER TABLE documents
    ADD COLUMN legal_hold        BOOLEAN NOT NULL DEFAULT FALSE,
    ADD COLUMN legal_hold_reason VARCHAR(500),
    ADD COLUMN legal_hold_by     UUID REFERENCES users(id),
    ADD COLUMN legal_hold_at     TIMESTAMPTZ,
    ADD CONSTRAINT documents_hold_has_reason CHECK (NOT legal_hold OR legal_hold_reason IS NOT NULL);
CREATE INDEX ix_documents_retention_until ON documents (retention_until) WHERE retention_until IS NOT NULL;

-- Proof of what was disposed of, when, why and who agreed. No document content is kept; document_id is deliberately
-- not a foreign key because the document no longer exists. Append-only.
CREATE TABLE document_disposals (
    id             UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    document_id    UUID         NOT NULL,
    title          VARCHAR(250) NOT NULL,
    matter_ref     VARCHAR(60),
    client_name    VARCHAR(250),
    category       VARCHAR(120),
    version_count  INT          NOT NULL,
    total_bytes    BIGINT       NOT NULL,
    file_hashes    TEXT         NOT NULL,          -- sha256 of each version, one per line
    retention_until DATE        NOT NULL,
    reason         VARCHAR(500) NOT NULL,
    requested_by   UUID         NOT NULL REFERENCES users(id),
    approved_by    UUID REFERENCES users(id),
    disposed_at    TIMESTAMPTZ  NOT NULL DEFAULT now()
);
CREATE INDEX ix_document_disposals_when ON document_disposals (disposed_at DESC);
CREATE TRIGGER trg_document_disposals_no_change BEFORE UPDATE OR DELETE ON document_disposals
    FOR EACH ROW EXECUTE FUNCTION payments_immutable();

ALTER TABLE approval_requests DROP CONSTRAINT approval_requests_action_check;
ALTER TABLE approval_requests ADD CONSTRAINT approval_requests_action_check
    CHECK (action IN ('CREDIT_NOTE','REFUND','INVOICE_VOID','TRUST_WITHDRAWAL','TRUST_TRANSFER','TRUST_REVERSAL','DOCUMENT_DISPOSAL'));
