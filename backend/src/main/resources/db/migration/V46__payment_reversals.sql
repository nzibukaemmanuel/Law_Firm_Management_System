-- V46: a payment keyed in by mistake can be reversed. The payment row is never edited or deleted; a reversal row
-- says it no longer counts, by whom, when and why.
CREATE TABLE payment_reversals (
    id          UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    payment_id  UUID         NOT NULL UNIQUE REFERENCES payments (id),
    reason      VARCHAR(500) NOT NULL,
    reversed_by UUID         NOT NULL REFERENCES users (id),
    reversed_at TIMESTAMPTZ  NOT NULL DEFAULT now()
);
