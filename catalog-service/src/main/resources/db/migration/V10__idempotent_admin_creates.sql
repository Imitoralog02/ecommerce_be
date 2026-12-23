CREATE TABLE admin.creation_requests (
    scope TEXT NOT NULL,
    actor_id TEXT NOT NULL,
    request_key UUID NOT NULL,
    submission JSONB NOT NULL,
    response JSONB,
    created_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP,
    PRIMARY KEY(scope,actor_id,request_key)
);
