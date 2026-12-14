-- Highest TOTP time step already accepted for the user; a code for that step or an earlier one is refused.
ALTER TABLE users ADD COLUMN mfa_last_step BIGINT;
