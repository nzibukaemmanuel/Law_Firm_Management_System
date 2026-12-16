-- V32: staff publish open appointment times; a client picks one and it is booked at once (no back and forth).
CREATE TABLE appointment_slots (
    id                UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    owner_id          UUID         NOT NULL REFERENCES users(id),
    starts_at         TIMESTAMPTZ  NOT NULL,
    ends_at           TIMESTAMPTZ  NOT NULL,
    location          VARCHAR(250),
    status            VARCHAR(10)  NOT NULL DEFAULT 'OPEN' CHECK (status IN ('OPEN','BOOKED','CANCELLED')),
    booked_by_client  UUID REFERENCES clients(id),
    request_id        UUID REFERENCES appointment_requests(id),
    created_at        TIMESTAMPTZ  NOT NULL DEFAULT now(),
    CHECK (ends_at > starts_at)
);
CREATE INDEX ix_appointment_slots_open ON appointment_slots (starts_at) WHERE status = 'OPEN';
CREATE INDEX ix_appointment_slots_owner ON appointment_slots (owner_id, starts_at);
