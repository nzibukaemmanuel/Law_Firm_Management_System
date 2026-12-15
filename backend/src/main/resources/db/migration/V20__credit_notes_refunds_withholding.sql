-- V20: credit notes, refunds and withholding tax on invoices. All recorded by hand; nothing here moves money.
--   credit note : reduces what the client owes on an issued invoice (never edits the invoice itself)
--   refund      : cash given back to the client when they have paid more than is now owed
--   withholding : tax the client held back and paid to the revenue authority; it settles part of the invoice
-- balance = total - credited - withheld - (paid - refunded), never below zero. Money is whole RWF.

CREATE SEQUENCE credit_note_seq START 1;

ALTER TABLE invoices DROP CONSTRAINT invoices_status_check;
ALTER TABLE invoices ADD CONSTRAINT invoices_status_check
    CHECK (status IN ('DRAFT','ISSUED','PARTIALLY_PAID','PAID','CREDITED','VOID'));
ALTER TABLE invoices
    ADD COLUMN credited_amount BIGINT NOT NULL DEFAULT 0 CHECK (credited_amount >= 0),
    ADD COLUMN withheld_amount BIGINT NOT NULL DEFAULT 0 CHECK (withheld_amount >= 0),
    ADD COLUMN refunded_amount BIGINT NOT NULL DEFAULT 0 CHECK (refunded_amount >= 0),
    ADD CONSTRAINT invoices_credit_within_total CHECK (credited_amount <= total),
    ADD CONSTRAINT invoices_refund_within_paid CHECK (refunded_amount <= paid_amount);
ALTER TABLE invoices ADD COLUMN balance BIGINT GENERATED ALWAYS AS
    (GREATEST(total - credited_amount - withheld_amount - (paid_amount - refunded_amount), 0)) STORED;

-- A payment can carry withholding tax (the client paid the net and kept the rest for the tax authority).
ALTER TABLE payments DROP CONSTRAINT payments_amount_check;
ALTER TABLE payments
    ADD COLUMN withheld_amount  BIGINT NOT NULL DEFAULT 0 CHECK (withheld_amount >= 0),
    ADD COLUMN wht_certificate  VARCHAR(100),
    ADD CONSTRAINT payments_something_settled CHECK (amount >= 0 AND (amount > 0 OR withheld_amount > 0));

CREATE TABLE credit_notes (
    id            UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    credit_number VARCHAR(30) NOT NULL UNIQUE,
    invoice_id    UUID        NOT NULL REFERENCES invoices(id),
    amount        BIGINT      NOT NULL CHECK (amount > 0),
    reason        VARCHAR(500) NOT NULL,
    created_by    UUID        NOT NULL REFERENCES users(id),
    created_at    TIMESTAMPTZ NOT NULL DEFAULT now()
);
CREATE INDEX ix_credit_notes_invoice ON credit_notes (invoice_id);

CREATE TABLE refunds (
    id              UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    invoice_id      UUID         NOT NULL REFERENCES invoices(id),
    amount          BIGINT       NOT NULL CHECK (amount > 0),
    method          VARCHAR(20)  NOT NULL CHECK (method IN ('CASH','BANK_TRANSFER','MOBILE_MONEY','CARD','CHEQUE')),
    reference       VARCHAR(100),
    refunded_on     DATE         NOT NULL,
    reason          VARCHAR(500) NOT NULL,
    idempotency_key VARCHAR(80)  NOT NULL UNIQUE,
    recorded_by     UUID         NOT NULL REFERENCES users(id),
    recorded_at     TIMESTAMPTZ  NOT NULL DEFAULT now()
);
CREATE INDEX ix_refunds_invoice ON refunds (invoice_id);

-- Like payments, these are append-only: a mistake is corrected by a further entry, never by editing history.
CREATE TRIGGER trg_credit_notes_no_change BEFORE UPDATE OR DELETE ON credit_notes
    FOR EACH ROW EXECUTE FUNCTION payments_immutable();
CREATE TRIGGER trg_refunds_no_change BEFORE UPDATE OR DELETE ON refunds
    FOR EACH ROW EXECUTE FUNCTION payments_immutable();
