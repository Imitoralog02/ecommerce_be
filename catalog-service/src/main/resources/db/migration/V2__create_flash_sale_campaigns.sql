-- CATALOG: create flash sale campaigns.
-- Columns, keys and checks are grouped in CREATE TABLE for maintenance.
-- Uses the current Flyway schema (public locally).

-- Table: flash_sales
CREATE TABLE flash_sales (
    id TEXT NOT NULL,
    title TEXT NOT NULL,
    starts_at TIMESTAMPTZ NOT NULL,
    ends_at TIMESTAMPTZ NOT NULL,
    active BOOLEAN NOT NULL,
    CONSTRAINT flash_sales_check CHECK (ends_at > starts_at),
    CONSTRAINT flash_sales_pkey PRIMARY KEY (id)
);

CREATE INDEX flash_sales_active_window_idx ON flash_sales (starts_at, ends_at) WHERE active;

-- Table: flash_sale_offers
CREATE TABLE flash_sale_offers (
    campaign_id TEXT NOT NULL,
    product_id TEXT NOT NULL,
    "position" INTEGER NOT NULL,
    sale_price NUMERIC NOT NULL,
    quota INTEGER,
    CONSTRAINT flash_sale_offers_position_check CHECK ("position" >= 0),
    CONSTRAINT flash_sale_offers_quota_check CHECK ((quota >= 1) AND (quota <= 1000000)),
    CONSTRAINT flash_sale_offers_sale_price_check CHECK (sale_price > 0),
    CONSTRAINT flash_sale_offers_campaign_id_position_key UNIQUE (campaign_id, "position"),
    CONSTRAINT flash_sale_offers_pkey PRIMARY KEY (campaign_id, product_id),
    CONSTRAINT flash_sale_offers_campaign_id_fkey FOREIGN KEY (campaign_id) REFERENCES flash_sales(id) ON DELETE CASCADE
);

-- Import receipt: flash_notification_migrations
CREATE TABLE flash_notification_migrations (
    id TEXT NOT NULL,
    source_sha256 TEXT NOT NULL,
    imported_at TIMESTAMPTZ DEFAULT CURRENT_TIMESTAMP NOT NULL,
    CONSTRAINT flash_notification_migrations_pkey PRIMARY KEY (id)
);

-- FK CONSTRAINT: flash_sale_allocations flash_sale_allocation_offer_fk
ALTER TABLE ONLY flash_sale_allocations
    ADD CONSTRAINT flash_sale_allocation_offer_fk FOREIGN KEY (campaign_id, product_id) REFERENCES flash_sale_offers(campaign_id, product_id) NOT VALID;

-- Legacy allocations are validated after their parent offers are imported.
-- A fresh installation validates immediately and has the current final schema.
DO $$
BEGIN
    IF NOT EXISTS (SELECT 1 FROM flash_sale_allocations) THEN
        ALTER TABLE flash_sale_allocations VALIDATE CONSTRAINT flash_sale_allocation_offer_fk;
    END IF;
END;
$$;
