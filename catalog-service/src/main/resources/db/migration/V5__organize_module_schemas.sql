CREATE SCHEMA product;
CREATE SCHEMA inventory;
CREATE SCHEMA flash_sale;
CREATE SCHEMA migration;

-- Old browsing helpers are replaced by module tables and ERDs. The runtime
-- product_details read model remains part of the product module.
DROP VIEW public.product_overview;
DROP VIEW public.category_overview;
DROP VIEW public.inventory_details;
DROP VIEW public.flash_sale_details;
ALTER TABLE public.products SET SCHEMA product;
ALTER TABLE public.product_sizes SET SCHEMA product;
ALTER TABLE public.product_colors SET SCHEMA product;
ALTER VIEW public.product_details SET SCHEMA product;
ALTER TABLE public.inventory_variants SET SCHEMA inventory;
ALTER TABLE public.inventory_reservations SET SCHEMA inventory;
ALTER TABLE public.flash_sales SET SCHEMA flash_sale;
ALTER TABLE public.flash_sale_offers SET SCHEMA flash_sale;
ALTER TABLE public.flash_sale_allocations SET SCHEMA flash_sale;
ALTER TABLE public.flash_sale_reservations SET SCHEMA flash_sale;
ALTER TABLE public.business_data_migrations SET SCHEMA migration;
ALTER TABLE public.flash_notification_migrations SET SCHEMA migration;
ALTER TABLE public.product_data_migrations SET SCHEMA migration;
