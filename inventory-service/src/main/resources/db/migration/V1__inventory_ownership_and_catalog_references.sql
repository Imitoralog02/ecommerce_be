-- Inventory owns stock, warehouses, batches and Flash Sale allocation/holds.
-- catalog_ref contains replaceable read projections; Catalog is authoritative.
SET LOCAL check_function_bodies=false;
--
-- PostgreSQL database dump
--


-- Dumped from database version 17.12 (Debian 17.12-1.pgdg13+1)
-- Dumped by pg_dump version 17.12 (Debian 17.12-1.pgdg13+1)


--
-- Name: flash_sale; Type: SCHEMA; Schema: -; Owner: -
--

CREATE SCHEMA flash_sale;


--
-- Name: inventory; Type: SCHEMA; Schema: -; Owner: -
--

CREATE SCHEMA inventory;


--
-- Name: product; Type: SCHEMA; Schema: -; Owner: -
--

CREATE SCHEMA product;


--
-- Name: close_warehouse_stock(text, text, integer, boolean); Type: FUNCTION; Schema: inventory; Owner: -
--

CREATE FUNCTION inventory.close_warehouse_stock(variant text, order_ref text, units integer, release_stock boolean) RETURNS void
    LANGUAGE plpgsql
    AS $$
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


--
-- Name: ensure_open_batch(); Type: FUNCTION; Schema: inventory; Owner: -
--

CREATE FUNCTION inventory.ensure_open_batch() RETURNS trigger
    LANGUAGE plpgsql
    AS $$
BEGIN
    INSERT INTO inventory.reservation_batches(order_id, state) VALUES (NEW.order_id,'RESERVED')
    ON CONFLICT DO NOTHING;
    PERFORM 1 FROM inventory.reservation_batches WHERE order_id=NEW.order_id AND state='RESERVED' FOR UPDATE;
    IF NOT FOUND THEN RAISE EXCEPTION 'Reservation batch is closed' USING ERRCODE='23514'; END IF;
    RETURN NEW;
END;
$$;


--
-- Name: ensure_warehouse_hold(); Type: FUNCTION; Schema: inventory; Owner: -
--

CREATE FUNCTION inventory.ensure_warehouse_hold() RETURNS trigger
    LANGUAGE plpgsql
    AS $$
DECLARE held BIGINT;
BEGIN
    SELECT COALESCE(sum(quantity),0) INTO held FROM inventory.warehouse_holds WHERE variant_id=NEW.variant_id AND order_id=NEW.order_id;
    IF held=0 THEN
        INSERT INTO inventory.warehouse_holds(warehouse_id,variant_id,order_id,quantity) VALUES('default',NEW.variant_id,NEW.order_id,NEW.quantity);
    ELSIF held<>NEW.quantity THEN RAISE EXCEPTION 'Warehouse held quantity differs' USING ERRCODE='23514'; END IF;
    RETURN NEW;
END;
$$;


--
-- Name: protect_stock_history(); Type: FUNCTION; Schema: inventory; Owner: -
--

CREATE FUNCTION inventory.protect_stock_history() RETURNS trigger
    LANGUAGE plpgsql
    AS $$
BEGIN RAISE EXCEPTION 'Stock history is append-only' USING ERRCODE='23514'; END;
$$;


--
-- Name: protect_warehouse_history(); Type: FUNCTION; Schema: inventory; Owner: -
--

CREATE FUNCTION inventory.protect_warehouse_history() RETURNS trigger
    LANGUAGE plpgsql
    AS $$
BEGIN RAISE EXCEPTION 'Warehouse history is append-only' USING ERRCODE='23514'; END;
$$;


--
-- Name: record_stock_movement(); Type: FUNCTION; Schema: inventory; Owner: -
--

CREATE FUNCTION inventory.record_stock_movement() RETURNS trigger
    LANGUAGE plpgsql
    AS $$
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


--
-- Name: reserve_warehouse_stock(text, text, integer); Type: FUNCTION; Schema: inventory; Owner: -
--

CREATE FUNCTION inventory.reserve_warehouse_stock(variant text, order_ref text, units integer) RETURNS void
    LANGUAGE plpgsql
    AS $$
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


--
-- Name: sync_warehouse_available(); Type: FUNCTION; Schema: inventory; Owner: -
--

CREATE FUNCTION inventory.sync_warehouse_available() RETURNS trigger
    LANGUAGE plpgsql
    AS $$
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


--
-- Name: validate_warehouse_stock(); Type: FUNCTION; Schema: inventory; Owner: -
--

CREATE FUNCTION inventory.validate_warehouse_stock() RETURNS trigger
    LANGUAGE plpgsql
    AS $$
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


--
-- Name: warehouse_movement(text, text, text, text, integer, integer, text, text); Type: FUNCTION; Schema: inventory; Owner: -
--

CREATE FUNCTION inventory.warehouse_movement(wh text, variant text, order_ref text, movement text, units integer, delta integer, operation text, note text) RETURNS void
    LANGUAGE plpgsql
    AS $$
BEGIN
    INSERT INTO inventory.warehouse_movements(warehouse_id,variant_id,order_id,kind,quantity,delta_available,available_after,operation_key,actor_id,reason)
    SELECT wh,variant,order_ref,movement,units,delta,b.available,operation,
        COALESCE(NULLIF(current_setting('app.stock_actor',true),''),'DATABASE'),note
    FROM inventory.warehouse_balances b WHERE b.warehouse_id=wh AND b.variant_id=variant;
END;
$$;




--
-- Name: flash_sale_allocations; Type: TABLE; Schema: flash_sale; Owner: -
--

CREATE TABLE flash_sale.flash_sale_allocations (
    id text NOT NULL,
    campaign_id text NOT NULL,
    product_id text NOT NULL,
    capacity integer NOT NULL,
    available integer NOT NULL,
    CONSTRAINT flash_sale_allocations_capacity_check CHECK ((capacity > 0)),
    CONSTRAINT flash_sale_allocations_check CHECK (((available >= 0) AND (available <= capacity)))
);


--
-- Name: flash_sale_offers; Type: TABLE; Schema: flash_sale; Owner: -
--

CREATE TABLE flash_sale.flash_sale_offers (
    campaign_id text NOT NULL,
    product_id text NOT NULL,
    "position" integer NOT NULL,
    sale_price numeric NOT NULL,
    quota integer,
    CONSTRAINT flash_sale_offers_position_check CHECK (("position" >= 0)),
    CONSTRAINT flash_sale_offers_quota_check CHECK (((quota >= 1) AND (quota <= 1000000))),
    CONSTRAINT flash_sale_offers_sale_price_check CHECK ((sale_price > (0)::numeric))
);


--
-- Name: flash_sale_reservations; Type: TABLE; Schema: flash_sale; Owner: -
--

CREATE TABLE flash_sale.flash_sale_reservations (
    allocation_id text NOT NULL,
    order_id text NOT NULL,
    quantity integer NOT NULL,
    CONSTRAINT flash_sale_reservations_quantity_check CHECK ((quantity > 0))
);


--
-- Name: flash_sales; Type: TABLE; Schema: flash_sale; Owner: -
--

CREATE TABLE flash_sale.flash_sales (
    id text NOT NULL,
    title text NOT NULL,
    starts_at timestamp with time zone NOT NULL,
    ends_at timestamp with time zone NOT NULL,
    active boolean NOT NULL,
    archived_at timestamp with time zone,
    CONSTRAINT flash_sales_check CHECK ((ends_at > starts_at))
);


--
-- Name: inventory_reservations; Type: TABLE; Schema: inventory; Owner: -
--

CREATE TABLE inventory.inventory_reservations (
    variant_id text NOT NULL,
    order_id text NOT NULL,
    quantity integer NOT NULL,
    CONSTRAINT inventory_reservations_quantity_check CHECK ((quantity > 0))
);


--
-- Name: inventory_variants; Type: TABLE; Schema: inventory; Owner: -
--

CREATE TABLE inventory.inventory_variants (
    id text NOT NULL,
    product_id text NOT NULL,
    size text NOT NULL,
    color text NOT NULL,
    available integer NOT NULL,
    active boolean DEFAULT true NOT NULL,
    CONSTRAINT inventory_variants_available_check CHECK ((available >= 0))
);


--
-- Name: reservation_batches; Type: TABLE; Schema: inventory; Owner: -
--

CREATE TABLE inventory.reservation_batches (
    order_id text NOT NULL,
    lines_fingerprint text,
    state text NOT NULL,
    legacy_import boolean DEFAULT false NOT NULL,
    created_at timestamp with time zone DEFAULT CURRENT_TIMESTAMP NOT NULL,
    updated_at timestamp with time zone DEFAULT CURRENT_TIMESTAMP NOT NULL,
    CONSTRAINT reservation_batches_state_check CHECK ((state = ANY (ARRAY['RESERVED'::text, 'RELEASED'::text, 'FINALIZED'::text])))
);


--
-- Name: stock_movements; Type: TABLE; Schema: inventory; Owner: -
--

CREATE TABLE inventory.stock_movements (
    id text DEFAULT (gen_random_uuid())::text NOT NULL,
    variant_id text NOT NULL,
    order_id text,
    operation_key text NOT NULL,
    kind text NOT NULL,
    quantity integer NOT NULL,
    delta_available integer NOT NULL,
    available_after integer NOT NULL,
    actor_type text NOT NULL,
    actor_id text NOT NULL,
    reason text NOT NULL,
    occurred_at timestamp with time zone DEFAULT CURRENT_TIMESTAMP NOT NULL,
    CONSTRAINT stock_movements_available_after_check CHECK ((available_after >= 0)),
    CONSTRAINT stock_movements_kind_check CHECK ((kind = ANY (ARRAY['OPENING'::text, 'RECEIPT'::text, 'ADJUSTMENT'::text, 'RESERVE'::text, 'RELEASE'::text, 'FINALIZE'::text]))),
    CONSTRAINT stock_movements_quantity_check CHECK ((quantity >= 0))
);


--
-- Name: warehouse_balances; Type: TABLE; Schema: inventory; Owner: -
--

CREATE TABLE inventory.warehouse_balances (
    warehouse_id text NOT NULL,
    variant_id text NOT NULL,
    available integer DEFAULT 0 NOT NULL,
    CONSTRAINT warehouse_balances_available_check CHECK ((available >= 0))
);


--
-- Name: warehouse_holds; Type: TABLE; Schema: inventory; Owner: -
--

CREATE TABLE inventory.warehouse_holds (
    warehouse_id text NOT NULL,
    variant_id text NOT NULL,
    order_id text NOT NULL,
    quantity integer NOT NULL,
    CONSTRAINT warehouse_holds_quantity_check CHECK ((quantity > 0))
);


--
-- Name: warehouse_movements; Type: TABLE; Schema: inventory; Owner: -
--

CREATE TABLE inventory.warehouse_movements (
    id text DEFAULT (gen_random_uuid())::text NOT NULL,
    warehouse_id text NOT NULL,
    variant_id text NOT NULL,
    order_id text,
    kind text NOT NULL,
    quantity integer NOT NULL,
    delta_available integer NOT NULL,
    available_after integer NOT NULL,
    operation_key text NOT NULL,
    actor_id text NOT NULL,
    reason text NOT NULL,
    occurred_at timestamp with time zone DEFAULT CURRENT_TIMESTAMP NOT NULL,
    CONSTRAINT warehouse_movements_available_after_check CHECK ((available_after >= 0)),
    CONSTRAINT warehouse_movements_quantity_check CHECK ((quantity >= 0))
);


--
-- Name: warehouses; Type: TABLE; Schema: inventory; Owner: -
--

CREATE TABLE inventory.warehouses (
    id text NOT NULL,
    name text NOT NULL,
    address text DEFAULT ''::text NOT NULL,
    "position" integer DEFAULT 0 NOT NULL,
    active boolean DEFAULT true NOT NULL,
    created_at timestamp with time zone DEFAULT CURRENT_TIMESTAMP NOT NULL,
    CONSTRAINT warehouses_address_check CHECK ((length(address) <= 300)),
    CONSTRAINT warehouses_name_check CHECK (((length(btrim(name)) >= 1) AND (length(btrim(name)) <= 100))),
    CONSTRAINT warehouses_position_check CHECK (("position" >= 0))
);


--
-- Name: product_colors; Type: TABLE; Schema: product; Owner: -
--

CREATE TABLE product.product_colors (
    product_id text NOT NULL,
    "position" integer NOT NULL,
    color_code text NOT NULL,
    color_name text NOT NULL,
    CONSTRAINT product_colors_position_check CHECK (("position" >= 0))
);


--
-- Name: product_sizes; Type: TABLE; Schema: product; Owner: -
--

CREATE TABLE product.product_sizes (
    product_id text NOT NULL,
    "position" integer NOT NULL,
    size text NOT NULL,
    CONSTRAINT product_sizes_position_check CHECK (("position" >= 0))
);


--
-- Name: products; Type: TABLE; Schema: product; Owner: -
--

CREATE TABLE product.products (
    id text NOT NULL,
    piece_number text NOT NULL,
    title text NOT NULL,
    brand text NOT NULL,
    sub_category text,
    category text NOT NULL,
    price numeric NOT NULL,
    original_price numeric,
    composition text,
    description text,
    image_type text,
    image_path text,
    tag text,
    hero_piece boolean NOT NULL,
    rating double precision NOT NULL,
    review_count integer NOT NULL,
    sold_count integer NOT NULL,
    active boolean NOT NULL,
    created_at timestamp with time zone NOT NULL,
    updated_at timestamp with time zone NOT NULL,
    deleted_at timestamp with time zone,
    CONSTRAINT products_original_price_check CHECK ((original_price >= (0)::numeric)),
    CONSTRAINT products_price_check CHECK ((price >= (0)::numeric)),
    CONSTRAINT products_rating_check CHECK (((rating >= (0)::double precision) AND (rating <= (5)::double precision))),
    CONSTRAINT products_review_count_check CHECK ((review_count >= 0)),
    CONSTRAINT products_sold_count_check CHECK ((sold_count >= 0))
);


--
-- Name: product_details; Type: VIEW; Schema: product; Owner: -
--

CREATE VIEW product.product_details AS
 SELECT id,
    piece_number,
    title,
    brand,
    sub_category,
    category,
    price,
    original_price,
    composition,
    description,
    image_type,
    image_path,
    tag,
    hero_piece,
    rating,
    review_count,
    sold_count,
    active,
    created_at,
    updated_at,
    ARRAY( SELECT s.size
           FROM product.product_sizes s
          WHERE (s.product_id = p.id)
          ORDER BY s."position") AS available_sizes,
    ARRAY( SELECT c.color_code
           FROM product.product_colors c
          WHERE (c.product_id = p.id)
          ORDER BY c."position") AS available_colors,
    ARRAY( SELECT c.color_name
           FROM product.product_colors c
          WHERE (c.product_id = p.id)
          ORDER BY c."position") AS color_names
   FROM product.products p;


--
-- Name: flash_sale_allocations flash_sale_allocations_campaign_id_product_id_key; Type: CONSTRAINT; Schema: flash_sale; Owner: -
--

ALTER TABLE ONLY flash_sale.flash_sale_allocations
    ADD CONSTRAINT flash_sale_allocations_campaign_id_product_id_key UNIQUE (campaign_id, product_id);


--
-- Name: flash_sale_allocations flash_sale_allocations_pkey; Type: CONSTRAINT; Schema: flash_sale; Owner: -
--

ALTER TABLE ONLY flash_sale.flash_sale_allocations
    ADD CONSTRAINT flash_sale_allocations_pkey PRIMARY KEY (id);


--
-- Name: flash_sale_offers flash_sale_offers_campaign_id_position_key; Type: CONSTRAINT; Schema: flash_sale; Owner: -
--

ALTER TABLE ONLY flash_sale.flash_sale_offers
    ADD CONSTRAINT flash_sale_offers_campaign_id_position_key UNIQUE (campaign_id, "position");


--
-- Name: flash_sale_offers flash_sale_offers_pkey; Type: CONSTRAINT; Schema: flash_sale; Owner: -
--

ALTER TABLE ONLY flash_sale.flash_sale_offers
    ADD CONSTRAINT flash_sale_offers_pkey PRIMARY KEY (campaign_id, product_id);


--
-- Name: flash_sale_reservations flash_sale_reservations_pkey; Type: CONSTRAINT; Schema: flash_sale; Owner: -
--

ALTER TABLE ONLY flash_sale.flash_sale_reservations
    ADD CONSTRAINT flash_sale_reservations_pkey PRIMARY KEY (allocation_id, order_id);


--
-- Name: flash_sales flash_sales_pkey; Type: CONSTRAINT; Schema: flash_sale; Owner: -
--

ALTER TABLE ONLY flash_sale.flash_sales
    ADD CONSTRAINT flash_sales_pkey PRIMARY KEY (id);


--
-- Name: inventory_reservations inventory_reservations_pkey; Type: CONSTRAINT; Schema: inventory; Owner: -
--

ALTER TABLE ONLY inventory.inventory_reservations
    ADD CONSTRAINT inventory_reservations_pkey PRIMARY KEY (variant_id, order_id);


--
-- Name: inventory_variants inventory_variants_pkey; Type: CONSTRAINT; Schema: inventory; Owner: -
--

ALTER TABLE ONLY inventory.inventory_variants
    ADD CONSTRAINT inventory_variants_pkey PRIMARY KEY (id);


--
-- Name: inventory_variants inventory_variants_product_id_size_color_key; Type: CONSTRAINT; Schema: inventory; Owner: -
--

ALTER TABLE ONLY inventory.inventory_variants
    ADD CONSTRAINT inventory_variants_product_id_size_color_key UNIQUE (product_id, size, color);


--
-- Name: reservation_batches reservation_batches_pkey; Type: CONSTRAINT; Schema: inventory; Owner: -
--

ALTER TABLE ONLY inventory.reservation_batches
    ADD CONSTRAINT reservation_batches_pkey PRIMARY KEY (order_id);


--
-- Name: stock_movements stock_movements_operation_key_key; Type: CONSTRAINT; Schema: inventory; Owner: -
--

ALTER TABLE ONLY inventory.stock_movements
    ADD CONSTRAINT stock_movements_operation_key_key UNIQUE (operation_key);


--
-- Name: stock_movements stock_movements_pkey; Type: CONSTRAINT; Schema: inventory; Owner: -
--

ALTER TABLE ONLY inventory.stock_movements
    ADD CONSTRAINT stock_movements_pkey PRIMARY KEY (id);


--
-- Name: warehouse_balances warehouse_balances_pkey; Type: CONSTRAINT; Schema: inventory; Owner: -
--

ALTER TABLE ONLY inventory.warehouse_balances
    ADD CONSTRAINT warehouse_balances_pkey PRIMARY KEY (warehouse_id, variant_id);


--
-- Name: warehouse_holds warehouse_holds_pkey; Type: CONSTRAINT; Schema: inventory; Owner: -
--

ALTER TABLE ONLY inventory.warehouse_holds
    ADD CONSTRAINT warehouse_holds_pkey PRIMARY KEY (warehouse_id, variant_id, order_id);


--
-- Name: warehouse_movements warehouse_movements_operation_key_warehouse_id_variant_id_k_key; Type: CONSTRAINT; Schema: inventory; Owner: -
--

ALTER TABLE ONLY inventory.warehouse_movements
    ADD CONSTRAINT warehouse_movements_operation_key_warehouse_id_variant_id_k_key UNIQUE (operation_key, warehouse_id, variant_id, kind);


--
-- Name: warehouse_movements warehouse_movements_pkey; Type: CONSTRAINT; Schema: inventory; Owner: -
--

ALTER TABLE ONLY inventory.warehouse_movements
    ADD CONSTRAINT warehouse_movements_pkey PRIMARY KEY (id);


--
-- Name: warehouses warehouses_pkey; Type: CONSTRAINT; Schema: inventory; Owner: -
--

ALTER TABLE ONLY inventory.warehouses
    ADD CONSTRAINT warehouses_pkey PRIMARY KEY (id);


--
-- Name: product_colors product_colors_pkey; Type: CONSTRAINT; Schema: product; Owner: -
--

ALTER TABLE ONLY product.product_colors
    ADD CONSTRAINT product_colors_pkey PRIMARY KEY (product_id, "position");


--
-- Name: product_colors product_colors_product_name_key; Type: CONSTRAINT; Schema: product; Owner: -
--

ALTER TABLE ONLY product.product_colors
    ADD CONSTRAINT product_colors_product_name_key UNIQUE (product_id, color_name);


--
-- Name: product_sizes product_sizes_pkey; Type: CONSTRAINT; Schema: product; Owner: -
--

ALTER TABLE ONLY product.product_sizes
    ADD CONSTRAINT product_sizes_pkey PRIMARY KEY (product_id, "position");


--
-- Name: product_sizes product_sizes_product_size_key; Type: CONSTRAINT; Schema: product; Owner: -
--

ALTER TABLE ONLY product.product_sizes
    ADD CONSTRAINT product_sizes_product_size_key UNIQUE (product_id, size);


--
-- Name: products products_piece_number_key; Type: CONSTRAINT; Schema: product; Owner: -
--

ALTER TABLE ONLY product.products
    ADD CONSTRAINT products_piece_number_key UNIQUE (piece_number);


--
-- Name: products products_pkey; Type: CONSTRAINT; Schema: product; Owner: -
--

ALTER TABLE ONLY product.products
    ADD CONSTRAINT products_pkey PRIMARY KEY (id);


--
-- Name: flash_sale_reservations_order_idx; Type: INDEX; Schema: flash_sale; Owner: -
--

CREATE INDEX flash_sale_reservations_order_idx ON flash_sale.flash_sale_reservations USING btree (order_id);


--
-- Name: flash_sales_active_window_idx; Type: INDEX; Schema: flash_sale; Owner: -
--

CREATE INDEX flash_sales_active_window_idx ON flash_sale.flash_sales USING btree (starts_at, ends_at) WHERE active;


--
-- Name: inventory_reservations_order_idx; Type: INDEX; Schema: inventory; Owner: -
--

CREATE INDEX inventory_reservations_order_idx ON inventory.inventory_reservations USING btree (order_id);


--
-- Name: reservation_batches_state_updated_idx; Type: INDEX; Schema: inventory; Owner: -
--

CREATE INDEX reservation_batches_state_updated_idx ON inventory.reservation_batches USING btree (state, updated_at);


--
-- Name: stock_movements_variant_time_idx; Type: INDEX; Schema: inventory; Owner: -
--

CREATE INDEX stock_movements_variant_time_idx ON inventory.stock_movements USING btree (variant_id, occurred_at, id);


--
-- Name: warehouse_history; Type: INDEX; Schema: inventory; Owner: -
--

CREATE INDEX warehouse_history ON inventory.warehouse_movements USING btree (warehouse_id, occurred_at, id);


--
-- Name: warehouse_name_unique; Type: INDEX; Schema: inventory; Owner: -
--

CREATE UNIQUE INDEX warehouse_name_unique ON inventory.warehouses USING btree (lower(name));


--
-- Name: products_active_created_idx; Type: INDEX; Schema: product; Owner: -
--

CREATE INDEX products_active_created_idx ON product.products USING btree (created_at DESC, id) WHERE active;


--
-- Name: products_category_idx; Type: INDEX; Schema: product; Owner: -
--

CREATE INDEX products_category_idx ON product.products USING btree (lower(category)) WHERE active;


--
-- Name: flash_sale_reservations flash_open_batch; Type: TRIGGER; Schema: flash_sale; Owner: -
--

CREATE TRIGGER flash_open_batch BEFORE INSERT ON flash_sale.flash_sale_reservations FOR EACH ROW EXECUTE FUNCTION inventory.ensure_open_batch();


--
-- Name: inventory_reservations inventory_open_batch; Type: TRIGGER; Schema: inventory; Owner: -
--

CREATE TRIGGER inventory_open_batch BEFORE INSERT ON inventory.inventory_reservations FOR EACH ROW EXECUTE FUNCTION inventory.ensure_open_batch();


--
-- Name: inventory_variants inventory_stock_ledger; Type: TRIGGER; Schema: inventory; Owner: -
--

CREATE TRIGGER inventory_stock_ledger AFTER INSERT OR UPDATE OF available ON inventory.inventory_variants FOR EACH ROW EXECUTE FUNCTION inventory.record_stock_movement();


--
-- Name: stock_movements stock_history_immutable; Type: TRIGGER; Schema: inventory; Owner: -
--

CREATE TRIGGER stock_history_immutable BEFORE DELETE OR UPDATE ON inventory.stock_movements FOR EACH ROW EXECUTE FUNCTION inventory.protect_stock_history();


--
-- Name: inventory_variants warehouse_available; Type: TRIGGER; Schema: inventory; Owner: -
--

CREATE TRIGGER warehouse_available AFTER INSERT OR UPDATE OF available ON inventory.inventory_variants FOR EACH ROW EXECUTE FUNCTION inventory.sync_warehouse_available();


--
-- Name: warehouse_balances warehouse_balance_consistency; Type: TRIGGER; Schema: inventory; Owner: -
--

CREATE CONSTRAINT TRIGGER warehouse_balance_consistency AFTER INSERT OR DELETE OR UPDATE ON inventory.warehouse_balances DEFERRABLE INITIALLY DEFERRED FOR EACH ROW EXECUTE FUNCTION inventory.validate_warehouse_stock();


--
-- Name: warehouse_movements warehouse_history_immutable; Type: TRIGGER; Schema: inventory; Owner: -
--

CREATE TRIGGER warehouse_history_immutable BEFORE DELETE OR UPDATE ON inventory.warehouse_movements FOR EACH ROW EXECUTE FUNCTION inventory.protect_warehouse_history();


--
-- Name: warehouse_holds warehouse_hold_consistency; Type: TRIGGER; Schema: inventory; Owner: -
--

CREATE CONSTRAINT TRIGGER warehouse_hold_consistency AFTER INSERT OR DELETE OR UPDATE ON inventory.warehouse_holds DEFERRABLE INITIALLY DEFERRED FOR EACH ROW EXECUTE FUNCTION inventory.validate_warehouse_stock();


--
-- Name: inventory_reservations warehouse_hold_import; Type: TRIGGER; Schema: inventory; Owner: -
--

CREATE TRIGGER warehouse_hold_import AFTER INSERT ON inventory.inventory_reservations FOR EACH ROW EXECUTE FUNCTION inventory.ensure_warehouse_hold();


--
-- Name: inventory_reservations warehouse_reservation_consistency; Type: TRIGGER; Schema: inventory; Owner: -
--

CREATE CONSTRAINT TRIGGER warehouse_reservation_consistency AFTER INSERT OR DELETE OR UPDATE ON inventory.inventory_reservations DEFERRABLE INITIALLY DEFERRED FOR EACH ROW EXECUTE FUNCTION inventory.validate_warehouse_stock();


--
-- Name: inventory_variants warehouse_variant_consistency; Type: TRIGGER; Schema: inventory; Owner: -
--

CREATE CONSTRAINT TRIGGER warehouse_variant_consistency AFTER INSERT OR DELETE OR UPDATE ON inventory.inventory_variants DEFERRABLE INITIALLY DEFERRED FOR EACH ROW EXECUTE FUNCTION inventory.validate_warehouse_stock();


--
-- Name: flash_sale_reservations flash_reservation_batch_fk; Type: FK CONSTRAINT; Schema: flash_sale; Owner: -
--

ALTER TABLE ONLY flash_sale.flash_sale_reservations
    ADD CONSTRAINT flash_reservation_batch_fk FOREIGN KEY (order_id) REFERENCES inventory.reservation_batches(order_id);


--
-- Name: flash_sale_allocations flash_sale_allocation_offer_fk; Type: FK CONSTRAINT; Schema: flash_sale; Owner: -
--

ALTER TABLE ONLY flash_sale.flash_sale_allocations
    ADD CONSTRAINT flash_sale_allocation_offer_fk FOREIGN KEY (campaign_id, product_id) REFERENCES flash_sale.flash_sale_offers(campaign_id, product_id);


--
-- Name: flash_sale_offers flash_sale_offers_campaign_id_fkey; Type: FK CONSTRAINT; Schema: flash_sale; Owner: -
--

ALTER TABLE ONLY flash_sale.flash_sale_offers
    ADD CONSTRAINT flash_sale_offers_campaign_id_fkey FOREIGN KEY (campaign_id) REFERENCES flash_sale.flash_sales(id) ON DELETE CASCADE;


--
-- Name: flash_sale_offers flash_sale_offers_product_fk; Type: FK CONSTRAINT; Schema: flash_sale; Owner: -
--

ALTER TABLE ONLY flash_sale.flash_sale_offers
    ADD CONSTRAINT flash_sale_offers_product_fk FOREIGN KEY (product_id) REFERENCES product.products(id);


--
-- Name: flash_sale_reservations flash_sale_reservations_allocation_id_fkey; Type: FK CONSTRAINT; Schema: flash_sale; Owner: -
--

ALTER TABLE ONLY flash_sale.flash_sale_reservations
    ADD CONSTRAINT flash_sale_reservations_allocation_id_fkey FOREIGN KEY (allocation_id) REFERENCES flash_sale.flash_sale_allocations(id);


--
-- Name: inventory_variants inventory_color_fk; Type: FK CONSTRAINT; Schema: inventory; Owner: -
--

ALTER TABLE ONLY inventory.inventory_variants
    ADD CONSTRAINT inventory_color_fk FOREIGN KEY (product_id, color) REFERENCES product.product_colors(product_id, color_name) DEFERRABLE INITIALLY DEFERRED;


--
-- Name: inventory_reservations inventory_reservation_batch_fk; Type: FK CONSTRAINT; Schema: inventory; Owner: -
--

ALTER TABLE ONLY inventory.inventory_reservations
    ADD CONSTRAINT inventory_reservation_batch_fk FOREIGN KEY (order_id) REFERENCES inventory.reservation_batches(order_id);


--
-- Name: inventory_reservations inventory_reservations_variant_id_fkey; Type: FK CONSTRAINT; Schema: inventory; Owner: -
--

ALTER TABLE ONLY inventory.inventory_reservations
    ADD CONSTRAINT inventory_reservations_variant_id_fkey FOREIGN KEY (variant_id) REFERENCES inventory.inventory_variants(id);


--
-- Name: inventory_variants inventory_size_fk; Type: FK CONSTRAINT; Schema: inventory; Owner: -
--

ALTER TABLE ONLY inventory.inventory_variants
    ADD CONSTRAINT inventory_size_fk FOREIGN KEY (product_id, size) REFERENCES product.product_sizes(product_id, size) DEFERRABLE INITIALLY DEFERRED;


--
-- Name: inventory_variants inventory_variants_product_fk; Type: FK CONSTRAINT; Schema: inventory; Owner: -
--

ALTER TABLE ONLY inventory.inventory_variants
    ADD CONSTRAINT inventory_variants_product_fk FOREIGN KEY (product_id) REFERENCES product.products(id);


--
-- Name: stock_movements stock_movements_order_id_fkey; Type: FK CONSTRAINT; Schema: inventory; Owner: -
--

ALTER TABLE ONLY inventory.stock_movements
    ADD CONSTRAINT stock_movements_order_id_fkey FOREIGN KEY (order_id) REFERENCES inventory.reservation_batches(order_id);


--
-- Name: stock_movements stock_movements_variant_id_fkey; Type: FK CONSTRAINT; Schema: inventory; Owner: -
--

ALTER TABLE ONLY inventory.stock_movements
    ADD CONSTRAINT stock_movements_variant_id_fkey FOREIGN KEY (variant_id) REFERENCES inventory.inventory_variants(id);


--
-- Name: warehouse_balances warehouse_balances_variant_id_fkey; Type: FK CONSTRAINT; Schema: inventory; Owner: -
--

ALTER TABLE ONLY inventory.warehouse_balances
    ADD CONSTRAINT warehouse_balances_variant_id_fkey FOREIGN KEY (variant_id) REFERENCES inventory.inventory_variants(id);


--
-- Name: warehouse_balances warehouse_balances_warehouse_id_fkey; Type: FK CONSTRAINT; Schema: inventory; Owner: -
--

ALTER TABLE ONLY inventory.warehouse_balances
    ADD CONSTRAINT warehouse_balances_warehouse_id_fkey FOREIGN KEY (warehouse_id) REFERENCES inventory.warehouses(id);


--
-- Name: warehouse_holds warehouse_holds_order_id_fkey; Type: FK CONSTRAINT; Schema: inventory; Owner: -
--

ALTER TABLE ONLY inventory.warehouse_holds
    ADD CONSTRAINT warehouse_holds_order_id_fkey FOREIGN KEY (order_id) REFERENCES inventory.reservation_batches(order_id);


--
-- Name: warehouse_holds warehouse_holds_warehouse_id_variant_id_fkey; Type: FK CONSTRAINT; Schema: inventory; Owner: -
--

ALTER TABLE ONLY inventory.warehouse_holds
    ADD CONSTRAINT warehouse_holds_warehouse_id_variant_id_fkey FOREIGN KEY (warehouse_id, variant_id) REFERENCES inventory.warehouse_balances(warehouse_id, variant_id);


--
-- Name: warehouse_movements warehouse_movements_order_id_fkey; Type: FK CONSTRAINT; Schema: inventory; Owner: -
--

ALTER TABLE ONLY inventory.warehouse_movements
    ADD CONSTRAINT warehouse_movements_order_id_fkey FOREIGN KEY (order_id) REFERENCES inventory.reservation_batches(order_id);


--
-- Name: warehouse_movements warehouse_movements_variant_id_fkey; Type: FK CONSTRAINT; Schema: inventory; Owner: -
--

ALTER TABLE ONLY inventory.warehouse_movements
    ADD CONSTRAINT warehouse_movements_variant_id_fkey FOREIGN KEY (variant_id) REFERENCES inventory.inventory_variants(id);


--
-- Name: warehouse_movements warehouse_movements_warehouse_id_fkey; Type: FK CONSTRAINT; Schema: inventory; Owner: -
--

ALTER TABLE ONLY inventory.warehouse_movements
    ADD CONSTRAINT warehouse_movements_warehouse_id_fkey FOREIGN KEY (warehouse_id) REFERENCES inventory.warehouses(id);


--
-- Name: product_colors product_colors_product_fk; Type: FK CONSTRAINT; Schema: product; Owner: -
--

ALTER TABLE ONLY product.product_colors
    ADD CONSTRAINT product_colors_product_fk FOREIGN KEY (product_id) REFERENCES product.products(id) ON DELETE CASCADE;


--
-- Name: product_sizes product_sizes_product_fk; Type: FK CONSTRAINT; Schema: product; Owner: -
--

ALTER TABLE ONLY product.product_sizes
    ADD CONSTRAINT product_sizes_product_fk FOREIGN KEY (product_id) REFERENCES product.products(id) ON DELETE CASCADE;


--
-- PostgreSQL database dump complete
--



CREATE SCHEMA catalog_ref;
ALTER TABLE product.products SET SCHEMA catalog_ref;
ALTER TABLE product.product_sizes SET SCHEMA catalog_ref;
ALTER TABLE product.product_colors SET SCHEMA catalog_ref;
ALTER VIEW product.product_details SET SCHEMA catalog_ref;
DROP SCHEMA product;
ALTER TABLE flash_sale.flash_sales SET SCHEMA catalog_ref;
ALTER TABLE flash_sale.flash_sale_offers SET SCHEMA catalog_ref;
CREATE TABLE catalog_ref.settings(id integer PRIMARY KEY,low_stock_threshold integer NOT NULL);
INSERT INTO catalog_ref.settings VALUES(1,5);
ALTER TABLE inventory.reservation_batches ADD COLUMN expires_at timestamptz, ADD COLUMN payment_confirmed_at timestamptz;
CREATE SCHEMA admin;
CREATE TABLE admin.audit_events(id text PRIMARY KEY,actor_id text NOT NULL,action text NOT NULL,resource_id text NOT NULL,created_at timestamptz NOT NULL DEFAULT CURRENT_TIMESTAMP);
CREATE TABLE admin.creation_requests(scope text NOT NULL,actor_id text NOT NULL,request_key uuid NOT NULL,submission jsonb NOT NULL,response jsonb,created_at timestamptz NOT NULL DEFAULT CURRENT_TIMESTAMP,PRIMARY KEY(scope,actor_id,request_key));

INSERT INTO inventory.warehouses(id,name,address,position,active) VALUES('default','Kho mặc định','',0,true);
