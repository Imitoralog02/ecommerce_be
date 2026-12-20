-- NOTIFICATION: create notifications.
-- Columns, keys and checks are grouped in CREATE TABLE for maintenance.
-- Uses the current Flyway schema (public locally).

-- Table: notifications
CREATE TABLE notifications (
    id TEXT NOT NULL,
    user_id TEXT NOT NULL,
    type TEXT NOT NULL,
    title TEXT NOT NULL,
    message TEXT NOT NULL,
    reference_id TEXT,
    is_read BOOLEAN DEFAULT FALSE NOT NULL,
    created_at TIMESTAMPTZ NOT NULL,
    CONSTRAINT notifications_pkey PRIMARY KEY (id)
);

CREATE INDEX notifications_user_created_idx ON notifications (user_id, created_at DESC, id);

-- Import receipt: flash_notification_migrations
CREATE TABLE flash_notification_migrations (
    id TEXT NOT NULL,
    source_sha256 TEXT NOT NULL,
    imported_at TIMESTAMPTZ DEFAULT CURRENT_TIMESTAMP NOT NULL,
    CONSTRAINT flash_notification_migrations_pkey PRIMARY KEY (id)
);
