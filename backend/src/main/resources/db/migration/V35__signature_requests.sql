-- V35: the firm asks a client to accept a document online. The request pins one version of the document and its checksum;
-- the client's acceptance records who, when, from where and what exactly they accepted.
CREATE TABLE signature_requests (
    id            UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    client_id     UUID         NOT NULL REFERENCES clients(id),
    document_id   UUID         NOT NULL REFERENCES documents(id),
    version_no    INT          NOT NULL,
    sha256        VARCHAR(64)  NOT NULL,
    message       VARCHAR(500),
    status        VARCHAR(10)  NOT NULL DEFAULT 'PENDING' CHECK (status IN ('PENDING','SIGNED','DECLINED','CANCELLED')),
    requested_by  UUID         NOT NULL REFERENCES users(id),
    created_at    TIMESTAMPTZ  NOT NULL DEFAULT now(),
    signed_by     UUID REFERENCES users(id),
    signed_name   VARCHAR(150),
    signed_at     TIMESTAMPTZ,
    signed_ip     VARCHAR(64),
    signed_agent  VARCHAR(300),
    decline_reason VARCHAR(500)
);
CREATE INDEX ix_signature_requests_client ON signature_requests (client_id, created_at DESC);
CREATE UNIQUE INDEX ux_signature_requests_pending ON signature_requests (document_id, client_id) WHERE status = 'PENDING';
