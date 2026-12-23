CREATE SCHEMA IF NOT EXISTS admin;
CREATE TABLE admin.audit_events(id TEXT PRIMARY KEY,actor_id TEXT NOT NULL,action TEXT NOT NULL,resource_id TEXT NOT NULL,created_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP);
CREATE TABLE inbox.campaigns (
    id TEXT PRIMARY KEY,actor_id TEXT NOT NULL,request_key UUID NOT NULL,submission JSONB NOT NULL,
    title TEXT NOT NULL CHECK(length(title) BETWEEN 1 AND 150),message TEXT NOT NULL CHECK(length(message) BETWEEN 1 AND 2000),
    status TEXT NOT NULL CHECK(status IN ('DRAFT','SENT','CANCELLED')),created_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP,sent_at TIMESTAMPTZ,
    UNIQUE(actor_id,request_key)
);
CREATE TABLE inbox.campaign_recipients (
    campaign_id TEXT NOT NULL REFERENCES inbox.campaigns(id),user_id TEXT NOT NULL,notification_id TEXT NOT NULL UNIQUE,
    PRIMARY KEY(campaign_id,user_id)
);
