CREATE SCHEMA customer;
CREATE SCHEMA address;
CREATE SCHEMA wishlist;
CREATE SCHEMA migration;

DROP VIEW public.customer_overview;
-- Shared per-customer lock/parent supports address and wishlist concurrency.
ALTER TABLE public.customer_users SET SCHEMA customer;
ALTER TABLE public.shipping_addresses SET SCHEMA address;
ALTER TABLE public.wishlist_items SET SCHEMA wishlist;
ALTER TABLE public.business_data_migrations SET SCHEMA migration;
