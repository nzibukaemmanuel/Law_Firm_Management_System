-- V54: end-of-day reconciliation. At the close of a day the person who handles money counts what they actually hold for each
-- payment method and compares it with what the system says was received. One row per day and method; a closed day is never
-- edited (a later correction is a payment reversal, which shows on the day it is made).
CREATE TABLE daily_closes (
    id         UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    close_date DATE        NOT NULL,
    method     VARCHAR(20) NOT NULL CHECK (method IN ('CASH','BANK_TRANSFER','MOBILE_MONEY','CARD','CHEQUE')),
    expected   BIGINT      NOT NULL CHECK (expected >= 0),
    counted    BIGINT      NOT NULL CHECK (counted >= 0),
    difference BIGINT      NOT NULL,
    notes      VARCHAR(1000),
    closed_by  UUID        NOT NULL REFERENCES users (id),
    closed_at  TIMESTAMPTZ NOT NULL DEFAULT now(),
    UNIQUE (close_date, method)
);
CREATE INDEX ix_daily_closes_date ON daily_closes (close_date DESC);

CREATE FUNCTION daily_closes_immutable() RETURNS trigger AS $$
BEGIN RAISE EXCEPTION 'a closed day cannot be changed'; END; $$ LANGUAGE plpgsql;
CREATE TRIGGER trg_daily_closes_no_change BEFORE UPDATE OR DELETE ON daily_closes
    FOR EACH ROW EXECUTE FUNCTION daily_closes_immutable();
