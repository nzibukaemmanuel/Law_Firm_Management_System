-- V4: legal matters, parties, assignments, status history, timeline events, permissions.

CREATE TABLE matters (
    id                UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    reference         VARCHAR(20)  NOT NULL UNIQUE,
    title             VARCHAR(250) NOT NULL,
    description       TEXT,
    category_id       UUID         NOT NULL REFERENCES matter_categories(id),
    client_id         UUID         NOT NULL REFERENCES clients(id),
    status            VARCHAR(15)  NOT NULL DEFAULT 'NEW'
                      CHECK (status IN ('NEW','UNDER_REVIEW','ACTIVE','PENDING','ON_HOLD','CLOSED','ARCHIVED')),
    priority          VARCHAR(10)  NOT NULL DEFAULT 'MEDIUM' CHECK (priority IN ('LOW','MEDIUM','HIGH','URGENT')),
    department_id     UUID REFERENCES departments(id),
    court             VARCHAR(200),
    jurisdiction      VARCHAR(200),
    case_number       VARCHAR(80),
    opened_on         DATE         NOT NULL DEFAULT CURRENT_DATE,
    closed_on         DATE,
    closure_reason    VARCHAR(500),
    conflict_check_id UUID,
    created_by        UUID REFERENCES users(id),
    created_at        TIMESTAMPTZ  NOT NULL DEFAULT now(),
    updated_at        TIMESTAMPTZ  NOT NULL DEFAULT now()
);
CREATE INDEX ix_matters_client ON matters (client_id);
CREATE INDEX ix_matters_status ON matters (status);
CREATE INDEX ix_matters_category ON matters (category_id);
CREATE INDEX ix_matters_title_lower ON matters (lower(title));

CREATE TABLE matter_parties (
    id          UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    matter_id   UUID         NOT NULL REFERENCES matters(id) ON DELETE CASCADE,
    party_type  VARCHAR(25)  NOT NULL
                CHECK (party_type IN ('OPPOSING_PARTY','RELATED_ORGANIZATION','WITNESS','OPPOSING_COUNSEL','OTHER')),
    name        VARCHAR(200) NOT NULL,
    description VARCHAR(500),
    email       VARCHAR(254),
    phone       VARCHAR(30),
    created_at  TIMESTAMPTZ  NOT NULL DEFAULT now()
);
CREATE INDEX ix_matter_parties_matter ON matter_parties (matter_id);
CREATE INDEX ix_matter_parties_name_trgm ON matter_parties USING gin (lower(name) gin_trgm_ops);

CREATE TABLE matter_assignments (
    id          UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    matter_id   UUID        NOT NULL REFERENCES matters(id) ON DELETE CASCADE,
    user_id     UUID        NOT NULL REFERENCES users(id),
    role        VARCHAR(12) NOT NULL CHECK (role IN ('LEAD','SUPPORTING')),
    assigned_by UUID REFERENCES users(id),
    assigned_at TIMESTAMPTZ NOT NULL DEFAULT now(),
    UNIQUE (matter_id, user_id)
);
-- exactly one lead lawyer per matter
CREATE UNIQUE INDEX ux_matter_one_lead ON matter_assignments (matter_id) WHERE role = 'LEAD';
CREATE INDEX ix_matter_assignments_user ON matter_assignments (user_id);

CREATE TABLE matter_status_history (
    id         UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    matter_id  UUID        NOT NULL REFERENCES matters(id) ON DELETE CASCADE,
    from_status VARCHAR(15),
    to_status  VARCHAR(15) NOT NULL,
    reason     VARCHAR(500),
    changed_by UUID REFERENCES users(id),
    changed_at TIMESTAMPTZ NOT NULL DEFAULT now()
);
CREATE INDEX ix_matter_status_history_matter ON matter_status_history (matter_id, changed_at DESC);

-- Timeline entries: proceedings, outcomes, milestones, notes. Privileged entries need LEGAL_NOTES_READ.
CREATE TABLE matter_events (
    id          UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    matter_id   UUID         NOT NULL REFERENCES matters(id) ON DELETE CASCADE,
    event_type  VARCHAR(15)  NOT NULL CHECK (event_type IN ('NOTE','PROCEEDING','OUTCOME','MILESTONE','FILING')),
    title       VARCHAR(250) NOT NULL,
    body        TEXT,
    event_date  DATE         NOT NULL DEFAULT CURRENT_DATE,
    privileged  BOOLEAN      NOT NULL DEFAULT TRUE,
    created_by  UUID REFERENCES users(id),
    created_at  TIMESTAMPTZ  NOT NULL DEFAULT now()
);
CREATE INDEX ix_matter_events_matter ON matter_events (matter_id, event_date DESC);

INSERT INTO permissions (code, module, description) VALUES
 ('LEGAL_NOTES_READ',  'MATTERS', 'View privileged legal notes and strategy on matters'),
 ('LEGAL_NOTES_WRITE', 'MATTERS', 'Record privileged legal notes and proceedings'),
 ('CLIENT_IMPORT',     'CLIENTS', 'Import clients from approved Excel migration files');

INSERT INTO role_permissions (role_id, permission_id)
SELECT r.id, p.id FROM roles r JOIN permissions p ON p.code = ANY (
  CASE r.code
    WHEN 'LAWYER'           THEN ARRAY['LEGAL_NOTES_READ','LEGAL_NOTES_WRITE']
    WHEN 'MANAGING_PARTNER' THEN ARRAY['LEGAL_NOTES_READ','CLIENT_ARCHIVE']
    WHEN 'ADMINISTRATOR'    THEN ARRAY['CLIENT_IMPORT']
    ELSE ARRAY[]::text[]
  END);
