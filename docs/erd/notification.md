# ecommerce_notification

Generated from PostgreSQL after Flyway. Entity names use schema_table; cross-module parents keep their owning schema prefix.

## inbox

```mermaid
erDiagram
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
```
