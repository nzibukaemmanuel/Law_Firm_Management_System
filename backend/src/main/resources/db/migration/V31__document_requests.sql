-- V31: a lawyer asks a client for a specific document; the client sees it as a to-do and uploads against it.
CREATE TABLE document_requests (
    id           UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    client_id    UUID         NOT NULL REFERENCES clients(id),
    matter_id    UUID REFERENCES matters(id),
    title        VARCHAR(150) NOT NULL,
    description  VARCHAR(500),
    due_date     DATE,
    status       VARCHAR(10)  NOT NULL DEFAULT 'OPEN' CHECK (status IN ('OPEN','SUBMITTED','FULFILLED','CANCELLED')),
    requested_by UUID         NOT NULL REFERENCES users(id),
    created_at   TIMESTAMPTZ  NOT NULL DEFAULT now(),
    closed_at    TIMESTAMPTZ
);
CREATE INDEX ix_document_requests_client ON document_requests (client_id, status, created_at DESC);

ALTER TABLE portal_uploads ADD COLUMN request_id UUID REFERENCES document_requests(id);
CREATE INDEX ix_portal_uploads_request ON portal_uploads (request_id) WHERE request_id IS NOT NULL;
