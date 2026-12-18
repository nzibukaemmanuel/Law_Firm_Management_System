-- What the firm tells the client happens next on a matter, in plain words, with an optional date.
-- Written by staff for the client; never taken from internal notes.
ALTER TABLE matters ADD COLUMN client_next_step VARCHAR(300);
ALTER TABLE matters ADD COLUMN client_next_step_on DATE;
ALTER TABLE matters ADD CONSTRAINT ck_matters_next_step_date CHECK (client_next_step_on IS NULL OR client_next_step IS NOT NULL);
