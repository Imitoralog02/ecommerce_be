CREATE SCHEMA account;
CREATE SCHEMA session;
CREATE SCHEMA recovery;
CREATE SCHEMA migration;

DROP VIEW public.account_overview;
ALTER TABLE public.users SET SCHEMA account;
ALTER TABLE public.refresh_sessions SET SCHEMA session;
ALTER TABLE public.password_reset_challenges SET SCHEMA recovery;
ALTER TABLE public.business_data_migrations SET SCHEMA migration;
-- Flyway owns public.flyway_schema_history; applied migration history stays intact.
