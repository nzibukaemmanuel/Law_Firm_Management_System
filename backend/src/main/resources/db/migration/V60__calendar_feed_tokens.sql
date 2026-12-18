-- V60: a private link that lets a person's phone or Outlook follow their own Lexora calendar. Only a hash of the secret is
-- stored, so the link can be shown once, replaced, or switched off, but never read back.
CREATE TABLE calendar_feed_tokens (
    user_id      UUID PRIMARY KEY REFERENCES users(id) ON DELETE CASCADE,
    token_hash   VARCHAR(128) NOT NULL UNIQUE,
    created_at   TIMESTAMPTZ  NOT NULL DEFAULT now(),
    last_used_at TIMESTAMPTZ
);
