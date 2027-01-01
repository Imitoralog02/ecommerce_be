-- Order owns delivery decisions, Payment owns collection/provider evidence.
-- Existing COD rows remain unchanged as a local receipt projection for old APIs/reports.
ALTER TABLE ordering.orders ADD COLUMN payment_expires_at timestamptz;
CREATE TABLE payment.online_status(
 order_id text PRIMARY KEY REFERENCES ordering.orders(id),status text NOT NULL CHECK(status IN('PAID','REFUND_REVIEW','REFUNDED')),
 amount numeric NOT NULL CHECK(amount>=0),currency text NOT NULL CHECK(currency='VND'),attempt_id uuid NOT NULL,
 updated_at timestamptz NOT NULL DEFAULT CURRENT_TIMESTAMP
);
CREATE TABLE payment.event_receipts(event_id uuid PRIMARY KEY,order_id text NOT NULL REFERENCES ordering.orders(id),received_at timestamptz NOT NULL DEFAULT CURRENT_TIMESTAMP);
CREATE OR REPLACE FUNCTION ordering.record_order_lifecycle()
 RETURNS trigger
 LANGUAGE plpgsql
AS $function$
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
    IF TG_OP='INSERT' AND NEW.status<>'ABANDONED' AND NEW.payment_type<>'SEPAY_SANDBOX' THEN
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
$function$;


CREATE OR REPLACE FUNCTION ordering.validate_delivery_payment() RETURNS trigger LANGUAGE plpgsql AS $$
BEGIN
 IF NEW.status='DELIVERED' AND OLD.status<>'DELIVERED' THEN
  IF NEW.payment_type='SEPAY_SANDBOX' THEN
   IF NOT EXISTS(SELECT 1 FROM payment.online_status WHERE order_id=NEW.id AND status='PAID' AND amount=NEW.total AND currency=NEW.currency) THEN
    RAISE EXCEPTION 'Verified online payment is required before delivery' USING ERRCODE='23514';
   END IF;
  ELSIF NOT EXISTS(SELECT 1 FROM payment.cod_collections WHERE order_id=NEW.id AND status='COLLECTED' AND amount_collected=NEW.total) THEN
   RAISE EXCEPTION 'COD evidence is required before delivery' USING ERRCODE='23514';
  END IF;
 END IF;
 RETURN NEW;
END; $$;
