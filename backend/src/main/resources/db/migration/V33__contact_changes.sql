-- V33: a client asks to change their own contact details; staff approve or reject before the client record changes.
CREATE TABLE contact_changes (
    id           UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    client_id    UUID         NOT NULL REFERENCES clients(id),
    requested_by UUID         NOT NULL REFERENCES users(id),
    phone        VARCHAR(30),
    email        VARCHAR(254),
    address      VARCHAR(255),
    city         VARCHAR(100),
    status       VARCHAR(10)  NOT NULL DEFAULT 'PENDING' CHECK (status IN ('PENDING','ACCEPTED','REJECTED','WITHDRAWN')),
    reviewed_by  UUID REFERENCES users(id),
    reviewed_at  TIMESTAMPTZ,
    review_note  VARCHAR(500),
    created_at   TIMESTAMPTZ  NOT NULL DEFAULT now()
);
-- one open request per client
CREATE UNIQUE INDEX ux_contact_changes_pending ON contact_changes (client_id) WHERE status = 'PENDING';
CREATE INDEX ix_contact_changes_client ON contact_changes (client_id, created_at DESC);
