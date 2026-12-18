-- V57: letter templates. Text with {{placeholders}} that the system fills from a matter (client, matter, lead lawyer,
-- firm, date). A filled template becomes a PDF document on the matter. Managed by whoever manages settings.
CREATE TABLE letter_templates (
    id          UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    name        VARCHAR(120)  NOT NULL,
    description VARCHAR(300),
    body        TEXT          NOT NULL CHECK (length(body) BETWEEN 1 AND 20000),
    active      BOOLEAN       NOT NULL DEFAULT TRUE,
    created_by  UUID          NOT NULL REFERENCES users(id),
    created_at  TIMESTAMPTZ   NOT NULL DEFAULT now(),
    updated_at  TIMESTAMPTZ   NOT NULL DEFAULT now()
);
CREATE UNIQUE INDEX ux_letter_templates_name ON letter_templates (lower(name));
