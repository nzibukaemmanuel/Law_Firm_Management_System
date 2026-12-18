-- A client message that waits two days for a reply is raised once with the people looking after the client.
ALTER TABLE messages ADD COLUMN unanswered_alerted_at TIMESTAMPTZ;
CREATE INDEX ix_messages_waiting ON messages (created_at) WHERE sender_kind = 'CLIENT' AND unanswered_alerted_at IS NULL;
