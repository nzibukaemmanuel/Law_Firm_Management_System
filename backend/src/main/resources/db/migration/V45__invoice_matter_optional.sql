-- An invoice belongs to a client. The matter is now optional: an invoice can cover a client's work in general
-- (for example an initial or retainer fee), or point at one matter when it bills that matter's time and expenses.
ALTER TABLE invoices ALTER COLUMN matter_id DROP NOT NULL;
