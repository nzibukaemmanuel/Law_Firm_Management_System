-- A client's "I have paid" with a receipt. A claim never changes the invoice: staff accept it, which records the real payment.
CREATE TABLE payment_claims (
    id              UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    invoice_id      UUID         NOT NULL REFERENCES invoices (id),
    client_id       UUID         NOT NULL REFERENCES clients (id),
    amount          BIGINT       NOT NULL CHECK (amount > 0),
    method          VARCHAR(20)  NOT NULL CHECK (method IN ('BANK_TRANSFER', 'MOBILE_MONEY', 'CASH_DEPOSIT')),
    reference       VARCHAR(100),
    paid_on         DATE         NOT NULL,
    receipt_name    VARCHAR(255) NOT NULL,
    receipt_type    VARCHAR(100) NOT NULL,
    receipt_size    BIGINT       NOT NULL,
    receipt_sha256  VARCHAR(64)  NOT NULL,
    storage_key     VARCHAR(200) NOT NULL,
    status          VARCHAR(10)  NOT NULL DEFAULT 'WAITING' CHECK (status IN ('WAITING', 'ACCEPTED', 'REJECTED')),
    reject_reason   VARCHAR(500),
    created_by      UUID         NOT NULL REFERENCES users (id),
    created_at      TIMESTAMPTZ  NOT NULL DEFAULT now(),
    decided_by      UUID REFERENCES users (id),
    decided_at      TIMESTAMPTZ
);
-- one open claim per invoice
CREATE UNIQUE INDEX uq_payment_claim_open ON payment_claims (invoice_id) WHERE status = 'WAITING';
CREATE INDEX idx_payment_claims_client ON payment_claims (client_id, created_at DESC);
CREATE INDEX idx_payment_claims_status ON payment_claims (status, created_at DESC);
