CREATE SCHEMA IF NOT EXISTS media;
CREATE TABLE media.images (
    id UUID PRIMARY KEY,
    user_id TEXT NOT NULL REFERENCES customer.customer_users(user_id),
    purpose TEXT NOT NULL CHECK (purpose IN ('ATTACHMENT', 'REVIEW', 'RETURN_EVIDENCE')),
    content_type TEXT NOT NULL CHECK (content_type = 'image/jpeg'),
    size_bytes INTEGER NOT NULL CHECK (size_bytes BETWEEN 1 AND 8388608),
    width INTEGER NOT NULL CHECK (width BETWEEN 1 AND 1600),
    height INTEGER NOT NULL CHECK (height BETWEEN 1 AND 1600),
    payload BYTEA NOT NULL,
    created_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP,
    CHECK (octet_length(payload) = size_bytes)
);
CREATE INDEX media_images_owner_created ON media.images(user_id, created_at DESC, id);
