-- What a portal client wants to be emailed about. No row means the defaults: email on for every group.
CREATE TABLE client_alert_prefs (
    user_id          UUID PRIMARY KEY REFERENCES users (id) ON DELETE CASCADE,
    messages_email   BOOLEAN     NOT NULL DEFAULT TRUE,
    documents_email  BOOLEAN     NOT NULL DEFAULT TRUE,
    appointments_email BOOLEAN   NOT NULL DEFAULT TRUE,
    invoices_email   BOOLEAN     NOT NULL DEFAULT TRUE,
    language         VARCHAR(2)  NOT NULL DEFAULT 'en' CHECK (language IN ('en', 'rw', 'fr')),
    updated_at       TIMESTAMPTZ NOT NULL DEFAULT now()
);
