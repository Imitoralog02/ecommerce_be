-- CUSTOMER: create customer tables.
-- Columns, keys and checks are grouped in CREATE TABLE for maintenance.
-- Uses the current Flyway schema (public locally).

-- Table: customer_users
CREATE TABLE customer_users (
    user_id TEXT NOT NULL,
    CONSTRAINT customer_users_pkey PRIMARY KEY (user_id)
);

-- Table: shipping_addresses
CREATE TABLE shipping_addresses (
    id TEXT NOT NULL,
    user_id TEXT NOT NULL,
    recipient_name TEXT NOT NULL,
    phone_number TEXT NOT NULL,
    street_address TEXT NOT NULL,
    ward TEXT DEFAULT '' NOT NULL,
    district TEXT DEFAULT '' NOT NULL,
    city TEXT NOT NULL,
    is_default BOOLEAN DEFAULT FALSE NOT NULL,
    label TEXT NOT NULL,
    created_at TIMESTAMPTZ NOT NULL,
    updated_at TIMESTAMPTZ NOT NULL,
    CONSTRAINT shipping_addresses_pkey PRIMARY KEY (id),
    CONSTRAINT shipping_addresses_user_id_fkey FOREIGN KEY (user_id) REFERENCES customer_users(user_id)
);

CREATE INDEX addresses_user_created_idx ON shipping_addresses (user_id, created_at DESC);

CREATE UNIQUE INDEX unique_default_address_per_user ON shipping_addresses (user_id) WHERE is_default;

-- Table: wishlist_items
CREATE TABLE wishlist_items (
    user_id TEXT NOT NULL,
    product_id TEXT NOT NULL,
    added_at TIMESTAMPTZ NOT NULL,
    CONSTRAINT wishlist_items_pkey PRIMARY KEY (user_id, product_id),
    CONSTRAINT wishlist_items_user_id_fkey FOREIGN KEY (user_id) REFERENCES customer_users(user_id)
);

CREATE INDEX wishlist_user_added_idx ON wishlist_items (user_id, added_at DESC);

-- Import receipt: business_data_migrations
CREATE TABLE business_data_migrations (
    id TEXT NOT NULL,
    source_sha256 TEXT NOT NULL,
    imported_at TIMESTAMPTZ DEFAULT CURRENT_TIMESTAMP NOT NULL,
    CONSTRAINT business_data_migrations_pkey PRIMARY KEY (id)
);
