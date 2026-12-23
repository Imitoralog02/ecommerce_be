-- Keep the existing aggregate stock and reservations authoritative and unchanged.
LOCK TABLE inventory.inventory_variants, inventory.inventory_reservations IN ACCESS EXCLUSIVE MODE;
CREATE TABLE inventory.warehouses (
    id TEXT PRIMARY KEY,
    name TEXT NOT NULL CHECK(length(btrim(name)) BETWEEN 1 AND 100),
    address TEXT NOT NULL DEFAULT '' CHECK(length(address)<=300),
    position INTEGER NOT NULL DEFAULT 0 CHECK(position>=0),
    active BOOLEAN NOT NULL DEFAULT true,
    created_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP
);
CREATE UNIQUE INDEX warehouse_name_unique ON inventory.warehouses(lower(name));
INSERT INTO inventory.warehouses(id,name) VALUES ('default','Kho mặc định');
CREATE TABLE inventory.warehouse_balances (
    warehouse_id TEXT NOT NULL REFERENCES inventory.warehouses(id),
    variant_id TEXT NOT NULL REFERENCES inventory.inventory_variants(id),
    available INTEGER NOT NULL DEFAULT 0 CHECK(available>=0),
    PRIMARY KEY(warehouse_id,variant_id)
);
CREATE TABLE inventory.warehouse_holds (
    warehouse_id TEXT NOT NULL,
    variant_id TEXT NOT NULL,
    order_id TEXT NOT NULL REFERENCES inventory.reservation_batches(order_id),
    quantity INTEGER NOT NULL CHECK(quantity>0),
    PRIMARY KEY(warehouse_id,variant_id,order_id),
    FOREIGN KEY(warehouse_id,variant_id) REFERENCES inventory.warehouse_balances(warehouse_id,variant_id)
);
CREATE TABLE inventory.warehouse_movements (
    id TEXT PRIMARY KEY DEFAULT gen_random_uuid()::text,
    warehouse_id TEXT NOT NULL REFERENCES inventory.warehouses(id),
    variant_id TEXT NOT NULL REFERENCES inventory.inventory_variants(id),
    order_id TEXT REFERENCES inventory.reservation_batches(order_id),
    kind TEXT NOT NULL,
    quantity INTEGER NOT NULL CHECK(quantity>=0),
    delta_available INTEGER NOT NULL,
    available_after INTEGER NOT NULL CHECK(available_after>=0),
    operation_key TEXT NOT NULL,
    actor_id TEXT NOT NULL,
    reason TEXT NOT NULL,
    occurred_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP,
    UNIQUE(operation_key,warehouse_id,variant_id,kind)
);
CREATE INDEX warehouse_history ON inventory.warehouse_movements(warehouse_id,occurred_at,id);
INSERT INTO inventory.warehouse_balances(warehouse_id,variant_id,available)
SELECT 'default',id,available FROM inventory.inventory_variants;
INSERT INTO inventory.warehouse_holds(warehouse_id,variant_id,order_id,quantity)
SELECT 'default',variant_id,order_id,quantity FROM inventory.inventory_reservations;
INSERT INTO inventory.warehouse_movements(warehouse_id,variant_id,kind,quantity,delta_available,available_after,operation_key,actor_id,reason)
SELECT 'default',id,'OPENING',available,available,available,'WAREHOUSE_OPENING:'||id,'migration-v11','Existing available stock assigned without changing aggregate stock'
FROM inventory.inventory_variants;

CREATE FUNCTION inventory.warehouse_movement(wh TEXT,variant TEXT,order_ref TEXT,movement TEXT,units INTEGER,delta INTEGER,operation TEXT,note TEXT)
RETURNS void LANGUAGE plpgsql AS $$
BEGIN
    INSERT INTO inventory.warehouse_movements(warehouse_id,variant_id,order_id,kind,quantity,delta_available,available_after,operation_key,actor_id,reason)
    SELECT wh,variant,order_ref,movement,units,delta,b.available,operation,
        COALESCE(NULLIF(current_setting('app.stock_actor',true),''),'DATABASE'),note
    FROM inventory.warehouse_balances b WHERE b.warehouse_id=wh AND b.variant_id=variant;
END;
$$;

CREATE FUNCTION inventory.sync_warehouse_available() RETURNS trigger LANGUAGE plpgsql AS $$
DECLARE total BIGINT; delta BIGINT; wh TEXT; balance INTEGER; operation TEXT; kind TEXT;
BEGIN
    INSERT INTO inventory.warehouse_balances(warehouse_id,variant_id,available) VALUES ('default',NEW.id,0) ON CONFLICT DO NOTHING;
    SELECT COALESCE(sum(available),0) INTO total FROM inventory.warehouse_balances WHERE variant_id=NEW.id;
    delta:=NEW.available-total;
    IF delta=0 THEN RETURN NEW; END IF;
    wh:=COALESCE(NULLIF(current_setting('app.stock_warehouse',true),''),'default');
    PERFORM 1 FROM inventory.warehouses WHERE id=wh AND active FOR SHARE;
    IF NOT FOUND THEN RAISE EXCEPTION 'Warehouse is not active' USING ERRCODE='23514'; END IF;
    INSERT INTO inventory.warehouse_balances(warehouse_id,variant_id,available) VALUES (wh,NEW.id,0) ON CONFLICT DO NOTHING;
    SELECT available INTO balance FROM inventory.warehouse_balances WHERE warehouse_id=wh AND variant_id=NEW.id FOR UPDATE;
    IF balance+delta<0 OR balance+delta>2147483647 THEN RAISE EXCEPTION 'Warehouse available stock is insufficient' USING ERRCODE='23514'; END IF;
    UPDATE inventory.warehouse_balances SET available=available+delta WHERE warehouse_id=wh AND variant_id=NEW.id;
    operation:=COALESCE(NULLIF(current_setting('app.stock_operation',true),''),gen_random_uuid()::text);
    kind:=COALESCE(NULLIF(current_setting('app.stock_kind',true),''),CASE WHEN TG_OP='INSERT' THEN 'OPENING' ELSE 'ADJUSTMENT' END);
    PERFORM inventory.warehouse_movement(wh,NEW.id,NULL,kind,abs(delta)::integer,delta::integer,operation,
        COALESCE(NULLIF(current_setting('app.stock_reason',true),''),'Aggregate stock adjustment'));
    RETURN NEW;
END;
$$;
CREATE TRIGGER warehouse_available AFTER INSERT OR UPDATE OF available ON inventory.inventory_variants
FOR EACH ROW EXECUTE FUNCTION inventory.sync_warehouse_available();

CREATE FUNCTION inventory.reserve_warehouse_stock(variant TEXT,order_ref TEXT,units INTEGER) RETURNS void LANGUAGE plpgsql AS $$
DECLARE row RECORD; needed INTEGER:=units; taken INTEGER; previous BIGINT;
BEGIN
    SELECT COALESCE(sum(quantity),0) INTO previous FROM inventory.warehouse_holds WHERE variant_id=variant AND order_id=order_ref;
    IF previous>0 THEN
        IF previous<>units THEN RAISE EXCEPTION 'Warehouse reservation differs' USING ERRCODE='23514'; END IF;
        RETURN;
    END IF;
    FOR row IN SELECT b.warehouse_id,b.available FROM inventory.warehouse_balances b
        JOIN inventory.warehouses w ON w.id=b.warehouse_id WHERE b.variant_id=variant AND w.active AND b.available>0
        ORDER BY w.position,w.id FOR UPDATE OF b LOOP
        taken:=least(needed,row.available);
        UPDATE inventory.warehouse_balances SET available=available-taken WHERE warehouse_id=row.warehouse_id AND variant_id=variant;
        INSERT INTO inventory.warehouse_holds(warehouse_id,variant_id,order_id,quantity) VALUES(row.warehouse_id,variant,order_ref,taken);
        PERFORM inventory.warehouse_movement(row.warehouse_id,variant,order_ref,'RESERVE',taken,-taken,'RESERVE:'||order_ref||':'||variant,'Reserve order stock');
        needed:=needed-taken;
        EXIT WHEN needed=0;
    END LOOP;
    IF needed<>0 THEN RAISE EXCEPTION 'Warehouse available stock is insufficient' USING ERRCODE='23514'; END IF;
END;
$$;

CREATE FUNCTION inventory.close_warehouse_stock(variant TEXT,order_ref TEXT,units INTEGER,release_stock BOOLEAN) RETURNS void LANGUAGE plpgsql AS $$
DECLARE row RECORD; total BIGINT; movement TEXT:=CASE WHEN release_stock THEN 'RELEASE' ELSE 'FINALIZE' END;
BEGIN
    SELECT COALESCE(sum(quantity),0) INTO total FROM inventory.warehouse_holds WHERE variant_id=variant AND order_id=order_ref;
    IF total<>units THEN RAISE EXCEPTION 'Warehouse held quantity differs' USING ERRCODE='23514'; END IF;
    FOR row IN SELECT warehouse_id,quantity FROM inventory.warehouse_holds WHERE variant_id=variant AND order_id=order_ref ORDER BY warehouse_id FOR UPDATE LOOP
        IF release_stock THEN UPDATE inventory.warehouse_balances SET available=available+row.quantity WHERE warehouse_id=row.warehouse_id AND variant_id=variant; END IF;
        PERFORM inventory.warehouse_movement(row.warehouse_id,variant,order_ref,movement,row.quantity,
            CASE WHEN release_stock THEN row.quantity ELSE 0 END,movement||':'||order_ref||':'||variant,'Close order reservation');
    END LOOP;
    DELETE FROM inventory.warehouse_holds WHERE variant_id=variant AND order_id=order_ref;
END;
$$;

-- Preserve supported legacy imports which insert a held row after setting available.
CREATE FUNCTION inventory.ensure_warehouse_hold() RETURNS trigger LANGUAGE plpgsql AS $$
DECLARE held BIGINT;
BEGIN
    SELECT COALESCE(sum(quantity),0) INTO held FROM inventory.warehouse_holds WHERE variant_id=NEW.variant_id AND order_id=NEW.order_id;
    IF held=0 THEN
        INSERT INTO inventory.warehouse_holds(warehouse_id,variant_id,order_id,quantity) VALUES('default',NEW.variant_id,NEW.order_id,NEW.quantity);
    ELSIF held<>NEW.quantity THEN RAISE EXCEPTION 'Warehouse held quantity differs' USING ERRCODE='23514'; END IF;
    RETURN NEW;
END;
$$;
CREATE TRIGGER warehouse_hold_import AFTER INSERT ON inventory.inventory_reservations
FOR EACH ROW EXECUTE FUNCTION inventory.ensure_warehouse_hold();

CREATE FUNCTION inventory.validate_warehouse_stock() RETURNS trigger LANGUAGE plpgsql AS $$
DECLARE variant TEXT; expected BIGINT; actual BIGINT; inconsistent BOOLEAN;
BEGIN
    IF TG_TABLE_NAME='inventory_variants' THEN variant:=COALESCE(NEW.id,OLD.id);
    ELSE variant:=COALESCE(NEW.variant_id,OLD.variant_id); END IF;
    SELECT available INTO expected FROM inventory.inventory_variants WHERE id=variant;
    IF NOT FOUND THEN RETURN NULL; END IF;
    SELECT COALESCE(sum(available),0) INTO actual FROM inventory.warehouse_balances WHERE variant_id=variant;
    IF expected<>actual THEN RAISE EXCEPTION 'Aggregate and warehouse available stock differ' USING ERRCODE='23514'; END IF;
    SELECT EXISTS(SELECT 1 FROM
        (SELECT order_id,quantity FROM inventory.inventory_reservations WHERE variant_id=variant) aggregate_hold
        FULL JOIN (SELECT order_id,sum(quantity) AS quantity FROM inventory.warehouse_holds WHERE variant_id=variant GROUP BY order_id) warehouse_hold USING(order_id)
        WHERE COALESCE(aggregate_hold.quantity,0)<>COALESCE(warehouse_hold.quantity,0)) INTO inconsistent;
    IF inconsistent THEN RAISE EXCEPTION 'Aggregate and warehouse held stock differ' USING ERRCODE='23514'; END IF;
    RETURN NULL;
END;
$$;
CREATE CONSTRAINT TRIGGER warehouse_variant_consistency AFTER INSERT OR UPDATE OR DELETE ON inventory.inventory_variants
DEFERRABLE INITIALLY DEFERRED FOR EACH ROW EXECUTE FUNCTION inventory.validate_warehouse_stock();
CREATE CONSTRAINT TRIGGER warehouse_balance_consistency AFTER INSERT OR UPDATE OR DELETE ON inventory.warehouse_balances
DEFERRABLE INITIALLY DEFERRED FOR EACH ROW EXECUTE FUNCTION inventory.validate_warehouse_stock();
CREATE CONSTRAINT TRIGGER warehouse_reservation_consistency AFTER INSERT OR UPDATE OR DELETE ON inventory.inventory_reservations
DEFERRABLE INITIALLY DEFERRED FOR EACH ROW EXECUTE FUNCTION inventory.validate_warehouse_stock();
CREATE CONSTRAINT TRIGGER warehouse_hold_consistency AFTER INSERT OR UPDATE OR DELETE ON inventory.warehouse_holds
DEFERRABLE INITIALLY DEFERRED FOR EACH ROW EXECUTE FUNCTION inventory.validate_warehouse_stock();

CREATE FUNCTION inventory.protect_warehouse_history() RETURNS trigger LANGUAGE plpgsql AS $$
BEGIN RAISE EXCEPTION 'Warehouse history is append-only' USING ERRCODE='23514'; END;
$$;
CREATE TRIGGER warehouse_history_immutable BEFORE UPDATE OR DELETE ON inventory.warehouse_movements
FOR EACH ROW EXECUTE FUNCTION inventory.protect_warehouse_history();
