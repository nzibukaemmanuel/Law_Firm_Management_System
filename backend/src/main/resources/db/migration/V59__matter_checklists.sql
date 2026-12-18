-- V59: matter checklists. A template is a named list of standard steps (title, due after N days, priority). Applying one to
-- a matter creates a task for each step, so a new matter of a known kind starts with its standard work already planned.
CREATE TABLE checklist_templates (
    id          UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    name        VARCHAR(120) NOT NULL,
    description VARCHAR(300),
    active      BOOLEAN      NOT NULL DEFAULT TRUE,
    created_by  UUID         NOT NULL REFERENCES users(id),
    created_at  TIMESTAMPTZ  NOT NULL DEFAULT now(),
    updated_at  TIMESTAMPTZ  NOT NULL DEFAULT now()
);
CREATE UNIQUE INDEX ux_checklist_templates_name ON checklist_templates (lower(name));

CREATE TABLE checklist_template_items (
    template_id UUID         NOT NULL REFERENCES checklist_templates(id) ON DELETE CASCADE,
    position    INT          NOT NULL,
    title       VARCHAR(200) NOT NULL,
    due_in_days INT CHECK (due_in_days IS NULL OR due_in_days BETWEEN 0 AND 730),
    priority    VARCHAR(10)  NOT NULL DEFAULT 'NORMAL' CHECK (priority IN ('LOW','NORMAL','HIGH','URGENT')),
    PRIMARY KEY (template_id, position)
);

-- which checklist was applied to which matter, so applying the same one twice is noticed
CREATE TABLE matter_checklist_runs (
    id          UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    matter_id   UUID        NOT NULL REFERENCES matters(id) ON DELETE CASCADE,
    template_id UUID        NOT NULL REFERENCES checklist_templates(id),
    task_count  INT         NOT NULL,
    applied_by  UUID        NOT NULL REFERENCES users(id),
    applied_at  TIMESTAMPTZ NOT NULL DEFAULT now()
);
CREATE INDEX ix_matter_checklist_runs_matter ON matter_checklist_runs (matter_id, applied_at);
