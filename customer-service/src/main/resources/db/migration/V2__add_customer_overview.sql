-- Authentication profiles remain owned by Auth. Recipient names/phones below
-- belong to shipping addresses, not a duplicated account profile.
CREATE VIEW customer_overview AS
SELECT c.user_id, a.recipient_name AS default_recipient_name, a.phone_number AS default_phone,
       a.street_address AS default_street_address, a.ward, a.district, a.city,
       (SELECT count(*) FROM shipping_addresses x WHERE x.user_id = c.user_id) AS address_count,
       (SELECT count(*) FROM wishlist_items w WHERE w.user_id = c.user_id) AS wishlist_count,
       COALESCE((SELECT jsonb_agg(to_jsonb(x) ORDER BY x.is_default DESC, x.created_at DESC, x.id)
                 FROM shipping_addresses x WHERE x.user_id = c.user_id), '[]'::jsonb) AS addresses,
       COALESCE((SELECT jsonb_agg(to_jsonb(w) ORDER BY w.added_at DESC, w.product_id)
                 FROM wishlist_items w WHERE w.user_id = c.user_id), '[]'::jsonb) AS wishlist
FROM customer_users c LEFT JOIN shipping_addresses a ON a.user_id = c.user_id AND a.is_default;
