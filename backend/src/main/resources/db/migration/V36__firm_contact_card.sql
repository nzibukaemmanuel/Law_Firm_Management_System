-- V36: the firm's contact card shown to clients on the portal Help page. One row, edited by staff who manage the portal.
CREATE TABLE firm_contact (
    id          SMALLINT PRIMARY KEY DEFAULT 1 CHECK (id = 1),
    phone       VARCHAR(40),
    email       VARCHAR(254),
    address     VARCHAR(300),
    hours       VARCHAR(200),
    urgent_note VARCHAR(300),
    updated_by  UUID REFERENCES users(id),
    updated_at  TIMESTAMPTZ NOT NULL DEFAULT now()
);
INSERT INTO firm_contact (id) VALUES (1);
