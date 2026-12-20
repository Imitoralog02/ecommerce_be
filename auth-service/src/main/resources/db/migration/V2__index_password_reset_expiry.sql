-- AUTH: index password reset expiry.
-- Columns, keys and checks are grouped in CREATE TABLE for maintenance.
-- Uses the current Flyway schema (public locally).

-- INDEX: password_reset_challenges_expiry_idx
CREATE INDEX password_reset_challenges_expiry_idx ON password_reset_challenges USING btree (expires_at);
