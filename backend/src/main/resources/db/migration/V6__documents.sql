-- V6: documents. File bytes live in private storage (never in the database); only metadata is stored here.

CREATE TABLE document_categories (
    id         UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    code       VARCHAR(40)  NOT NULL UNIQUE,
    name       VARCHAR(120) NOT NULL UNIQUE,
    active     BOOLEAN      NOT NULL DEFAULT TRUE,
    sort_order INT          NOT NULL DEFAULT 100
);
INSERT INTO document_categories (code, name, sort_order) VALUES
 ('PLEADING',        'Pleadings and court filings', 10),
 ('COURT_ORDER',     'Court orders and judgments',  20),
 ('CONTRACT',        'Contracts and agreements',    30),
 ('CORRESPONDENCE',  'Correspondence',              40),
 ('EVIDENCE',        'Evidence',                    50),
 ('IDENTIFICATION',  'Identification and KYC',      60),
 ('RESEARCH',        'Legal research and opinions', 70),
 ('OTHER',           'Other',                      999);

-- Retention periods are set by the firm / counsel; none are seeded on purpose.
CREATE TABLE retention_policies (
    id              UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    code            VARCHAR(40)  NOT NULL UNIQUE,
    name            VARCHAR(120) NOT NULL UNIQUE,
    retention_years INT          NOT NULL CHECK (retention_years BETWEEN 1 AND 100),
    description     VARCHAR(500),
    active          BOOLEAN      NOT NULL DEFAULT TRUE
);

CREATE TABLE document_folders (
    id         UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    matter_id  UUID REFERENCES matters(id) ON DELETE CASCADE,
    client_id  UUID REFERENCES clients(id) ON DELETE CASCADE,
    parent_id  UUID REFERENCES document_folders(id) ON DELETE CASCADE,
    name       VARCHAR(120) NOT NULL,
    created_by UUID REFERENCES users(id),
    created_at TIMESTAMPTZ  NOT NULL DEFAULT now(),
    CHECK (matter_id IS NOT NULL OR client_id IS NOT NULL)
);
CREATE INDEX ix_document_folders_matter ON document_folders (matter_id);

CREATE TABLE documents (
    id                  UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    title               VARCHAR(250) NOT NULL,
    description         VARCHAR(1000),
    matter_id           UUID REFERENCES matters(id),
    client_id           UUID REFERENCES clients(id),
    category_id         UUID REFERENCES document_categories(id),
    folder_id           UUID REFERENCES document_folders(id) ON DELETE SET NULL,
    confidentiality     VARCHAR(20)  NOT NULL DEFAULT 'INTERNAL'
                        CHECK (confidentiality IN ('GENERAL','INTERNAL','CONFIDENTIAL','HIGHLY_CONFIDENTIAL')),
    status              VARCHAR(10)  NOT NULL DEFAULT 'ACTIVE' CHECK (status IN ('ACTIVE','ARCHIVED')),
    current_version_no  INT          NOT NULL DEFAULT 1,
    shared_with_client  BOOLEAN      NOT NULL DEFAULT FALSE,
    retention_policy_id UUID REFERENCES retention_policies(id),
    retention_until     DATE,
    created_by          UUID         NOT NULL REFERENCES users(id),
    created_at          TIMESTAMPTZ  NOT NULL DEFAULT now(),
    updated_at          TIMESTAMPTZ  NOT NULL DEFAULT now(),
    archived_at         TIMESTAMPTZ,
    CHECK (matter_id IS NOT NULL OR client_id IS NOT NULL)
);
CREATE INDEX ix_documents_matter ON documents (matter_id);
CREATE INDEX ix_documents_client ON documents (client_id);
CREATE INDEX ix_documents_title_lower ON documents (lower(title));

CREATE TABLE document_versions (
    id                UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    document_id       UUID         NOT NULL REFERENCES documents(id) ON DELETE CASCADE,
    version_no        INT          NOT NULL,
    storage_key       VARCHAR(200) NOT NULL UNIQUE,
    original_filename VARCHAR(255) NOT NULL,
    content_type      VARCHAR(120) NOT NULL,
    size_bytes        BIGINT       NOT NULL CHECK (size_bytes >= 0),
    sha256            VARCHAR(64)  NOT NULL,
    comment           VARCHAR(500),
    uploaded_by       UUID         NOT NULL REFERENCES users(id),
    uploaded_at       TIMESTAMPTZ  NOT NULL DEFAULT now(),
    UNIQUE (document_id, version_no)
);

-- Explicit per-user grants (required to open HIGHLY_CONFIDENTIAL documents beyond uploader / lead lawyer).
CREATE TABLE document_permissions (
    document_id UUID NOT NULL REFERENCES documents(id) ON DELETE CASCADE,
    user_id     UUID NOT NULL REFERENCES users(id),
    granted_by  UUID REFERENCES users(id),
    granted_at  TIMESTAMPTZ NOT NULL DEFAULT now(),
    PRIMARY KEY (document_id, user_id)
);

-- Who viewed / downloaded / changed which document. Append-only.
CREATE TABLE document_access_log (
    id          BIGINT GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    document_id UUID         NOT NULL REFERENCES documents(id) ON DELETE CASCADE,
    version_no  INT,
    user_id     UUID REFERENCES users(id),
    action      VARCHAR(20)  NOT NULL,
    ip_address  VARCHAR(45),
    occurred_at TIMESTAMPTZ  NOT NULL DEFAULT now()
);
CREATE INDEX ix_document_access_log_doc ON document_access_log (document_id, occurred_at DESC);

CREATE FUNCTION reject_modification() RETURNS trigger AS $$
BEGIN
    RAISE EXCEPTION '% is append-only', TG_TABLE_NAME;
END;
$$ LANGUAGE plpgsql;

CREATE TRIGGER trg_document_access_log_immutable
    BEFORE UPDATE ON document_access_log
    FOR EACH ROW EXECUTE FUNCTION reject_modification();

