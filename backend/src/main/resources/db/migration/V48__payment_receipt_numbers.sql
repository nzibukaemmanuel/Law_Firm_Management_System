-- V48: every payment gets a receipt number (REC-2026-0001), given by the database so no way of recording a payment can miss it.
CREATE SEQUENCE receipt_seq;
ALTER TABLE payments ADD COLUMN receipt_number VARCHAR(20);
-- Payments are append-only (trigger), so the numbering of the rows that already exist must switch it off for this one step.
ALTER TABLE payments DISABLE TRIGGER trg_payments_no_change;
UPDATE payments p SET receipt_number = 'REC-' || to_char(p.recorded_at, 'YYYY') || '-' || lpad(x.rn::text, 4, '0')
FROM (SELECT id, row_number() OVER (ORDER BY recorded_at, id) AS rn FROM payments) x WHERE x.id = p.id;
ALTER TABLE payments ENABLE TRIGGER trg_payments_no_change;
SELECT setval('receipt_seq', greatest((SELECT count(*) FROM payments), 1), (SELECT count(*) > 0 FROM payments));
ALTER TABLE payments ALTER COLUMN receipt_number SET DEFAULT
    ('REC-' || to_char(now(), 'YYYY') || '-' || lpad(nextval('receipt_seq')::text, 4, '0'));
ALTER TABLE payments ALTER COLUMN receipt_number SET NOT NULL;
ALTER TABLE payments ADD CONSTRAINT uq_payments_receipt_number UNIQUE (receipt_number);
