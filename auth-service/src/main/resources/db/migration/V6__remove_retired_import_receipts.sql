-- Legacy import receipts are retained in the verified pre-cleanup backup.
-- Flyway history remains the active source of migration provenance.
DROP TABLE migration.business_data_migrations;
DROP SCHEMA migration;
