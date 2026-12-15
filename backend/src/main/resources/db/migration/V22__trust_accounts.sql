-- V22: client trust money. A record-keeping ledger only: it never moves money, and it does not replace the firm's
-- own obligations under the rules that govern client accounts. Whole RWF; entries are append-only.

INSERT INTO permissions (code, module, description) VALUES
 ('TRUST_READ',      'TRUST', 'View client trust balances and ledgers'),
 ('TRUST_WRITE',     'TRUST', 'Record trust deposits and request withdrawals, transfers and reversals'),
 ('TRUST_RECONCILE', 'TRUST', 'Record the monthly bank reconciliation of trust money');
INSERT INTO role_permissions (role_id, permission_id)
SELECT r.id, p.id FROM roles r JOIN permissions p ON p.code = 'TRUST_READ'
WHERE r.code IN ('ADMINISTRATOR', 'MANAGING_PARTNER', 'ACCOUNTANT');
INSERT INTO role_permissions (role_id, permission_id)
SELECT r.id, p.id FROM roles r JOIN permissions p ON p.code = 'TRUST_WRITE'
WHERE r.code IN ('ADMINISTRATOR', 'ACCOUNTANT');
INSERT INTO role_permissions (role_id, permission_id)
SELECT r.id, p.id FROM roles r JOIN permissions p ON p.code = 'TRUST_RECONCILE'
WHERE r.code IN ('ADMINISTRATOR', 'MANAGING_PARTNER', 'ACCOUNTANT');

-- One balance per client, changed only under a row lock. The CHECK means the database itself refuses an overdrawn ledger.
CREATE TABLE trust_accounts (
    client_id  UUID PRIMARY KEY REFERENCES clients(id),
    balance    BIGINT      NOT NULL DEFAULT 0 CHECK (balance >= 0),
    updated_at TIMESTAMPTZ NOT NULL DEFAULT now()
);

-- signed_amount is positive for money in, negative for money out; kind says why.
CREATE TABLE trust_entries (
    id               UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    client_id        UUID         NOT NULL REFERENCES clients(id),
    matter_id        UUID REFERENCES matters(id),
    kind             VARCHAR(20)  NOT NULL CHECK (kind IN ('DEPOSIT','WITHDRAWAL','INVOICE_TRANSFER','REVERSAL')),
    signed_amount    BIGINT       NOT NULL CHECK (signed_amount <> 0),
    method           VARCHAR(20)  CHECK (method IN ('CASH','BANK_TRANSFER','MOBILE_MONEY','CARD','CHEQUE')),
    reference        VARCHAR(100),
    description      VARCHAR(500) NOT NULL,
    entry_date       DATE         NOT NULL,
    invoice_id       UUID REFERENCES invoices(id),
    reverses_id      UUID UNIQUE REFERENCES trust_entries(id),   -- an entry can be reversed once
    idempotency_key  VARCHAR(80)  UNIQUE,
    recorded_by      UUID         NOT NULL REFERENCES users(id),
    created_at       TIMESTAMPTZ  NOT NULL DEFAULT now(),
    CHECK ((kind = 'DEPOSIT' AND signed_amount > 0) OR (kind IN ('WITHDRAWAL','INVOICE_TRANSFER') AND signed_amount < 0) OR kind = 'REVERSAL'),
    CHECK ((kind = 'INVOICE_TRANSFER') = (invoice_id IS NOT NULL)),
    CHECK ((kind = 'REVERSAL') = (reverses_id IS NOT NULL))
);
CREATE INDEX ix_trust_entries_client ON trust_entries (client_id, entry_date, created_at);
CREATE INDEX ix_trust_entries_date ON trust_entries (entry_date);

-- Like payments, history is never edited: a mistake is corrected by a reversing entry.
CREATE TRIGGER trg_trust_entries_no_change BEFORE UPDATE OR DELETE ON trust_entries
    FOR EACH ROW EXECUTE FUNCTION payments_immutable();

-- The accountant records the bank statement balance; the system compares it with the ledgers as at the same date.
CREATE TABLE trust_reconciliations (
    id            UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    period_end    DATE         NOT NULL,
    bank_balance  BIGINT       NOT NULL CHECK (bank_balance >= 0),
    ledger_total  BIGINT       NOT NULL CHECK (ledger_total >= 0),
    difference    BIGINT       NOT NULL,
    notes         VARCHAR(1000),
    recorded_by   UUID         NOT NULL REFERENCES users(id),
    created_at    TIMESTAMPTZ  NOT NULL DEFAULT now()
);
CREATE INDEX ix_trust_reconciliations_period ON trust_reconciliations (period_end DESC, created_at DESC);
CREATE TRIGGER trg_trust_reconciliations_no_change BEFORE UPDATE OR DELETE ON trust_reconciliations
    FOR EACH ROW EXECUTE FUNCTION payments_immutable();

-- Trust money can pay an invoice, which shows as a payment by method TRUST; and these actions wait for approval.
ALTER TABLE payments DROP CONSTRAINT payments_method_check;
ALTER TABLE payments ADD CONSTRAINT payments_method_check
    CHECK (method IN ('CASH','BANK_TRANSFER','MOBILE_MONEY','CARD','CHEQUE','TRUST'));
ALTER TABLE approval_requests DROP CONSTRAINT approval_requests_action_check;
ALTER TABLE approval_requests ADD CONSTRAINT approval_requests_action_check
    CHECK (action IN ('CREDIT_NOTE','REFUND','INVOICE_VOID','TRUST_WITHDRAWAL','TRUST_TRANSFER','TRUST_REVERSAL'));
