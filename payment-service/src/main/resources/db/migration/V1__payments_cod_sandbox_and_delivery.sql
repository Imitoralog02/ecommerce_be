CREATE SCHEMA payment;
CREATE TABLE payment.order_context(
 order_id text PRIMARY KEY,user_id text NOT NULL,amount numeric NOT NULL CHECK(amount>=0),
 currency text NOT NULL DEFAULT 'VND' CHECK(currency='VND'),method text NOT NULL,
 order_status text NOT NULL,expires_at timestamptz,created_at timestamptz NOT NULL DEFAULT CURRENT_TIMESTAMP
);
--
-- PostgreSQL database dump
--


-- Dumped from database version 17.12 (Debian 17.12-1.pgdg13+1)
-- Dumped by pg_dump version 17.12 (Debian 17.12-1.pgdg13+1)




--
-- Name: cod_collections; Type: TABLE; Schema: payment; Owner: -
--

CREATE TABLE payment.cod_collections (
    order_id text NOT NULL,
    amount_due numeric NOT NULL,
    amount_collected numeric DEFAULT 0 NOT NULL,
    currency text DEFAULT 'VND'::text NOT NULL,
    status text NOT NULL,
    collection_reference text,
    collected_by text,
    collected_at timestamp with time zone,
    legacy_unverified boolean DEFAULT false NOT NULL,
    created_at timestamp with time zone DEFAULT CURRENT_TIMESTAMP NOT NULL,
    updated_at timestamp with time zone DEFAULT CURRENT_TIMESTAMP NOT NULL,
    CONSTRAINT cod_collections_amount_collected_check CHECK ((amount_collected >= (0)::numeric)),
    CONSTRAINT cod_collections_amount_due_check CHECK ((amount_due >= (0)::numeric)),
    CONSTRAINT cod_collections_currency_check CHECK ((currency = 'VND'::text)),
    CONSTRAINT cod_collections_status_check CHECK ((status = ANY (ARRAY['NOT_COLLECTED'::text, 'COLLECTED'::text, 'VOID'::text]))),
    CONSTRAINT cod_evidence_check CHECK ((((status = 'COLLECTED'::text) AND (amount_collected = amount_due) AND (collection_reference IS NOT NULL) AND (btrim(collection_reference) <> ''::text) AND (collected_by IS NOT NULL) AND (collected_at IS NOT NULL)) OR ((status = ANY (ARRAY['NOT_COLLECTED'::text, 'VOID'::text])) AND (amount_collected = (0)::numeric) AND (collected_at IS NULL))))
);


--
-- Name: cod_collections cod_collections_pkey; Type: CONSTRAINT; Schema: payment; Owner: -
--

ALTER TABLE ONLY payment.cod_collections
    ADD CONSTRAINT cod_collections_pkey PRIMARY KEY (order_id);


--
-- Name: cod_collections cod_collections_order_id_fkey; Type: FK CONSTRAINT; Schema: payment; Owner: -
--

ALTER TABLE ONLY payment.cod_collections
    ADD CONSTRAINT cod_collections_order_id_fkey FOREIGN KEY (order_id) REFERENCES payment.order_context(order_id);


--
-- PostgreSQL database dump complete
--



CREATE TABLE payment.attempts(
 id uuid PRIMARY KEY,order_id text NOT NULL REFERENCES payment.order_context(order_id),request_key uuid NOT NULL,
 invoice text NOT NULL UNIQUE,checkout_token text NOT NULL UNIQUE,amount numeric NOT NULL CHECK(amount>0),
 currency text NOT NULL DEFAULT 'VND' CHECK(currency='VND'),status text NOT NULL CHECK(status IN('PENDING','SUCCEEDED','FAILED','EXPIRED','CANCELLED','REFUNDED')),
 provider_order_id text,provider_transaction_id text UNIQUE,expires_at timestamptz NOT NULL,
 created_at timestamptz NOT NULL DEFAULT CURRENT_TIMESTAMP,updated_at timestamptz NOT NULL DEFAULT CURRENT_TIMESTAMP,next_check_at timestamptz,
 UNIQUE(order_id,request_key)
);
CREATE UNIQUE INDEX one_pending_checkout_per_order ON payment.attempts(order_id) WHERE status='PENDING';
CREATE TABLE payment.webhook_receipts(
 event_key text PRIMARY KEY,attempt_id uuid NOT NULL REFERENCES payment.attempts(id),notification_type text NOT NULL,
 provider_transaction_id text NOT NULL,amount numeric NOT NULL,currency text NOT NULL,
 received_at timestamptz NOT NULL DEFAULT CURRENT_TIMESTAMP
);
CREATE TABLE payment.refunds(
 id uuid PRIMARY KEY,order_id text NOT NULL REFERENCES payment.order_context(order_id),attempt_id uuid REFERENCES payment.attempts(id),
 amount numeric NOT NULL CHECK(amount>=0),reason text NOT NULL,status text NOT NULL CHECK(status IN('REVIEW_REQUIRED','REFUNDED')),
 provider_reference text,created_at timestamptz NOT NULL DEFAULT CURRENT_TIMESTAMP,updated_at timestamptz NOT NULL DEFAULT CURRENT_TIMESTAMP,
 UNIQUE(order_id,reason),UNIQUE(attempt_id)
);
CREATE TABLE payment.outbox(
 id uuid PRIMARY KEY,order_id text NOT NULL,event_type text NOT NULL,payload jsonb NOT NULL,
 created_at timestamptz NOT NULL DEFAULT CURRENT_TIMESTAMP,published_at timestamptz,
 attempts integer NOT NULL DEFAULT 0 CHECK(attempts>=0),next_attempt_at timestamptz,
 claim_id uuid,claimed_until timestamptz
);
CREATE INDEX payment_outbox_pending ON payment.outbox(created_at,id) WHERE published_at IS NULL;
