-- A staff member's morning summary: by email (default on) and optionally as one short text to their own phone.
CREATE TABLE staff_digest_prefs (
    user_id      UUID PRIMARY KEY REFERENCES users (id) ON DELETE CASCADE,
    email        BOOLEAN NOT NULL DEFAULT TRUE,
    sms          BOOLEAN NOT NULL DEFAULT FALSE,
    last_sent_on DATE,
    updated_at   TIMESTAMPTZ NOT NULL DEFAULT now()
);
