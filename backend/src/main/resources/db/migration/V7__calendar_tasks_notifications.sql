-- V7: calendar (appointments, hearings, deadlines), tasks and in-app notifications.

CREATE TABLE calendar_events (
    id               UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    event_type       VARCHAR(20)  NOT NULL CHECK (event_type IN ('APPOINTMENT','HEARING','DEADLINE','MEETING')),
    title            VARCHAR(200) NOT NULL,
    description      VARCHAR(2000),
    matter_id        UUID REFERENCES matters(id),
    client_id        UUID REFERENCES clients(id),
    starts_at        TIMESTAMPTZ  NOT NULL,
    ends_at          TIMESTAMPTZ,
    location         VARCHAR(250),
    court            VARCHAR(200),
    status           VARCHAR(12)  NOT NULL DEFAULT 'SCHEDULED'
                     CHECK (status IN ('SCHEDULED','COMPLETED','CANCELLED')),
    reschedule_count INT          NOT NULL DEFAULT 0,
    status_reason    VARCHAR(500),
    reminder_sent_at TIMESTAMPTZ,
    created_by       UUID         NOT NULL REFERENCES users(id),
    created_at       TIMESTAMPTZ  NOT NULL DEFAULT now(),
    updated_at       TIMESTAMPTZ  NOT NULL DEFAULT now(),
    CHECK (ends_at IS NULL OR ends_at >= starts_at)
);
CREATE INDEX ix_calendar_events_starts ON calendar_events (starts_at);
CREATE INDEX ix_calendar_events_matter ON calendar_events (matter_id);

CREATE TABLE calendar_event_attendees (
    event_id UUID NOT NULL REFERENCES calendar_events(id) ON DELETE CASCADE,
    user_id  UUID NOT NULL REFERENCES users(id),
    PRIMARY KEY (event_id, user_id)
);
CREATE INDEX ix_calendar_attendees_user ON calendar_event_attendees (user_id);

CREATE TABLE tasks (
    id                UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    title             VARCHAR(200) NOT NULL,
    description       VARCHAR(2000),
    matter_id         UUID REFERENCES matters(id),
    assignee_id       UUID         NOT NULL REFERENCES users(id),
    priority          VARCHAR(10)  NOT NULL DEFAULT 'NORMAL' CHECK (priority IN ('LOW','NORMAL','HIGH','URGENT')),
    status            VARCHAR(12)  NOT NULL DEFAULT 'OPEN'
                      CHECK (status IN ('OPEN','IN_PROGRESS','DONE','CANCELLED')),
    due_date          DATE,
    completed_at      TIMESTAMPTZ,
    reminder_sent_at  TIMESTAMPTZ,
    created_by        UUID         NOT NULL REFERENCES users(id),
    created_at        TIMESTAMPTZ  NOT NULL DEFAULT now(),
    updated_at        TIMESTAMPTZ  NOT NULL DEFAULT now()
);
CREATE INDEX ix_tasks_assignee ON tasks (assignee_id, status);
CREATE INDEX ix_tasks_matter ON tasks (matter_id);
CREATE INDEX ix_tasks_due ON tasks (due_date);

CREATE TABLE task_comments (
    id         UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    task_id    UUID         NOT NULL REFERENCES tasks(id) ON DELETE CASCADE,
    author_id  UUID         NOT NULL REFERENCES users(id),
    body       VARCHAR(2000) NOT NULL,
    created_at TIMESTAMPTZ  NOT NULL DEFAULT now()
);
CREATE INDEX ix_task_comments_task ON task_comments (task_id, created_at);

-- Notification text is deliberately generic: no privileged or client-confidential detail is stored here.
CREATE TABLE notifications (
    id         UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    user_id    UUID         NOT NULL REFERENCES users(id),
    kind       VARCHAR(30)  NOT NULL,
    title      VARCHAR(200) NOT NULL,
    link       VARCHAR(200),
    read_at    TIMESTAMPTZ,
    created_at TIMESTAMPTZ  NOT NULL DEFAULT now()
);
CREATE INDEX ix_notifications_user ON notifications (user_id, read_at, created_at DESC);
