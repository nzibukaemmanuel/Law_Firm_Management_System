-- V55: one payment from a client can be shared over several of their invoices. Each invoice gets its own payment row (so
-- balances, receipts and reversals work as before); rows that came from the same money share a group.
ALTER TABLE payments ADD COLUMN split_group UUID;
CREATE INDEX ix_payments_split_group ON payments (split_group) WHERE split_group IS NOT NULL;
