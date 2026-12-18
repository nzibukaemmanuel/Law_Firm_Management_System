-- V58: an optional fee budget on a matter, in whole RWF. Work invoiced plus billable work not yet invoiced is compared
-- with it; the lead lawyer and the managing partners are told once when 80% and once when 100% is reached.
ALTER TABLE matters ADD COLUMN fee_budget BIGINT CHECK (fee_budget IS NULL OR fee_budget > 0);

CREATE TABLE matter_budget_alerts (
    matter_id UUID        NOT NULL REFERENCES matters(id) ON DELETE CASCADE,
    level     INT         NOT NULL CHECK (level IN (80, 100)),
    sent_at   TIMESTAMPTZ NOT NULL DEFAULT now(),
    PRIMARY KEY (matter_id, level)
);
