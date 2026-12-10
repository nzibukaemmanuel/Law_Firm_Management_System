-- V1: Identity, access control, audit and system settings baseline.
-- Conventions: UUID public ids, UTC timestamps (timestamptz), snake_case.

CREATE TABLE permissions (
    id          UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    code        VARCHAR(100) NOT NULL UNIQUE,   -- e.g. MATTER_READ
    module      VARCHAR(60)  NOT NULL,
    description VARCHAR(255)
);

CREATE TABLE roles (
    id          UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    code        VARCHAR(60)  NOT NULL UNIQUE,   -- e.g. LAWYER
    name        VARCHAR(100) NOT NULL,
    description VARCHAR(255),
    system_role BOOLEAN      NOT NULL DEFAULT FALSE,
    created_at  TIMESTAMPTZ  NOT NULL DEFAULT now()
);

CREATE TABLE role_permissions (
    role_id       UUID NOT NULL REFERENCES roles(id) ON DELETE CASCADE,
    permission_id UUID NOT NULL REFERENCES permissions(id) ON DELETE CASCADE,
    PRIMARY KEY (role_id, permission_id)
);

CREATE TABLE users (
    id                    UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    email                 VARCHAR(254) NOT NULL,
    password_hash         VARCHAR(255) NOT NULL,
    full_name             VARCHAR(150) NOT NULL,
    phone                 VARCHAR(30),
    status                VARCHAR(20)  NOT NULL DEFAULT 'ACTIVE'
                          CHECK (status IN ('PENDING','ACTIVE','LOCKED','DISABLED')),
    mfa_enabled           BOOLEAN      NOT NULL DEFAULT FALSE,
    mfa_secret_encrypted  VARCHAR(255),
    failed_login_attempts INT          NOT NULL DEFAULT 0,
    locked_until          TIMESTAMPTZ,
    last_login_at         TIMESTAMPTZ,
    created_at            TIMESTAMPTZ  NOT NULL DEFAULT now(),
    updated_at            TIMESTAMPTZ  NOT NULL DEFAULT now()
);
CREATE UNIQUE INDEX ux_users_email_lower ON users (lower(email));

CREATE TABLE user_roles (
    user_id UUID NOT NULL REFERENCES users(id) ON DELETE CASCADE,
    role_id UUID NOT NULL REFERENCES roles(id) ON DELETE RESTRICT,
    PRIMARY KEY (user_id, role_id)
);

CREATE TABLE refresh_tokens (
    id                UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    user_id           UUID         NOT NULL REFERENCES users(id) ON DELETE CASCADE,
    token_hash        VARCHAR(128) NOT NULL UNIQUE,   -- only a hash is stored
    family_id         UUID         NOT NULL,          -- rotation / reuse detection
    expires_at        TIMESTAMPTZ  NOT NULL,
    revoked_at        TIMESTAMPTZ,
    created_at        TIMESTAMPTZ  NOT NULL DEFAULT now(),
    created_ip        VARCHAR(45),
    user_agent        VARCHAR(255)
);
CREATE INDEX ix_refresh_tokens_user ON refresh_tokens (user_id);

CREATE TABLE audit_log (
    id             BIGINT GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    occurred_at    TIMESTAMPTZ  NOT NULL DEFAULT now(),
    actor_user_id  UUID,
    actor_email    VARCHAR(254),
    action         VARCHAR(100) NOT NULL,
    entity_type    VARCHAR(60),
    entity_id      VARCHAR(64),
    outcome        VARCHAR(20)  NOT NULL DEFAULT 'SUCCESS',
    ip_address     VARCHAR(45),
    correlation_id VARCHAR(64),
    details        JSONB
);
CREATE INDEX ix_audit_log_time ON audit_log (occurred_at DESC);
CREATE INDEX ix_audit_log_actor ON audit_log (actor_user_id, occurred_at DESC);
CREATE INDEX ix_audit_log_entity ON audit_log (entity_type, entity_id);

-- Audit logs are append-only: block UPDATE and DELETE at the database level.
CREATE FUNCTION audit_log_immutable() RETURNS trigger AS $$
BEGIN
    RAISE EXCEPTION 'audit_log is append-only';
END;
$$ LANGUAGE plpgsql;

CREATE TRIGGER trg_audit_log_no_update
    BEFORE UPDATE OR DELETE ON audit_log
    FOR EACH ROW EXECUTE FUNCTION audit_log_immutable();

CREATE TABLE system_settings (
    key         VARCHAR(100) PRIMARY KEY,
    value       TEXT        NOT NULL,
    description VARCHAR(255),
    updated_at  TIMESTAMPTZ NOT NULL DEFAULT now()
);

-- Initial system roles (permissions are seeded in Phase 2 with the RBAC engine).
INSERT INTO roles (code, name, description, system_role) VALUES
 ('MANAGING_PARTNER','Managing Partner','Firm-wide oversight and reporting', TRUE),
 ('ADMINISTRATOR','Administrator','Users, departments and system configuration', TRUE),
 ('LAWYER','Lawyer','Assigned or authorized matters', TRUE),
 ('RECEPTIONIST','Receptionist','Client intake and appointments', TRUE),
 ('ACCOUNTANT','Accountant','Billing, payments and expenses', TRUE),
 ('CLIENT','Client','Client portal access to own records', TRUE);
