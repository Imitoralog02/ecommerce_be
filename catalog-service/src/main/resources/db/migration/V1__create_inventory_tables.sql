-- CATALOG: create inventory tables.
-- Columns, keys and checks are grouped in CREATE TABLE for maintenance.
-- Uses the current Flyway schema (public locally).

-- Table: flash_sale_allocations
CREATE TABLE flash_sale_allocations (
    id TEXT NOT NULL,
    campaign_id TEXT NOT NULL,
    product_id TEXT NOT NULL,
    capacity INTEGER NOT NULL,
    available INTEGER NOT NULL,
    CONSTRAINT flash_sale_allocations_capacity_check CHECK (capacity > 0),
    CONSTRAINT flash_sale_allocations_check CHECK ((available >= 0) AND (available <= capacity)),
    CONSTRAINT flash_sale_allocations_campaign_id_product_id_key UNIQUE (campaign_id, product_id),
    CONSTRAINT flash_sale_allocations_pkey PRIMARY KEY (id)
);

-- Table: flash_sale_reservations
CREATE TABLE flash_sale_reservations (
    allocation_id TEXT NOT NULL,
    order_id TEXT NOT NULL,
    quantity INTEGER NOT NULL,
    CONSTRAINT flash_sale_reservations_quantity_check CHECK (quantity > 0),
    CONSTRAINT flash_sale_reservations_pkey PRIMARY KEY (allocation_id, order_id),
    CONSTRAINT flash_sale_reservations_allocation_id_fkey FOREIGN KEY (allocation_id) REFERENCES flash_sale_allocations(id)
);

CREATE INDEX flash_sale_reservations_order_idx ON flash_sale_reservations (order_id);

-- Table: inventory_variants
CREATE TABLE inventory_variants (
    id TEXT NOT NULL,
    product_id TEXT NOT NULL,
    size TEXT NOT NULL,
    color TEXT NOT NULL,
    available INTEGER NOT NULL,
    CONSTRAINT inventory_variants_available_check CHECK (available >= 0),
    CONSTRAINT inventory_variants_pkey PRIMARY KEY (id),
    CONSTRAINT inventory_variants_product_id_size_color_key UNIQUE (product_id, size, color)
);

-- Table: inventory_reservations
CREATE TABLE inventory_reservations (
    variant_id TEXT NOT NULL,
    order_id TEXT NOT NULL,
    quantity INTEGER NOT NULL,
    CONSTRAINT inventory_reservations_quantity_check CHECK (quantity > 0),
    CONSTRAINT inventory_reservations_pkey PRIMARY KEY (variant_id, order_id),
    CONSTRAINT inventory_reservations_variant_id_fkey FOREIGN KEY (variant_id) REFERENCES inventory_variants(id)
);

CREATE INDEX inventory_reservations_order_idx ON inventory_reservations (order_id);

-- Import receipt: business_data_migrations
CREATE TABLE business_data_migrations (
    id TEXT NOT NULL,
    source_sha256 TEXT NOT NULL,
    imported_at TIMESTAMPTZ DEFAULT CURRENT_TIMESTAMP NOT NULL,
    CONSTRAINT business_data_migrations_pkey PRIMARY KEY (id)
);
