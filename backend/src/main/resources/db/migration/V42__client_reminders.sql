-- Which reminder texts a portal client has already had (one per hearing or invoice and kind), so none is sent twice.
CREATE TABLE client_reminders (
    kind       VARCHAR(12) NOT NULL CHECK (kind IN ('HEARING', 'DUE_SOON', 'OVERDUE')),
    ref_id     UUID        NOT NULL,
    user_id    UUID        NOT NULL REFERENCES users (id) ON DELETE CASCADE,
    created_at TIMESTAMPTZ NOT NULL DEFAULT now(),
    PRIMARY KEY (kind, ref_id, user_id)
);
