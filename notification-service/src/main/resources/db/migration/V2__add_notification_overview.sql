CREATE VIEW notification_overview AS
SELECT user_id, count(*) AS notification_count,
       count(*) FILTER (WHERE NOT is_read) AS unread_count, max(created_at) AS latest_notification_at,
       jsonb_agg(to_jsonb(n) ORDER BY created_at DESC, id) AS notifications
FROM notifications n GROUP BY user_id;
