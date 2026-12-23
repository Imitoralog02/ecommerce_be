CREATE SCHEMA IF NOT EXISTS admin;
CREATE TABLE admin.audit_events(id TEXT PRIMARY KEY,actor_id TEXT NOT NULL,action TEXT NOT NULL,resource_id TEXT NOT NULL,created_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP);
ALTER TABLE review.product_reviews ADD COLUMN status TEXT NOT NULL DEFAULT 'PUBLISHED' CHECK(status IN ('PUBLISHED','PENDING','HIDDEN'));
ALTER TABLE review.product_reviews ADD COLUMN shop_reply TEXT;
ALTER TABLE review.product_reviews ADD COLUMN moderation_reason TEXT NOT NULL DEFAULT '';
CREATE SCHEMA support;
CREATE TABLE support.tickets (
 id TEXT PRIMARY KEY,user_id TEXT NOT NULL REFERENCES customer.customer_users(user_id),request_key UUID NOT NULL,submission JSONB NOT NULL,
 order_id TEXT,subject TEXT NOT NULL CHECK(length(btrim(subject)) BETWEEN 1 AND 200),topic TEXT NOT NULL CHECK(topic IN ('RETURN','SHIPPING','PAYMENT','PRODUCT','OTHER')),
 status TEXT NOT NULL CHECK(status IN ('OPEN','IN_PROGRESS','RESOLVED')),priority TEXT NOT NULL CHECK(priority IN ('HIGH','MEDIUM','LOW')),
 created_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP,updated_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP,UNIQUE(user_id,request_key)
);
CREATE INDEX support_tickets_owner_created ON support.tickets(user_id,created_at DESC,id);
CREATE TABLE support.messages(id TEXT PRIMARY KEY,ticket_id TEXT NOT NULL REFERENCES support.tickets(id),actor_id TEXT NOT NULL,actor_type TEXT NOT NULL CHECK(actor_type IN ('CUSTOMER','ADMIN')),request_key UUID NOT NULL,body TEXT NOT NULL CHECK(length(btrim(body)) BETWEEN 1 AND 4000),created_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP,UNIQUE(ticket_id,actor_id,request_key));
CREATE TABLE support.images(id TEXT PRIMARY KEY,ticket_id TEXT NOT NULL REFERENCES support.tickets(id),position INTEGER NOT NULL CHECK(position BETWEEN 0 AND 4),payload BYTEA NOT NULL,UNIQUE(ticket_id,position));
