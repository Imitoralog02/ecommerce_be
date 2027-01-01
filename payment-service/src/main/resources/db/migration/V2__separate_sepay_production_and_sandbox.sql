-- All existing attempts/receipts are sandbox. Keep their old columns/IDs/values.
ALTER TABLE payment.attempts ADD COLUMN environment text NOT NULL DEFAULT 'SANDBOX' CHECK(environment IN ('SANDBOX','PRODUCTION'));
ALTER TABLE payment.webhook_receipts ADD COLUMN environment text NOT NULL DEFAULT 'SANDBOX' CHECK(environment IN ('SANDBOX','PRODUCTION'));
ALTER TABLE payment.attempts DROP CONSTRAINT attempts_provider_transaction_id_key;
ALTER TABLE payment.attempts ADD CONSTRAINT provider_transaction_per_environment UNIQUE(environment,provider_transaction_id);
ALTER TABLE payment.attempts ADD CONSTRAINT attempt_environment_identity UNIQUE(id,environment);
ALTER TABLE payment.webhook_receipts DROP CONSTRAINT webhook_receipts_pkey;
ALTER TABLE payment.webhook_receipts ADD PRIMARY KEY(environment,event_key);
ALTER TABLE payment.webhook_receipts ADD CONSTRAINT receipt_environment_matches_attempt FOREIGN KEY(attempt_id,environment) REFERENCES payment.attempts(id,environment);
ALTER TABLE payment.attempts ALTER COLUMN environment DROP DEFAULT;
ALTER TABLE payment.webhook_receipts ALTER COLUMN environment DROP DEFAULT;
COMMENT ON COLUMN payment.attempts.environment IS 'Immutable provider realm; sandbox history must never be queried/confirmed with Production credentials';
