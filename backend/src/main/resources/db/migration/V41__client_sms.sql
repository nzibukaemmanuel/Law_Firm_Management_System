-- Text-message alerts to portal clients. Everything is off until the client confirms their own phone with a code and
-- switches a group on, and until the firm turns the feature on. The log holds no number and no text.
ALTER TABLE client_alert_prefs
    ADD COLUMN sms_messages     BOOLEAN NOT NULL DEFAULT FALSE,
    ADD COLUMN sms_documents    BOOLEAN NOT NULL DEFAULT FALSE,
    ADD COLUMN sms_appointments BOOLEAN NOT NULL DEFAULT FALSE,
    ADD COLUMN sms_invoices     BOOLEAN NOT NULL DEFAULT FALSE,
    ADD COLUMN phone_e164       VARCHAR(20),
    ADD COLUMN phone_confirmed_at TIMESTAMPTZ,
    ADD COLUMN sms_stopped_at   TIMESTAMPTZ;

CREATE TABLE phone_confirmations (
    user_id    UUID PRIMARY KEY REFERENCES users (id) ON DELETE CASCADE,
    phone_e164 VARCHAR(20) NOT NULL,
    code_hash  VARCHAR(64) NOT NULL,
    attempts   INT         NOT NULL DEFAULT 0,
    expires_at TIMESTAMPTZ NOT NULL,
    sent_at    TIMESTAMPTZ NOT NULL DEFAULT now()
);

-- one row per text attempted, for the daily caps and the administrator's counts
CREATE TABLE sms_log (
    id         BIGSERIAL PRIMARY KEY,
    user_id    UUID        REFERENCES users (id) ON DELETE SET NULL,
    kind       VARCHAR(20) NOT NULL,
    status     VARCHAR(10) NOT NULL CHECK (status IN ('SENT', 'FAILED', 'CAPPED')),
    created_at TIMESTAMPTZ NOT NULL DEFAULT now()
);
CREATE INDEX idx_sms_log_day ON sms_log (created_at);
CREATE INDEX idx_sms_log_user ON sms_log (user_id, created_at);

-- alerts that arrived at night, sent in the morning (one text per person and group, however many events)
CREATE TABLE sms_held (
    user_id    UUID        NOT NULL REFERENCES users (id) ON DELETE CASCADE,
    kind       VARCHAR(20) NOT NULL,
    language   VARCHAR(2)  NOT NULL DEFAULT 'en',
    created_at TIMESTAMPTZ NOT NULL DEFAULT now(),
    PRIMARY KEY (user_id, kind)
);
