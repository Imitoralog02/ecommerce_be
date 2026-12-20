-- Order lines retain the purchased product/price snapshot, including old orders.
CREATE VIEW order_overview AS
SELECT o.*,
       (SELECT count(*) FROM order_items i WHERE i.order_id = o.id) AS line_count,
       COALESCE((SELECT sum(i.quantity) FROM order_items i WHERE i.order_id = o.id), 0) AS item_quantity,
       COALESCE((SELECT jsonb_agg(to_jsonb(i) ORDER BY i.position)
                 FROM order_items i WHERE i.order_id = o.id), '[]'::jsonb) AS items,
       COALESCE((SELECT jsonb_agg(to_jsonb(e) ORDER BY e.occurred_at, e.event_id)
                 FROM order_fulfillment_events e WHERE e.order_id = o.id), '[]'::jsonb) AS fulfillment_events
FROM orders o;

CREATE VIEW promotion_overview AS
SELECT p.*, (SELECT count(*) FROM promotion_claims c WHERE c.code = p.code) AS claim_count,
       COALESCE((SELECT jsonb_agg(to_jsonb(c) ORDER BY c.claimed_at, c.order_id)
                 FROM promotion_claims c WHERE c.code = p.code), '[]'::jsonb) AS claims
FROM promotions p;
