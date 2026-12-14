-- V8: time entries, expenses, invoices and payments. Money is whole Rwandan francs (RWF has no minor unit in use).

CREATE SEQUENCE invoice_number_seq START 1;

CREATE TABLE invoices (
    id             UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    invoice_number VARCHAR(30) UNIQUE,
    matter_id      UUID        NOT NULL REFERENCES matters(id),
    client_id      UUID        NOT NULL REFERENCES clients(id),
    status         VARCHAR(16) NOT NULL DEFAULT 'DRAFT'
                   CHECK (status IN ('DRAFT','ISSUED','PARTIALLY_PAID','PAID','VOID')),
    currency       CHAR(3)     NOT NULL DEFAULT 'RWF',
    tax_rate       NUMERIC(5,2) NOT NULL DEFAULT 0 CHECK (tax_rate >= 0 AND tax_rate <= 100),
    subtotal       BIGINT      NOT NULL DEFAULT 0 CHECK (subtotal >= 0),
    tax_amount     BIGINT      NOT NULL DEFAULT 0 CHECK (tax_amount >= 0),
    total          BIGINT      NOT NULL DEFAULT 0 CHECK (total >= 0),
    paid_amount    BIGINT      NOT NULL DEFAULT 0 CHECK (paid_amount >= 0),
    issued_on      DATE,
    due_date       DATE,
    notes          VARCHAR(1000),
    void_reason    VARCHAR(500),
    created_by     UUID        NOT NULL REFERENCES users(id),
    created_at     TIMESTAMPTZ NOT NULL DEFAULT now(),
    updated_at     TIMESTAMPTZ NOT NULL DEFAULT now(),
    CHECK (paid_amount <= total)
);
CREATE INDEX ix_invoices_matter ON invoices (matter_id);
CREATE INDEX ix_invoices_status ON invoices (status, due_date);

CREATE TABLE time_entries (
    id          UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    matter_id   UUID         NOT NULL REFERENCES matters(id),
    user_id     UUID         NOT NULL REFERENCES users(id),
    work_date   DATE         NOT NULL,
    hours       NUMERIC(4,2) NOT NULL CHECK (hours > 0 AND hours <= 24),
    hourly_rate BIGINT       NOT NULL CHECK (hourly_rate >= 0),
    billable    BOOLEAN      NOT NULL DEFAULT TRUE,
    description VARCHAR(500) NOT NULL,
    invoice_id  UUID REFERENCES invoices(id),
    created_at  TIMESTAMPTZ  NOT NULL DEFAULT now()
);
CREATE INDEX ix_time_entries_matter ON time_entries (matter_id);
CREATE INDEX ix_time_entries_user ON time_entries (user_id, work_date);

CREATE TABLE expenses (
    id          UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    matter_id   UUID REFERENCES matters(id),
    incurred_on DATE         NOT NULL,
    amount      BIGINT       NOT NULL CHECK (amount > 0),
    description VARCHAR(500) NOT NULL,
    billable    BOOLEAN      NOT NULL DEFAULT TRUE,
    invoice_id  UUID REFERENCES invoices(id),
    created_by  UUID         NOT NULL REFERENCES users(id),
    created_at  TIMESTAMPTZ  NOT NULL DEFAULT now()
);
CREATE INDEX ix_expenses_matter ON expenses (matter_id);

CREATE TABLE invoice_items (
    id          UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    invoice_id  UUID         NOT NULL REFERENCES invoices(id) ON DELETE CASCADE,
    line_no     INT          NOT NULL,
    description VARCHAR(500) NOT NULL,
    quantity    NUMERIC(8,2) NOT NULL CHECK (quantity > 0),
    unit_amount BIGINT       NOT NULL CHECK (unit_amount >= 0),
    amount      BIGINT       NOT NULL CHECK (amount >= 0),
    UNIQUE (invoice_id, line_no)
);

-- Payments are append-only. The idempotency key makes a retried request safe: it can never record twice.
CREATE TABLE payments (
    id              UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    invoice_id      UUID         NOT NULL REFERENCES invoices(id),
    amount          BIGINT       NOT NULL CHECK (amount > 0),
    method          VARCHAR(20)  NOT NULL CHECK (method IN ('CASH','BANK_TRANSFER','MOBILE_MONEY','CARD','CHEQUE')),
    reference       VARCHAR(100),
    paid_on         DATE         NOT NULL,
    idempotency_key VARCHAR(80)  NOT NULL UNIQUE,
    recorded_by     UUID         NOT NULL REFERENCES users(id),
    recorded_at     TIMESTAMPTZ  NOT NULL DEFAULT now()
);
CREATE INDEX ix_payments_invoice ON payments (invoice_id);

CREATE FUNCTION payments_immutable() RETURNS trigger AS $$
BEGIN RAISE EXCEPTION 'payments are append-only'; END; $$ LANGUAGE plpgsql;
CREATE TRIGGER trg_payments_no_change BEFORE UPDATE OR DELETE ON payments
    FOR EACH ROW EXECUTE FUNCTION payments_immutable();
