CREATE SCHEMA IF NOT EXISTS admin;
CREATE TABLE admin.audit_events(id TEXT PRIMARY KEY,actor_id TEXT NOT NULL,action TEXT NOT NULL,resource_id TEXT NOT NULL,created_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP);
CREATE INDEX catalog_admin_audit_created ON admin.audit_events(created_at DESC,id);
ALTER TABLE product.products ADD COLUMN deleted_at TIMESTAMPTZ;
CREATE SCHEMA IF NOT EXISTS storefront;
CREATE TABLE storefront.categories (
 id TEXT PRIMARY KEY,name TEXT NOT NULL CHECK(length(btrim(name)) BETWEEN 1 AND 100),
 parent_id TEXT REFERENCES storefront.categories(id),description TEXT NOT NULL DEFAULT '',
 position INTEGER NOT NULL DEFAULT 0 CHECK(position>=0),visible BOOLEAN NOT NULL DEFAULT true,
 updated_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP,CHECK(parent_id IS DISTINCT FROM id)
);
CREATE UNIQUE INDEX catalog_category_name_ci ON storefront.categories(lower(name));
INSERT INTO storefront.categories(id,name) SELECT gen_random_uuid()::text,category FROM product.products GROUP BY category;
CREATE TABLE storefront.images (
 id TEXT PRIMARY KEY,actor_id TEXT NOT NULL,request_key UUID NOT NULL,payload BYTEA NOT NULL CHECK(octet_length(payload) BETWEEN 1 AND 8388608),
 width INTEGER NOT NULL,height INTEGER NOT NULL,archived BOOLEAN NOT NULL DEFAULT false,
 created_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP,UNIQUE(actor_id,request_key)
);
CREATE TABLE storefront.image_owners(actor_id TEXT PRIMARY KEY);
CREATE TABLE storefront.product_images(product_id TEXT NOT NULL REFERENCES product.products(id),image_id TEXT NOT NULL REFERENCES storefront.images(id),position INTEGER NOT NULL CHECK(position BETWEEN 0 AND 7),PRIMARY KEY(product_id,position),UNIQUE(product_id,image_id));
CREATE TABLE storefront.banners (
 id TEXT PRIMARY KEY,title TEXT NOT NULL,subtitle TEXT NOT NULL,cta_text TEXT NOT NULL,badge_text TEXT NOT NULL,
 theme TEXT NOT NULL CHECK(theme IN ('BURGUNDY','INDIGO','NEUTRAL')),image_id TEXT REFERENCES storefront.images(id),
 target_type TEXT NOT NULL CHECK(target_type IN ('HOME','PRODUCT','CATEGORY','SUPPORT','RETURNS')),target_value TEXT,
 position INTEGER NOT NULL CHECK(position>=0),active BOOLEAN NOT NULL DEFAULT false,
 starts_at TIMESTAMPTZ,ends_at TIMESTAMPTZ,created_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP,
 updated_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP,CHECK(ends_at IS NULL OR starts_at IS NULL OR ends_at>starts_at)
);
CREATE TABLE storefront.banner_clicks(banner_id TEXT NOT NULL REFERENCES storefront.banners(id),event_key UUID NOT NULL,created_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP,PRIMARY KEY(banner_id,event_key));
CREATE TABLE storefront.settings(id INTEGER PRIMARY KEY CHECK(id=1),app_name TEXT NOT NULL,support_email TEXT NOT NULL,hotline TEXT NOT NULL,low_stock_threshold INTEGER NOT NULL CHECK(low_stock_threshold>=0));
INSERT INTO storefront.settings VALUES (1,'NÉORA','','',5);
