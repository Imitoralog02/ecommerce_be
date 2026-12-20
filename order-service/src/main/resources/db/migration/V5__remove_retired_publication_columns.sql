-- Publication evidence already lives in immutable ordering.order_events (V4).
-- The original columns/import receipts remain in the pre-cleanup full backup.
ALTER TABLE ordering.orders
    DROP COLUMN event_published_at,
    DROP COLUMN cancel_event_published_at,
    DROP COLUMN fulfillment_event_published_at,
    DROP COLUMN estimated_delivery_legacy;
DROP TABLE migration.business_data_migrations;
DROP SCHEMA migration;
-- Fulfillment is application orchestration; its former table was merged in V4.
DROP SCHEMA fulfillment;
