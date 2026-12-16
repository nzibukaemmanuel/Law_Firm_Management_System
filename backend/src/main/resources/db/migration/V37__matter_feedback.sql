-- V37: a short satisfaction survey the client can answer once a matter has closed (or skip).
CREATE TABLE matter_feedback (
    id         UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    matter_id  UUID        NOT NULL UNIQUE REFERENCES matters(id),
    client_id  UUID        NOT NULL REFERENCES clients(id),
    rating     SMALLINT CHECK (rating BETWEEN 1 AND 5),
    comment    VARCHAR(1000),
    skipped    BOOLEAN     NOT NULL DEFAULT FALSE,
    created_by UUID        NOT NULL REFERENCES users(id),
    created_at TIMESTAMPTZ NOT NULL DEFAULT now(),
    CHECK ((skipped AND rating IS NULL) OR (NOT skipped AND rating IS NOT NULL))
);
CREATE INDEX ix_matter_feedback_client ON matter_feedback (client_id, created_at DESC);
