-- Hearings and deadlines are reminded in steps (7 days, 3 days, 24 hours) and escalated when they pass unmarked.
-- reminder_stage: 0 none sent, 1 = 7-day, 2 = 3-day, 3 = 24-hour reminder sent. Rescheduling resets it.
ALTER TABLE calendar_events ADD COLUMN reminder_stage SMALLINT NOT NULL DEFAULT 0 CHECK (reminder_stage BETWEEN 0 AND 3);
ALTER TABLE calendar_events ADD COLUMN missed_alerted_at TIMESTAMPTZ;
-- A task left overdue for two days is also told to the matter's lead lawyer and the person who set it.
ALTER TABLE tasks ADD COLUMN escalated_at TIMESTAMPTZ;
