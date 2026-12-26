CREATE SCHEMA IF NOT EXISTS reporting;
CREATE TABLE reporting.test_accounts (
    user_id TEXT PRIMARY KEY,
    reason TEXT NOT NULL CHECK (length(btrim(reason)) BETWEEN 3 AND 500),
    classified_by TEXT NOT NULL CHECK (length(btrim(classified_by)) BETWEEN 3 AND 200),
    classified_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP
);
COMMENT ON TABLE reporting.test_accounts IS 'Explicit maintenance classification only; never inferred from names or email patterns. Business records and audit remain intact.';
