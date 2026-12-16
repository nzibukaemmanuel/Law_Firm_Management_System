-- V30: progress updates a lawyer chooses to share with the client. Separate from the internal timeline on purpose:
-- nothing reaches the client unless someone writes it for them.
CREATE TABLE matter_client_updates (
    id           UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    matter_id    UUID         NOT NULL REFERENCES matters(id) ON DELETE CASCADE,
    title        VARCHAR(150) NOT NULL,
    body         VARCHAR(1000),
    created_by   UUID REFERENCES users(id),
    created_at   TIMESTAMPTZ  NOT NULL DEFAULT now(),
    retracted_at TIMESTAMPTZ,
    retracted_by UUID REFERENCES users(id)
);
CREATE INDEX ix_matter_client_updates_matter ON matter_client_updates (matter_id, created_at DESC);
