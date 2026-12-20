CREATE SCHEMA ordering;
CREATE SCHEMA fulfillment;
CREATE SCHEMA promotion;
CREATE SCHEMA migration;

DROP VIEW public.order_overview;
DROP VIEW public.promotion_overview;
ALTER TABLE public.orders SET SCHEMA ordering;
ALTER TABLE public.order_items SET SCHEMA ordering;
ALTER TABLE public.order_fulfillment_events SET SCHEMA fulfillment;
ALTER TABLE public.promotions SET SCHEMA promotion;
ALTER TABLE public.promotion_claims SET SCHEMA promotion;
ALTER TABLE public.business_data_migrations SET SCHEMA migration;
ALTER FUNCTION public.set_order_item_owner_and_activity() SET SCHEMA ordering;
ALTER FUNCTION public.sync_order_item_activity() SET SCHEMA ordering;

CREATE OR REPLACE FUNCTION ordering.set_order_item_owner_and_activity() RETURNS trigger
LANGUAGE plpgsql AS $$
BEGIN
    SELECT user_id, status IN ('PENDING','CONFIRMED','PROCESSING','SHIPPED','DELIVERED')
    INTO NEW.user_id, NEW.active FROM ordering.orders WHERE id = NEW.order_id FOR SHARE;
    RETURN NEW;
END;
$$;

CREATE OR REPLACE FUNCTION ordering.sync_order_item_activity() RETURNS trigger
LANGUAGE plpgsql AS $$
BEGIN
    UPDATE ordering.order_items SET active = NEW.status IN ('PENDING','CONFIRMED','PROCESSING','SHIPPED','DELIVERED')
    WHERE order_id = NEW.id;
    RETURN NEW;
END;
$$;
