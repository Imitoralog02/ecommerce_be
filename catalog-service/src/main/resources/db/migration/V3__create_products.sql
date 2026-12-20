-- Complete catalog data. Existing MongoDB products are imported separately,
-- preserving identifiers, prices, metadata, list order and original timestamps.
CREATE TABLE products (
    id TEXT NOT NULL,
    piece_number TEXT NOT NULL,
    title TEXT NOT NULL,
    brand TEXT NOT NULL,
    sub_category TEXT,
    category TEXT NOT NULL,
    price NUMERIC NOT NULL,
    original_price NUMERIC,
    composition TEXT,
    description TEXT,
    image_type TEXT,
    image_path TEXT,
    tag TEXT,
    hero_piece BOOLEAN NOT NULL,
    rating DOUBLE PRECISION NOT NULL,
    review_count INTEGER NOT NULL,
    sold_count INTEGER NOT NULL,
    active BOOLEAN NOT NULL,
    created_at TIMESTAMPTZ NOT NULL,
    updated_at TIMESTAMPTZ NOT NULL,
    CONSTRAINT products_pkey PRIMARY KEY (id),
    CONSTRAINT products_piece_number_key UNIQUE (piece_number),
    CONSTRAINT products_price_check CHECK (price >= 0),
    CONSTRAINT products_original_price_check CHECK (original_price >= 0),
    CONSTRAINT products_rating_check CHECK (rating >= 0 AND rating <= 5),
    CONSTRAINT products_review_count_check CHECK (review_count >= 0),
    CONSTRAINT products_sold_count_check CHECK (sold_count >= 0)
);
CREATE INDEX products_active_created_idx ON products (created_at DESC, id) WHERE active;
CREATE INDEX products_category_idx ON products (lower(category)) WHERE active;

CREATE TABLE product_sizes (
    product_id TEXT NOT NULL,
    position INTEGER NOT NULL,
    size TEXT NOT NULL,
    CONSTRAINT product_sizes_pkey PRIMARY KEY (product_id, position),
    CONSTRAINT product_sizes_position_check CHECK (position >= 0),
    CONSTRAINT product_sizes_product_size_key UNIQUE (product_id, size),
    CONSTRAINT product_sizes_product_fk FOREIGN KEY (product_id) REFERENCES products(id) ON DELETE CASCADE
);

CREATE TABLE product_colors (
    product_id TEXT NOT NULL,
    position INTEGER NOT NULL,
    color_code TEXT NOT NULL,
    color_name TEXT NOT NULL,
    CONSTRAINT product_colors_pkey PRIMARY KEY (product_id, position),
    CONSTRAINT product_colors_position_check CHECK (position >= 0),
    CONSTRAINT product_colors_product_name_key UNIQUE (product_id, color_name),
    CONSTRAINT product_colors_product_fk FOREIGN KEY (product_id) REFERENCES products(id) ON DELETE CASCADE
);

CREATE TABLE product_data_migrations (
    id TEXT NOT NULL,
    source_sha256 TEXT NOT NULL,
    imported_at TIMESTAMPTZ DEFAULT CURRENT_TIMESTAMP NOT NULL,
    CONSTRAINT product_data_migrations_pkey PRIMARY KEY (id)
);

-- Each ordered array is reconstructed without a size/color cartesian product.
CREATE VIEW product_details AS
SELECT p.*,
    ARRAY(SELECT s.size FROM product_sizes s WHERE s.product_id = p.id ORDER BY s.position) AS available_sizes,
    ARRAY(SELECT c.color_code FROM product_colors c WHERE c.product_id = p.id ORDER BY c.position) AS available_colors,
    ARRAY(SELECT c.color_name FROM product_colors c WHERE c.product_id = p.id ORDER BY c.position) AS color_names
FROM products p;

-- Enforced for all new writes; historical rows are validated after product import.
ALTER TABLE inventory_variants ADD CONSTRAINT inventory_variants_product_fk
    FOREIGN KEY (product_id) REFERENCES products(id) NOT VALID;
ALTER TABLE flash_sale_offers ADD CONSTRAINT flash_sale_offers_product_fk
    FOREIGN KEY (product_id) REFERENCES products(id) NOT VALID;
DO $$
BEGIN
    IF NOT EXISTS (SELECT 1 FROM inventory_variants) THEN
        ALTER TABLE inventory_variants VALIDATE CONSTRAINT inventory_variants_product_fk;
    END IF;
    IF NOT EXISTS (SELECT 1 FROM flash_sale_offers) THEN
        ALTER TABLE flash_sale_offers VALIDATE CONSTRAINT flash_sale_offers_product_fk;
    END IF;
END;
$$;
