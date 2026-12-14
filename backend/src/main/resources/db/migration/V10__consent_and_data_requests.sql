-- V10: consent records and data-subject requests (Rwanda Law 058/2021 support). Consent history is append-only.

INSERT INTO permissions (code, module, description) VALUES
 ('PRIVACY_MANAGE', 'PRIVACY', 'Decide data-subject requests and view all privacy records');
INSERT INTO role_permissions (role_id, permission_id)
SELECT r.id, p.id FROM roles r JOIN permissions p ON p.code = 'PRIVACY_MANAGE'
WHERE r.code IN ('ADMINISTRATOR', 'MANAGING_PARTNER');

CREATE TABLE consent_records (
    id          UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    client_id   UUID         NOT NULL REFERENCES clients(id),
    purpose     VARCHAR(40)  NOT NULL CHECK (purpose IN ('SERVICE_DELIVERY','MARKETING','THIRD_PARTY_SHARING','CROSS_BORDER_TRANSFER','PORTAL_COMMUNICATION')),
    granted     BOOLEAN      NOT NULL,
    method      VARCHAR(20)  NOT NULL CHECK (method IN ('WRITTEN','VERBAL','ELECTRONIC','ENGAGEMENT_LETTER')),
    notes       VARCHAR(500),
    recorded_by UUID         NOT NULL REFERENCES users(id),
    recorded_at TIMESTAMPTZ  NOT NULL DEFAULT now()
);
CREATE INDEX ix_consent_client ON consent_records (client_id, purpose, recorded_at DESC);
CREATE TRIGGER trg_consent_records_immutable BEFORE UPDATE OR DELETE ON consent_records
    FOR EACH ROW EXECUTE FUNCTION reject_modification();

CREATE TABLE data_requests (
    id           UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    client_id    UUID         NOT NULL REFERENCES clients(id),
    request_type VARCHAR(20)  NOT NULL CHECK (request_type IN ('ACCESS','CORRECTION','ERASURE','OBJECTION','PORTABILITY')),
    details      VARCHAR(2000) NOT NULL,
    status       VARCHAR(12)  NOT NULL DEFAULT 'OPEN' CHECK (status IN ('OPEN','FULFILLED','REJECTED')),
    due_date     DATE         NOT NULL,
    decision_notes VARCHAR(1000),
    decided_by   UUID REFERENCES users(id),
    decided_at   TIMESTAMPTZ,
    created_by   UUID         NOT NULL REFERENCES users(id),
    created_at   TIMESTAMPTZ  NOT NULL DEFAULT now()
);
CREATE INDEX ix_data_requests_status ON data_requests (status, due_date);
