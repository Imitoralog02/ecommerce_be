# ecommerce_notification

Generated from PostgreSQL after Flyway. Entity names use schema_table; cross-module parents keep their owning schema prefix.

## admin

```mermaid
erDiagram
    admin_audit_events {
        text id PK
        text actor_id
        text action
        text resource_id
        timestamptz created_at
    }
```

## inbox

```mermaid
erDiagram
    inbox_campaign_recipients {
        text campaign_id PK,FK
        text user_id PK
        text notification_id
    }
    inbox_campaigns {
        text id PK
        text actor_id
        uuid request_key
        jsonb submission
        text title
        text message
        text status
        timestamptz created_at
        timestamptz sent_at
    }
    inbox_notifications {
        text id PK
        text user_id
        text type
        text title
        text message
        text reference_id
        bool is_read
        timestamptz created_at
    }
    inbox_campaigns ||--o{ inbox_campaign_recipients : "campaign_id"
```
