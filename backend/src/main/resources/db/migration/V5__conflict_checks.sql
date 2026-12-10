-- V5: conflict-of-interest checks. The system only FLAGS possible matches; a human records the decision.

CREATE TABLE conflict_checks (
    id            UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    reference     VARCHAR(20) NOT NULL UNIQUE,
    requested_by  UUID        NOT NULL REFERENCES users(id),
    client_id     UUID REFERENCES clients(id),
    matter_id     UUID REFERENCES matters(id),
    purpose       VARCHAR(300),
    status        VARCHAR(15) NOT NULL CHECK (status IN ('PENDING_REVIEW','NO_MATCHES','REVIEWED')),
    decision      VARCHAR(20) CHECK (decision IN ('NO_CONFLICT','CONFLICT_EXISTS','NEEDS_ESCALATION')),
    reviewed_by   UUID REFERENCES users(id),
    reviewed_at   TIMESTAMPTZ,
    review_notes  TEXT,
    created_at    TIMESTAMPTZ NOT NULL DEFAULT now()
);
CREATE INDEX ix_conflict_checks_requested_by ON conflict_checks (requested_by, created_at DESC);
CREATE INDEX ix_conflict_checks_status ON conflict_checks (status);

CREATE TABLE conflict_subjects (
    id         UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    check_id   UUID         NOT NULL REFERENCES conflict_checks(id) ON DELETE CASCADE,
    name       VARCHAR(200) NOT NULL,
    role       VARCHAR(25)  NOT NULL
               CHECK (role IN ('PROSPECTIVE_CLIENT','OPPOSING_PARTY','RELATED_ORGANIZATION','OTHER')),
    identifier VARCHAR(40)
);
CREATE INDEX ix_conflict_subjects_check ON conflict_subjects (check_id);

CREATE TABLE conflict_matches (
    id               UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    check_id         UUID         NOT NULL REFERENCES conflict_checks(id) ON DELETE CASCADE,
    subject_id       UUID         NOT NULL REFERENCES conflict_subjects(id) ON DELETE CASCADE,
    entity_type      VARCHAR(20)  NOT NULL CHECK (entity_type IN ('CLIENT','CLIENT_CONTACT','MATTER_PARTY')),
    entity_id        UUID         NOT NULL,
    matched_name     VARCHAR(200) NOT NULL,
    matched_field    VARCHAR(30)  NOT NULL,
    client_reference VARCHAR(20),
    matter_reference VARCHAR(20),
    score            NUMERIC(4,3) NOT NULL
);
CREATE INDEX ix_conflict_matches_check ON conflict_matches (check_id);

ALTER TABLE matters
    ADD CONSTRAINT fk_matters_conflict_check FOREIGN KEY (conflict_check_id) REFERENCES conflict_checks(id);
