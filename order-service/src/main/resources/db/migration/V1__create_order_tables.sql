-- ORDER: create order tables.
-- Columns, keys and checks are grouped in CREATE TABLE for maintenance.
-- Uses the current Flyway schema (public locally).

-- Table: orders
CREATE TABLE orders (
    id TEXT NOT NULL,
    user_id TEXT NOT NULL,
    status TEXT NOT NULL,
    inventory_state TEXT,
    subtotal NUMERIC NOT NULL,
    shipping_fee NUMERIC NOT NULL,
    discount NUMERIC NOT NULL,
    total NUMERIC NOT NULL,
    shipping_type TEXT,
    payment_type TEXT,
    recipient_name TEXT,
    phone TEXT,
    address_line TEXT,
    request_fingerprint TEXT,
    inventory_claimed_until TIMESTAMPTZ,
    cart_cleared_at TIMESTAMPTZ,
    event_published_at TIMESTAMPTZ,
    cancel_event_published_at TIMESTAMPTZ,
    fulfillment_event_published_at TIMESTAMPTZ,
    tracking_number TEXT,
    estimated_delivery TEXT,
    created_at TIMESTAMPTZ NOT NULL,
    updated_at TIMESTAMPTZ NOT NULL,
    coupon_code TEXT,
    inventory_claim_id TEXT,
    CONSTRAINT orders_discount_check CHECK (discount >= 0),
    CONSTRAINT orders_inventory_state_check CHECK (inventory_state IN ('PENDING', 'RESERVED', 'RELEASE_PENDING', 'RELEASED', 'REJECTED', 'FINALIZED')),
    CONSTRAINT orders_shipping_fee_check CHECK (shipping_fee >= 0),
    CONSTRAINT orders_status_check CHECK (status IN ('PENDING', 'CONFIRMED', 'PROCESSING', 'SHIPPED', 'DELIVERED', 'CANCELLED', 'ABANDONED')),
    CONSTRAINT orders_subtotal_check CHECK (subtotal >= 0),
    CONSTRAINT orders_total_check CHECK (total >= 0),
    CONSTRAINT orders_pkey PRIMARY KEY (id)
);

CREATE INDEX orders_inventory_created_idx ON orders (inventory_state, created_at);

CREATE INDEX orders_status_updated_idx ON orders (status, updated_at);

CREATE INDEX orders_user_created_idx ON orders (user_id, created_at DESC);

-- Table: order_fulfillment_events
CREATE TABLE order_fulfillment_events (
    event_id TEXT NOT NULL,
    order_id TEXT NOT NULL,
    status TEXT NOT NULL,
    occurred_at TIMESTAMPTZ NOT NULL,
    published_at TIMESTAMPTZ,
    CONSTRAINT order_fulfillment_events_status_check CHECK (status IN ('PROCESSING', 'SHIPPED', 'DELIVERED')),
    CONSTRAINT order_fulfillment_events_pkey PRIMARY KEY (event_id),
    CONSTRAINT order_fulfillment_events_order_id_fkey FOREIGN KEY (order_id) REFERENCES orders(id) ON DELETE CASCADE
);

CREATE INDEX order_fulfillment_pending_idx ON order_fulfillment_events (order_id, occurred_at) WHERE (published_at IS NULL);

-- Table: order_items
CREATE TABLE order_items (
    order_id TEXT NOT NULL,
    "position" INTEGER NOT NULL,
    user_id TEXT NOT NULL,
    active BOOLEAN NOT NULL,
    cart_item_id TEXT,
    product_id TEXT NOT NULL,
    title TEXT,
    image_path TEXT,
    selected_size TEXT,
    selected_color TEXT,
    quantity INTEGER NOT NULL,
    unit_price NUMERIC NOT NULL,
    subtotal NUMERIC NOT NULL,
    flash_sale_id TEXT,
    CONSTRAINT order_items_quantity_check CHECK (quantity > 0),
    CONSTRAINT order_items_subtotal_check CHECK (subtotal >= 0),
    CONSTRAINT order_items_unit_price_check CHECK (unit_price >= 0),
    CONSTRAINT order_items_pkey PRIMARY KEY (order_id, "position"),
    CONSTRAINT order_items_order_id_fkey FOREIGN KEY (order_id) REFERENCES orders(id) ON DELETE CASCADE
);

CREATE UNIQUE INDEX active_cart_item_once ON order_items (user_id, cart_item_id) WHERE (active AND (cart_item_id IS NOT NULL));

-- Table: promotions
CREATE TABLE promotions (
    code TEXT NOT NULL,
    title TEXT NOT NULL,
    type TEXT NOT NULL,
    value NUMERIC NOT NULL,
    min_subtotal NUMERIC,
    max_discount NUMERIC,
    starts_at TIMESTAMPTZ,
    ends_at TIMESTAMPTZ,
    active BOOLEAN NOT NULL,
    max_total_uses INTEGER,
    max_uses_per_user INTEGER,
    total_uses INTEGER DEFAULT 0 NOT NULL,
    CONSTRAINT promotions_max_total_uses_check CHECK (max_total_uses >= 0),
    CONSTRAINT promotions_max_uses_per_user_check CHECK (max_uses_per_user >= 0),
    CONSTRAINT promotions_total_uses_check CHECK (total_uses >= 0),
    CONSTRAINT promotions_type_check CHECK (type IN ('PERCENT', 'FIXED', 'SHIPPING')),
    CONSTRAINT promotions_pkey PRIMARY KEY (code)
);

-- Table: promotion_claims
CREATE TABLE promotion_claims (
    code TEXT NOT NULL,
    order_id TEXT NOT NULL,
    user_id TEXT NOT NULL,
    claimed_at TIMESTAMPTZ NOT NULL,
    CONSTRAINT promotion_claims_pkey PRIMARY KEY (code, order_id),
    CONSTRAINT promotion_claims_code_fkey FOREIGN KEY (code) REFERENCES promotions(code)
);

CREATE INDEX promotion_claims_user_idx ON promotion_claims (code, user_id);

-- Import receipt: business_data_migrations
CREATE TABLE business_data_migrations (
    id TEXT NOT NULL,
    source_sha256 TEXT NOT NULL,
    imported_at TIMESTAMPTZ DEFAULT CURRENT_TIMESTAMP NOT NULL,
    CONSTRAINT business_data_migrations_pkey PRIMARY KEY (id)
);

-- FUNCTION: set_order_item_owner_and_activity()
CREATE FUNCTION set_order_item_owner_and_activity() RETURNS trigger
    LANGUAGE plpgsql
    AS $$
BEGIN
    SELECT user_id, status IN ('PENDING','CONFIRMED','PROCESSING','SHIPPED','DELIVERED')
    INTO NEW.user_id, NEW.active FROM orders WHERE id = NEW.order_id FOR SHARE;
    RETURN NEW;
END;
$$;

-- FUNCTION: sync_order_item_activity()
CREATE FUNCTION sync_order_item_activity() RETURNS trigger
    LANGUAGE plpgsql
    AS $$
BEGIN
    UPDATE order_items SET active = NEW.status IN ('PENDING','CONFIRMED','PROCESSING','SHIPPED','DELIVERED')
    WHERE order_id = NEW.id;
    RETURN NEW;
END;
$$;

-- TRIGGER: orders order_item_activity
CREATE TRIGGER order_item_activity AFTER UPDATE OF status ON orders FOR EACH ROW WHEN ((old.status IS DISTINCT FROM new.status)) EXECUTE FUNCTION sync_order_item_activity();

-- TRIGGER: order_items order_item_owner
CREATE TRIGGER order_item_owner BEFORE INSERT ON order_items FOR EACH ROW EXECUTE FUNCTION set_order_item_owner_and_activity();
