CREATE TABLE admin.creation_requests (
    scope TEXT NOT NULL,
    actor_id TEXT NOT NULL,
    request_key UUID NOT NULL,
    submission JSONB NOT NULL,
    response JSONB,
    created_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP,
    PRIMARY KEY(scope,actor_id,request_key)
);
CREATE TABLE admin.manual_orders (
    order_id TEXT PRIMARY KEY REFERENCES ordering.orders(id),
    created_by TEXT NOT NULL,
    created_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP
);
