-- V13: clients can send documents and ask for appointments. Nothing a client sends becomes part of the firm's
-- records until a member of staff accepts it.

-- Staging area for documents sent by clients. The file is held in private storage; on acceptance a normal
-- document is created from it, on rejection the file is deleted.
CREATE TABLE portal_uploads (
    id                UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    client_id         UUID         NOT NULL REFERENCES clients(id),
    matter_id         UUID REFERENCES matters(id),
    uploaded_by       UUID         NOT NULL REFERENCES users(id),
    note              VARCHAR(500),
    original_filename VARCHAR(255) NOT NULL,
    content_type      VARCHAR(120) NOT NULL,
    size_bytes        BIGINT       NOT NULL CHECK (size_bytes >= 0),
    sha256            VARCHAR(64)  NOT NULL,
    storage_key       VARCHAR(200) NOT NULL UNIQUE,
    status            VARCHAR(10)  NOT NULL DEFAULT 'PENDING' CHECK (status IN ('PENDING','ACCEPTED','REJECTED')),
    reviewed_by       UUID REFERENCES users(id),
    reviewed_at       TIMESTAMPTZ,
    review_note       VARCHAR(500),
    document_id       UUID REFERENCES documents(id),
    created_at        TIMESTAMPTZ  NOT NULL DEFAULT now()
);
CREATE INDEX ix_portal_uploads_client ON portal_uploads (client_id, created_at DESC);
CREATE INDEX ix_portal_uploads_pending ON portal_uploads (status) WHERE status = 'PENDING';

CREATE TABLE appointment_requests (
    id               UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    client_id        UUID         NOT NULL REFERENCES clients(id),
    matter_id        UUID REFERENCES matters(id),
    requested_by     UUID         NOT NULL REFERENCES users(id),
    preferred_start  TIMESTAMPTZ  NOT NULL,
    duration_minutes INT          NOT NULL CHECK (duration_minutes BETWEEN 15 AND 240),
    topic            VARCHAR(200) NOT NULL,
    note             VARCHAR(1000),
    status           VARCHAR(10)  NOT NULL DEFAULT 'PENDING' CHECK (status IN ('PENDING','CONFIRMED','DECLINED')),
    handled_by       UUID REFERENCES users(id),
    handled_at       TIMESTAMPTZ,
    response_note    VARCHAR(500),
    event_id         UUID REFERENCES calendar_events(id),
    created_at       TIMESTAMPTZ  NOT NULL DEFAULT now()
);
CREATE INDEX ix_appointment_requests_client ON appointment_requests (client_id, created_at DESC);
CREATE INDEX ix_appointment_requests_pending ON appointment_requests (status) WHERE status = 'PENDING';
