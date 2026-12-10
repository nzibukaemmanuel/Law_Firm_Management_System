-- V3: clients, departments, matter categories, reference sequences.

CREATE EXTENSION IF NOT EXISTS pg_trgm;

CREATE SEQUENCE client_ref_seq START 1;
CREATE SEQUENCE matter_ref_seq START 1;
CREATE SEQUENCE conflict_ref_seq START 1;

CREATE TABLE clients (
    id                  UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    reference           VARCHAR(20)  NOT NULL UNIQUE,
    client_type         VARCHAR(12)  NOT NULL CHECK (client_type IN ('INDIVIDUAL', 'CORPORATE')),
    status              VARCHAR(10)  NOT NULL DEFAULT 'ACTIVE'
                        CHECK (status IN ('PROSPECT', 'ACTIVE', 'INACTIVE', 'ARCHIVED')),
    display_name        VARCHAR(200) NOT NULL,
    first_name          VARCHAR(100),
    last_name           VARCHAR(100),
    national_id         VARCHAR(40),
    date_of_birth       DATE,
    company_name        VARCHAR(200),
    registration_number VARCHAR(40),
    email               VARCHAR(254),
    phone               VARCHAR(30),
    address             VARCHAR(255),
    city                VARCHAR(100),
    country             VARCHAR(100) NOT NULL DEFAULT 'Rwanda',
    created_by          UUID REFERENCES users(id),
    created_at          TIMESTAMPTZ  NOT NULL DEFAULT now(),
    updated_at          TIMESTAMPTZ  NOT NULL DEFAULT now(),
    archived_at         TIMESTAMPTZ
);
CREATE INDEX ix_clients_status ON clients (status);
CREATE INDEX ix_clients_name_lower ON clients (lower(display_name));
CREATE INDEX ix_clients_name_trgm ON clients USING gin (lower(display_name) gin_trgm_ops);
CREATE INDEX ix_clients_national_id ON clients (lower(national_id)) WHERE national_id IS NOT NULL;
CREATE INDEX ix_clients_registration ON clients (lower(registration_number)) WHERE registration_number IS NOT NULL;
CREATE INDEX ix_clients_email ON clients (lower(email)) WHERE email IS NOT NULL;
CREATE INDEX ix_clients_phone ON clients (phone) WHERE phone IS NOT NULL;

CREATE TABLE client_contacts (
    id         UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    client_id  UUID         NOT NULL REFERENCES clients(id) ON DELETE CASCADE,
    full_name  VARCHAR(150) NOT NULL,
    position   VARCHAR(100),
    email      VARCHAR(254),
    phone      VARCHAR(30),
    is_primary BOOLEAN      NOT NULL DEFAULT FALSE
);
CREATE INDEX ix_client_contacts_client ON client_contacts (client_id);
CREATE INDEX ix_client_contacts_name_trgm ON client_contacts USING gin (lower(full_name) gin_trgm_ops);

CREATE TABLE departments (
    id         UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    code       VARCHAR(40)  NOT NULL UNIQUE,
    name       VARCHAR(120) NOT NULL UNIQUE,
    active     BOOLEAN      NOT NULL DEFAULT TRUE,
    created_at TIMESTAMPTZ  NOT NULL DEFAULT now()
);

CREATE TABLE matter_categories (
    id         UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    code       VARCHAR(40)  NOT NULL UNIQUE,
    name       VARCHAR(120) NOT NULL UNIQUE,
    active     BOOLEAN      NOT NULL DEFAULT TRUE,
    sort_order INT          NOT NULL DEFAULT 100
);

INSERT INTO matter_categories (code, name, sort_order) VALUES
 ('CIVIL_LITIGATION',        'Civil litigation',            10),
 ('CRIMINAL_LAW',            'Criminal law',                20),
 ('CORPORATE_COMMERCIAL',    'Corporate and commercial law', 30),
 ('EMPLOYMENT_LABOUR',       'Employment and labour law',   40),
 ('FAMILY_LAW',              'Family law',                  50),
 ('LAND_PROPERTY',           'Land and property law',       60),
 ('INTELLECTUAL_PROPERTY',   'Intellectual property',       70),
 ('TAX_LAW',                 'Tax law',                     80),
 ('CONTRACT_LAW',            'Contract law',                90),
 ('ALTERNATIVE_DISPUTE_RESOLUTION', 'Alternative dispute resolution', 100),
 ('OTHER',                   'Other',                      999);
