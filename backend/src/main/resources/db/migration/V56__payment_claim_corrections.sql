-- V56: a client whose payment report was turned down can correct it and send it again. The new report points at the one it corrects
-- (a report can be corrected once), so staff see what was wrong the first time.
ALTER TABLE payment_claims ADD COLUMN corrects_id UUID REFERENCES payment_claims (id);
CREATE UNIQUE INDEX uq_payment_claim_corrects ON payment_claims (corrects_id) WHERE corrects_id IS NOT NULL;
