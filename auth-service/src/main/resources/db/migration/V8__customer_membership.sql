CREATE TABLE admin.customer_memberships (
    user_id TEXT PRIMARY KEY REFERENCES account.users(id),
    tier TEXT NOT NULL DEFAULT 'NEW' CHECK (tier IN ('NEW','SILVER','GOLD','VIP')),
    points INTEGER NOT NULL DEFAULT 0 CHECK (points >= 0),
    updated_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP
);
CREATE TABLE admin.customer_membership_events (
    id UUID PRIMARY KEY,
    actor_id TEXT NOT NULL,
    request_key UUID NOT NULL,
    user_id TEXT NOT NULL REFERENCES account.users(id),
    delta INTEGER NOT NULL,
    requested_tier TEXT,
    reason TEXT NOT NULL,
    points_after INTEGER NOT NULL,
    tier_after TEXT NOT NULL,
    created_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP,
    UNIQUE(actor_id,request_key)
);
CREATE INDEX customer_membership_events_user ON admin.customer_membership_events(user_id,created_at DESC,id);
