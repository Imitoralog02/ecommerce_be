-- Read-only, live views for pgAdmin. No duplicate product or stock data is stored.
CREATE VIEW inventory_details AS
SELECT v.id, v.product_id, p.piece_number, p.title, p.image_path,
       v.size, v.color, v.available,
       COALESCE((SELECT sum(r.quantity) FROM inventory_reservations r WHERE r.variant_id = v.id), 0) AS reserved,
       COALESCE((SELECT jsonb_agg(to_jsonb(r) ORDER BY r.order_id)
                 FROM inventory_reservations r WHERE r.variant_id = v.id), '[]'::jsonb) AS reservations
FROM inventory_variants v JOIN products p ON p.id = v.product_id;

CREATE VIEW flash_sale_details AS
SELECT s.id AS campaign_id, s.title AS campaign_title, s.starts_at, s.ends_at, s.active,
       o.product_id, p.title AS product_title, p.image_path, p.price AS regular_price,
       o.sale_price, o.quota, a.capacity, a.available, o.position
FROM flash_sales s JOIN flash_sale_offers o ON o.campaign_id = s.id
JOIN products p ON p.id = o.product_id
LEFT JOIN flash_sale_allocations a ON a.campaign_id = s.id AND a.product_id = o.product_id;

CREATE VIEW product_overview AS
SELECT p.*,
       COALESCE((SELECT sum(v.available) FROM inventory_variants v WHERE v.product_id = p.id), 0) AS total_available,
       COALESCE((SELECT jsonb_agg(to_jsonb(v) ORDER BY v.size, v.color)
                 FROM inventory_details v WHERE v.product_id = p.id), '[]'::jsonb) AS variants,
       COALESCE((SELECT jsonb_agg(to_jsonb(s) ORDER BY s.starts_at DESC, s.campaign_id)
                 FROM flash_sale_details s WHERE s.product_id = p.id), '[]'::jsonb) AS flash_sales
FROM product_details p;

CREATE VIEW category_overview AS
SELECT category, count(*) AS product_count, min(price) AS min_price, max(price) AS max_price,
       array_agg(id ORDER BY created_at DESC, id) AS product_ids
FROM products WHERE active GROUP BY category;
