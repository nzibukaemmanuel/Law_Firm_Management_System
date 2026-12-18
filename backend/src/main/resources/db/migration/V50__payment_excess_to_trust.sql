-- When a client pays more than an invoice needs, staff can keep the excess in the client's trust account.
-- The payment row records only what the invoice took; these columns say how much went to trust and which trust entry holds it.
ALTER TABLE payments ADD COLUMN excess_to_trust BIGINT NOT NULL DEFAULT 0 CHECK (excess_to_trust >= 0);
ALTER TABLE payments ADD COLUMN excess_trust_entry_id UUID REFERENCES trust_entries(id);
ALTER TABLE payments ADD CONSTRAINT ck_payments_excess_entry CHECK ((excess_to_trust > 0) = (excess_trust_entry_id IS NOT NULL));
