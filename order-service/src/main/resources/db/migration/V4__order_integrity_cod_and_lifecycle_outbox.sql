ALTER TABLE ordering.orders ADD COLUMN currency TEXT NOT NULL DEFAULT 'VND' CHECK (currency='VND');
ALTER TABLE ordering.orders ADD COLUMN rejection_reconciled_at TIMESTAMPTZ;
ALTER TABLE ordering.orders RENAME COLUMN estimated_delivery TO estimated_delivery_legacy;
ALTER TABLE ordering.orders ADD COLUMN estimated_delivery DATE;
UPDATE ordering.orders SET estimated_delivery=estimated_delivery_legacy::date
WHERE estimated_delivery_legacy ~ '^\d{4}-\d{2}-\d{2}$' AND pg_input_is_valid(estimated_delivery_legacy,'date');
ALTER TABLE ordering.orders ADD CONSTRAINT orders_money_equation CHECK (total=subtotal+shipping_fee-discount);
ALTER TABLE ordering.order_items ADD CONSTRAINT order_items_money_equation CHECK (subtotal=quantity*unit_price);
ALTER TABLE ordering.order_items ADD COLUMN cart_item_revision BIGINT NOT NULL DEFAULT 0 CHECK(cart_item_revision>=0);
DROP INDEX ordering.active_cart_item_once;
CREATE UNIQUE INDEX active_cart_item_once ON ordering.order_items(user_id,cart_item_id,cart_item_revision)
WHERE active AND cart_item_id IS NOT NULL;

ALTER TABLE promotion.promotion_claims ADD CONSTRAINT promotion_claim_order_fk
    FOREIGN KEY(order_id) REFERENCES ordering.orders(id) DEFERRABLE INITIALLY DEFERRED;
ALTER TABLE promotion.promotion_claims ADD CONSTRAINT promotion_claim_one_per_order UNIQUE(order_id);

CREATE SCHEMA payment;
CREATE TABLE payment.cod_collections (
    order_id TEXT PRIMARY KEY REFERENCES ordering.orders(id),
    amount_due NUMERIC NOT NULL CHECK(amount_due>=0),
    amount_collected NUMERIC NOT NULL DEFAULT 0 CHECK(amount_collected>=0),
    currency TEXT NOT NULL DEFAULT 'VND' CHECK(currency='VND'),
    status TEXT NOT NULL CHECK(status IN ('NOT_COLLECTED','COLLECTED','VOID')),
    collection_reference TEXT,
    collected_by TEXT,
    collected_at TIMESTAMPTZ,
    legacy_unverified BOOLEAN NOT NULL DEFAULT false,
    created_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP,
    CONSTRAINT cod_evidence_check CHECK(
        (status='COLLECTED' AND amount_collected=amount_due AND collection_reference IS NOT NULL
            AND btrim(collection_reference)<>'' AND collected_by IS NOT NULL AND collected_at IS NOT NULL)
        OR (status IN ('NOT_COLLECTED','VOID') AND amount_collected=0 AND collected_at IS NULL))
);
INSERT INTO payment.cod_collections(order_id,amount_due,status,legacy_unverified,created_at,updated_at)
SELECT id,total,CASE WHEN status='CANCELLED' THEN 'VOID' ELSE 'NOT_COLLECTED' END,true,created_at,updated_at
FROM ordering.orders WHERE status<>'ABANDONED';

CREATE TABLE ordering.order_events (
    event_id TEXT PRIMARY KEY,
    order_id TEXT NOT NULL REFERENCES ordering.orders(id),
    sequence BIGINT NOT NULL CHECK(sequence>0),
    event_type TEXT NOT NULL,
    from_status TEXT,
    to_status TEXT NOT NULL,
    actor_type TEXT NOT NULL,
    actor_id TEXT,
    reason_code TEXT NOT NULL,
    occurred_at TIMESTAMPTZ NOT NULL,
    payload JSONB NOT NULL,
    schema_version INTEGER NOT NULL DEFAULT 1 CHECK(schema_version>0),
    publish_required BOOLEAN NOT NULL DEFAULT true,
    published_at TIMESTAMPTZ,
    attempts INTEGER NOT NULL DEFAULT 0 CHECK(attempts>=0),
    next_attempt_at TIMESTAMPTZ,
    claim_id TEXT,
    claimed_until TIMESTAMPTZ,
    CONSTRAINT order_events_sequence UNIQUE(order_id,sequence)
);
CREATE INDEX order_events_pending_idx ON ordering.order_events(next_attempt_at,occurred_at)
WHERE publish_required AND published_at IS NULL;

-- Preserve old event identifiers and publication evidence. Snapshot records are
-- explicitly legacy, and never replayed to customers as new notifications.
WITH old_events AS (
    SELECT 'LEGACY_SNAPSHOT:'||o.id AS event_id,o.id AS order_id,'STATUS_SNAPSHOT' AS type,o.status,
        o.updated_at AS occurred_at,NULL::timestamptz AS published_at,false AS publish_required
    FROM ordering.orders o
    UNION ALL
    SELECT 'ORDER_CREATED:'||id,id,'ORDER_CREATED','CONFIRMED',created_at,event_published_at,
        request_fingerprint IS NOT NULL
    FROM ordering.orders WHERE event_published_at IS NOT NULL OR
        (request_fingerprint IS NOT NULL AND status IN ('CONFIRMED','PROCESSING','SHIPPED','DELIVERED'))
    UNION ALL
    SELECT 'ORDER_CANCELLED:'||id,id,'ORDER_CANCELLED','CANCELLED',updated_at,cancel_event_published_at,true
    FROM ordering.orders WHERE status='CANCELLED' AND request_fingerprint IS NOT NULL
    UNION ALL
    SELECT event_id,order_id,'ORDER_'||status,status,occurred_at,published_at,true
    FROM fulfillment.order_fulfillment_events
), numbered AS (
    SELECT *,row_number() OVER(PARTITION BY order_id ORDER BY occurred_at,event_id) AS sequence FROM old_events
)
INSERT INTO ordering.order_events(event_id,order_id,sequence,event_type,to_status,actor_type,reason_code,
    occurred_at,payload,publish_required,published_at)
SELECT e.event_id,e.order_id,e.sequence,e.type,e.status,'MIGRATION','LEGACY_IMPORT',e.occurred_at,
    jsonb_build_object('eventId',e.event_id,'type',e.type,'orderId',e.order_id,'userId',o.user_id,
        'status',e.status,'total',o.total,'occurredAt',e.occurred_at,'legacy',true),
    e.publish_required,e.published_at
FROM numbered e JOIN ordering.orders o ON o.id=e.order_id;
DROP TABLE fulfillment.order_fulfillment_events;

CREATE FUNCTION ordering.protect_order_event() RETURNS trigger LANGUAGE plpgsql AS $$
BEGIN
    IF TG_OP='DELETE' OR (to_jsonb(NEW)-ARRAY['published_at','attempts','next_attempt_at','claim_id','claimed_until'])
        IS DISTINCT FROM (to_jsonb(OLD)-ARRAY['published_at','attempts','next_attempt_at','claim_id','claimed_until']) THEN
        RAISE EXCEPTION 'Order event content is immutable' USING ERRCODE='23514';
    END IF;
    RETURN NEW;
END;
$$;
CREATE TRIGGER order_event_immutable BEFORE UPDATE OR DELETE ON ordering.order_events
FOR EACH ROW EXECUTE FUNCTION ordering.protect_order_event();

CREATE FUNCTION ordering.record_order_lifecycle() RETURNS trigger LANGUAGE plpgsql AS $$
DECLARE event_key TEXT; event_kind TEXT; seq BIGINT; previous TEXT;
BEGIN
    IF TG_OP='UPDATE' AND NEW.status=OLD.status THEN RETURN NEW; END IF;
    previous := CASE WHEN TG_OP='UPDATE' THEN OLD.status ELSE NULL END;
    -- Keep the existing accepted-order notification contract/event ID.
    event_kind := CASE WHEN NEW.status='CONFIRMED' THEN 'ORDER_CREATED' ELSE 'ORDER_'||NEW.status END;
    event_key := event_kind||':'||NEW.id;
    SELECT COALESCE(max(sequence),0)+1 INTO seq FROM ordering.order_events WHERE order_id=NEW.id;
    INSERT INTO ordering.order_events(event_id,order_id,sequence,event_type,from_status,to_status,actor_type,actor_id,
        reason_code,occurred_at,payload,publish_required)
    VALUES(event_key,NEW.id,seq,event_kind,previous,NEW.status,
        COALESCE(NULLIF(current_setting('app.order_actor_type',true),''),'SYSTEM'),
        NULLIF(current_setting('app.order_actor',true),''),
        COALESCE(NULLIF(current_setting('app.order_reason',true),''),'STATUS_CHANGED'),NEW.updated_at,
        jsonb_build_object('eventId',event_key,'type',event_kind,'orderId',NEW.id,'userId',NEW.user_id,
            'status',NEW.status,'total',NEW.total,'occurredAt',NEW.updated_at),
        NEW.status IN ('CONFIRMED','PROCESSING','SHIPPED','DELIVERED','CANCELLED'));
    IF TG_OP='INSERT' AND NEW.status<>'ABANDONED' THEN
        INSERT INTO payment.cod_collections(order_id,amount_due,status)
        VALUES(NEW.id,NEW.total,CASE WHEN NEW.status='CANCELLED' THEN 'VOID' ELSE 'NOT_COLLECTED' END);
    END IF;
    IF NEW.status='CANCELLED' THEN
        UPDATE payment.cod_collections SET status='VOID',updated_at=CURRENT_TIMESTAMP
        WHERE order_id=NEW.id AND status='NOT_COLLECTED';
        WITH removed AS (DELETE FROM promotion.promotion_claims WHERE order_id=NEW.id RETURNING code)
        UPDATE promotion.promotions p SET total_uses=p.total_uses-1 FROM removed r WHERE p.code=r.code;
    END IF;
    RETURN NEW;
END;
$$;
CREATE TRIGGER order_lifecycle AFTER INSERT OR UPDATE OF status ON ordering.orders
FOR EACH ROW EXECUTE FUNCTION ordering.record_order_lifecycle();

CREATE FUNCTION ordering.validate_delivery_payment() RETURNS trigger LANGUAGE plpgsql AS $$
BEGIN
    IF NEW.status='DELIVERED' AND OLD.status<>'DELIVERED' AND NOT EXISTS(
        SELECT 1 FROM payment.cod_collections WHERE order_id=NEW.id AND status='COLLECTED' AND amount_collected=NEW.total
    ) THEN RAISE EXCEPTION 'COD evidence is required before delivery' USING ERRCODE='23514'; END IF;
    RETURN NEW;
END;
$$;
CREATE TRIGGER delivered_cod_required BEFORE UPDATE OF status ON ordering.orders
FOR EACH ROW EXECUTE FUNCTION ordering.validate_delivery_payment();

CREATE FUNCTION ordering.validate_order_item_total() RETURNS trigger LANGUAGE plpgsql AS $$
DECLARE target TEXT; subtotal_value NUMERIC; status_value TEXT; actual NUMERIC;
BEGIN
    IF TG_TABLE_NAME='orders' THEN target:=NEW.id;
    ELSE target:=COALESCE(NEW.order_id,OLD.order_id); END IF;
    SELECT subtotal,status INTO subtotal_value,status_value FROM ordering.orders WHERE id=target;
    IF status_value IS NULL OR status_value='ABANDONED' THEN RETURN NULL; END IF;
    SELECT COALESCE(sum(subtotal),0) INTO actual FROM ordering.order_items WHERE order_id=target;
    IF actual<>subtotal_value THEN RAISE EXCEPTION 'Order items total differs from order subtotal' USING ERRCODE='23514'; END IF;
    RETURN NULL;
END;
$$;
CREATE CONSTRAINT TRIGGER order_total_valid AFTER INSERT OR UPDATE ON ordering.orders
DEFERRABLE INITIALLY DEFERRED FOR EACH ROW EXECUTE FUNCTION ordering.validate_order_item_total();
CREATE CONSTRAINT TRIGGER order_items_total_valid AFTER INSERT OR UPDATE OR DELETE ON ordering.order_items
DEFERRABLE INITIALLY DEFERRED FOR EACH ROW EXECUTE FUNCTION ordering.validate_order_item_total();
