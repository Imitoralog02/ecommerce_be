CREATE SCHEMA IF NOT EXISTS aftersale;
CREATE TABLE aftersale.requests (
    id UUID PRIMARY KEY,
    user_id TEXT NOT NULL REFERENCES customer.customer_users(user_id),
    request_key UUID NOT NULL,
    submission JSONB NOT NULL,
    order_id TEXT NOT NULL,
    reason TEXT NOT NULL CHECK (reason IN ('SIZE','QUALITY','NOT_AS_DESCRIBED','CHANGE_OF_MIND','OTHER')),
    solution TEXT NOT NULL CHECK (solution IN ('EXCHANGE','REFUND')),
    note TEXT NOT NULL CHECK (length(note) <= 2000),
    status TEXT NOT NULL CHECK (status IN ('SUBMITTED','APPROVED','RETURN_IN_TRANSIT','RECEIVED','EXCHANGE_SHIPPED','COMPLETED','REFUND_RECORDED','REJECTED','CANCELLED')),
    max_refund_amount NUMERIC(19,0) NOT NULL CHECK (max_refund_amount >= 0),
    refund_amount NUMERIC(19,0) CHECK (refund_amount > 0 AND refund_amount <= max_refund_amount),
    resolution_reference TEXT,
    created_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP,
    UNIQUE(user_id, request_key)
);
CREATE INDEX return_owner_created ON aftersale.requests(user_id, created_at DESC, id);
CREATE INDEX return_order ON aftersale.requests(user_id, order_id);
CREATE UNIQUE INDEX return_refund_reference ON aftersale.requests(resolution_reference) WHERE status='REFUND_RECORDED';
CREATE TABLE aftersale.items (
    request_id UUID NOT NULL REFERENCES aftersale.requests(id) ON DELETE CASCADE,
    position INTEGER NOT NULL,
    product_id TEXT NOT NULL,
    title TEXT NOT NULL,
    selected_size TEXT NOT NULL,
    selected_color TEXT NOT NULL,
    quantity INTEGER NOT NULL CHECK (quantity BETWEEN 1 AND 100),
    target_size TEXT,
    PRIMARY KEY(request_id, position),
    UNIQUE(request_id, product_id, selected_size, selected_color)
);
CREATE TABLE aftersale.evidence (
    id UUID PRIMARY KEY,
    request_id UUID NOT NULL REFERENCES aftersale.requests(id) ON DELETE CASCADE,
    position INTEGER NOT NULL CHECK (position BETWEEN 0 AND 4),
    payload BYTEA NOT NULL,
    UNIQUE(request_id, position)
);
CREATE TABLE aftersale.events (
    id UUID PRIMARY KEY,
    request_id UUID NOT NULL REFERENCES aftersale.requests(id) ON DELETE CASCADE,
    sequence INTEGER NOT NULL,
    status TEXT NOT NULL,
    note TEXT NOT NULL,
    actor_id TEXT NOT NULL,
    created_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP,
    UNIQUE(request_id, sequence)
);
