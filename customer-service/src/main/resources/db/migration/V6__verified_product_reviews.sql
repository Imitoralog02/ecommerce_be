CREATE SCHEMA review;
CREATE TABLE review.product_reviews (
    id UUID PRIMARY KEY,
    user_id TEXT NOT NULL REFERENCES customer.customer_users(user_id),
    order_id TEXT NOT NULL,
    product_id TEXT NOT NULL,
    selected_size TEXT NOT NULL,
    selected_color TEXT NOT NULL,
    rating INTEGER NOT NULL CHECK (rating BETWEEN 1 AND 5),
    comment TEXT NOT NULL CHECK (length(btrim(comment)) BETWEEN 10 AND 2000),
    fit TEXT NOT NULL CHECK (fit IN ('SMALL','TRUE_TO_SIZE','LARGE')),
    height_cm INTEGER CHECK (height_cm BETWEEN 80 AND 250),
    weight_kg INTEGER CHECK (weight_kg BETWEEN 20 AND 300),
    source_image_ids UUID[] NOT NULL DEFAULT '{}',
    created_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP,
    UNIQUE (user_id,order_id,product_id,selected_size,selected_color),
    CHECK (cardinality(source_image_ids) <= 5)
);
CREATE INDEX product_reviews_listing ON review.product_reviews(product_id,created_at DESC,id);
CREATE TABLE review.published_images (
    id UUID PRIMARY KEY,
    review_id UUID NOT NULL REFERENCES review.product_reviews(id) ON DELETE CASCADE,
    position INTEGER NOT NULL CHECK (position BETWEEN 0 AND 4),
    payload BYTEA NOT NULL CHECK (octet_length(payload) BETWEEN 1 AND 8388608),
    UNIQUE (review_id,position)
);
CREATE TABLE review.helpful_votes (
    review_id UUID NOT NULL REFERENCES review.product_reviews(id) ON DELETE CASCADE,
    user_id TEXT NOT NULL REFERENCES customer.customer_users(user_id),
    PRIMARY KEY (review_id,user_id)
);
