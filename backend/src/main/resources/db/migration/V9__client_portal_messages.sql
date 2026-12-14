-- V9: client portal accounts, secure messages and the client communication log.

INSERT INTO permissions (code, module, description) VALUES
 ('PORTAL_MANAGE', 'PORTAL', 'Give clients portal access and message them');
INSERT INTO role_permissions (role_id, permission_id)
SELECT r.id, p.id FROM roles r JOIN permissions p ON p.code = 'PORTAL_MANAGE'
WHERE r.code IN ('ADMINISTRATOR', 'LAWYER');

-- A portal user belongs to exactly one client. The client is ALWAYS taken from here, never from the request.
CREATE TABLE client_users (
    user_id    UUID PRIMARY KEY REFERENCES users(id),
    client_id  UUID NOT NULL REFERENCES clients(id),
    created_by UUID NOT NULL REFERENCES users(id),
    created_at TIMESTAMPTZ NOT NULL DEFAULT now()
);
CREATE INDEX ix_client_users_client ON client_users (client_id);

CREATE TABLE messages (
    id             UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    client_id      UUID        NOT NULL REFERENCES clients(id),
    matter_id      UUID REFERENCES matters(id),
    sender_user_id UUID        NOT NULL REFERENCES users(id),
    sender_kind    VARCHAR(10) NOT NULL CHECK (sender_kind IN ('STAFF','CLIENT')),
    body           VARCHAR(4000) NOT NULL,
    created_at     TIMESTAMPTZ NOT NULL DEFAULT now(),
    read_at        TIMESTAMPTZ
);
CREATE INDEX ix_messages_client ON messages (client_id, created_at);

CREATE TABLE communication_log (
    id          UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    client_id   UUID        NOT NULL REFERENCES clients(id),
    matter_id   UUID REFERENCES matters(id),
    channel     VARCHAR(12) NOT NULL CHECK (channel IN ('CALL','MEETING','EMAIL','LETTER','SMS','OTHER')),
    direction   VARCHAR(10) NOT NULL CHECK (direction IN ('INBOUND','OUTBOUND')),
    summary     VARCHAR(2000) NOT NULL,
    occurred_at TIMESTAMPTZ NOT NULL,
    logged_by   UUID        NOT NULL REFERENCES users(id),
    created_at  TIMESTAMPTZ NOT NULL DEFAULT now()
);
CREATE INDEX ix_communication_log_client ON communication_log (client_id, occurred_at DESC);
