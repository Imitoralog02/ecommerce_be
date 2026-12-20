CREATE SCHEMA inbox;
CREATE SCHEMA migration;

DROP VIEW public.notification_overview;
ALTER TABLE public.notifications SET SCHEMA inbox;
ALTER TABLE public.flash_notification_migrations SET SCHEMA migration;
