ALTER TABLE inventory.inventory_variants ADD COLUMN active BOOLEAN NOT NULL DEFAULT true;
ALTER TABLE inventory.inventory_variants ADD CONSTRAINT inventory_size_fk
    FOREIGN KEY (product_id, size) REFERENCES product.product_sizes(product_id, size)
    DEFERRABLE INITIALLY DEFERRED;
ALTER TABLE inventory.inventory_variants ADD CONSTRAINT inventory_color_fk
    FOREIGN KEY (product_id, color) REFERENCES product.product_colors(product_id, color_name)
    DEFERRABLE INITIALLY DEFERRED;

CREATE TABLE inventory.reservation_batches (
    order_id TEXT PRIMARY KEY,
    lines_fingerprint TEXT,
    state TEXT NOT NULL CHECK (state IN ('RESERVED','RELEASED','FINALIZED')),
    legacy_import BOOLEAN NOT NULL DEFAULT false,
    created_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP
);
CREATE INDEX reservation_batches_state_updated_idx ON inventory.reservation_batches(state, updated_at);
-- Existing holds are retained exactly. The first lifecycle request binds their
-- fingerprint only after comparing ALL stored stock/quota lines with the request.
INSERT INTO inventory.reservation_batches(order_id, state, legacy_import)
SELECT order_id, 'RESERVED', true FROM (
    SELECT order_id FROM inventory.inventory_reservations
    UNION SELECT order_id FROM flash_sale.flash_sale_reservations
) held;
ALTER TABLE inventory.inventory_reservations ADD CONSTRAINT inventory_reservation_batch_fk
    FOREIGN KEY (order_id) REFERENCES inventory.reservation_batches(order_id);
ALTER TABLE flash_sale.flash_sale_reservations ADD CONSTRAINT flash_reservation_batch_fk
    FOREIGN KEY (order_id) REFERENCES inventory.reservation_batches(order_id);

CREATE FUNCTION inventory.ensure_open_batch() RETURNS trigger LANGUAGE plpgsql AS $$
BEGIN
    INSERT INTO inventory.reservation_batches(order_id, state) VALUES (NEW.order_id,'RESERVED')
    ON CONFLICT DO NOTHING;
    PERFORM 1 FROM inventory.reservation_batches WHERE order_id=NEW.order_id AND state='RESERVED' FOR UPDATE;
    IF NOT FOUND THEN RAISE EXCEPTION 'Reservation batch is closed' USING ERRCODE='23514'; END IF;
    RETURN NEW;
END;
$$;
CREATE TRIGGER inventory_open_batch BEFORE INSERT ON inventory.inventory_reservations
    FOR EACH ROW EXECUTE FUNCTION inventory.ensure_open_batch();
CREATE TRIGGER flash_open_batch BEFORE INSERT ON flash_sale.flash_sale_reservations
    FOR EACH ROW EXECUTE FUNCTION inventory.ensure_open_batch();

CREATE TABLE inventory.stock_movements (
    id TEXT PRIMARY KEY DEFAULT gen_random_uuid()::text,
    variant_id TEXT NOT NULL REFERENCES inventory.inventory_variants(id),
    order_id TEXT REFERENCES inventory.reservation_batches(order_id),
    operation_key TEXT NOT NULL UNIQUE,
    kind TEXT NOT NULL CHECK (kind IN ('OPENING','RECEIPT','ADJUSTMENT','RESERVE','RELEASE','FINALIZE')),
    quantity INTEGER NOT NULL CHECK (quantity >= 0),
    delta_available INTEGER NOT NULL,
    available_after INTEGER NOT NULL CHECK (available_after >= 0),
    actor_type TEXT NOT NULL,
    actor_id TEXT NOT NULL,
    reason TEXT NOT NULL,
    occurred_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP
);
CREATE INDEX stock_movements_variant_time_idx ON inventory.stock_movements(variant_id,occurred_at,id);
INSERT INTO inventory.stock_movements(variant_id,operation_key,kind,quantity,delta_available,available_after,actor_type,actor_id,reason)
SELECT id,'OPENING:'||id,'OPENING',available,available,available,'MIGRATION','flyway-v6',
    'Opening available balance; historical holds preserved separately'
FROM inventory.inventory_variants;

CREATE FUNCTION inventory.record_stock_movement() RETURNS trigger LANGUAGE plpgsql AS $$
DECLARE delta INTEGER; movement_kind TEXT; operation TEXT;
BEGIN
    delta := CASE WHEN TG_OP='INSERT' THEN NEW.available ELSE NEW.available-OLD.available END;
    IF TG_OP='UPDATE' AND delta=0 THEN RETURN NEW; END IF;
    movement_kind := COALESCE(NULLIF(current_setting('app.stock_kind',true),''),
        CASE WHEN TG_OP='INSERT' THEN 'OPENING' ELSE 'ADJUSTMENT' END);
    operation := COALESCE(NULLIF(current_setting('app.stock_operation',true),''),gen_random_uuid()::text);
    INSERT INTO inventory.stock_movements(variant_id,order_id,operation_key,kind,quantity,delta_available,available_after,actor_type,actor_id,reason)
    VALUES(NEW.id,NULLIF(current_setting('app.stock_order',true),''),operation,movement_kind,abs(delta),delta,NEW.available,
        COALESCE(NULLIF(current_setting('app.stock_actor_type',true),''),'DATABASE'),
        COALESCE(NULLIF(current_setting('app.stock_actor',true),''),current_user),
        COALESCE(NULLIF(current_setting('app.stock_reason',true),''),'Direct SQL / initial stock'));
    RETURN NEW;
END;
$$;
CREATE TRIGGER inventory_stock_ledger AFTER INSERT OR UPDATE OF available ON inventory.inventory_variants
    FOR EACH ROW EXECUTE FUNCTION inventory.record_stock_movement();
CREATE FUNCTION inventory.protect_stock_history() RETURNS trigger LANGUAGE plpgsql AS $$
BEGIN RAISE EXCEPTION 'Stock history is append-only' USING ERRCODE='23514'; END;
$$;
CREATE TRIGGER stock_history_immutable BEFORE UPDATE OR DELETE ON inventory.stock_movements
    FOR EACH ROW EXECUTE FUNCTION inventory.protect_stock_history();
