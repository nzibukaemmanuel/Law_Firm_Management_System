-- V49: proof of a payment (a bank slip, a Mobile Money screenshot) kept with the payment. The file is stored like any
-- private file; this row only points to it.
CREATE TABLE payment_proofs (
    id            UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    payment_id    UUID         NOT NULL REFERENCES payments (id),
    filename      VARCHAR(255) NOT NULL,
    content_type  VARCHAR(100) NOT NULL,
    size_bytes    BIGINT       NOT NULL,
    sha256        VARCHAR(64)  NOT NULL,
    storage_key   VARCHAR(200) NOT NULL,
    uploaded_by   UUID         NOT NULL REFERENCES users (id),
    uploaded_at   TIMESTAMPTZ  NOT NULL DEFAULT now()
);
CREATE INDEX idx_payment_proofs_payment ON payment_proofs (payment_id);
