# ecommerce_payment

Generated from PostgreSQL after Flyway. Entity names use schema_table; cross-module parents keep their owning schema prefix.

## payment

```mermaid
erDiagram
    payment_attempts {
        uuid id PK
        text order_id FK
        uuid request_key
        text invoice
        text checkout_token
        numeric amount
        text currency
        text status
        text provider_order_id
        text provider_transaction_id
        timestamptz expires_at
        timestamptz created_at
        timestamptz updated_at
        timestamptz next_check_at
        text environment
    }
    payment_cod_collections {
        text order_id PK,FK
        numeric amount_due
        numeric amount_collected
        text currency
        text status
        text collection_reference
        text collected_by
        timestamptz collected_at
        bool legacy_unverified
        timestamptz created_at
        timestamptz updated_at
    }
    payment_order_context {
        text order_id PK
        text user_id
        numeric amount
        text currency
        text method
        text order_status
        timestamptz expires_at
        timestamptz created_at
    }
    payment_outbox {
        uuid id PK
        text order_id
        text event_type
        jsonb payload
        timestamptz created_at
        timestamptz published_at
        int4 attempts
        timestamptz next_attempt_at
        uuid claim_id
        timestamptz claimed_until
    }
    payment_refunds {
        uuid id PK
        text order_id FK
        uuid attempt_id FK
        numeric amount
        text reason
        text status
        text provider_reference
        timestamptz created_at
        timestamptz updated_at
    }
    payment_webhook_receipts {
        text event_key PK
        uuid attempt_id FK
        text notification_type
        text provider_transaction_id
        numeric amount
        text currency
        timestamptz received_at
        text environment PK,FK
    }
    payment_order_context ||--o{ payment_attempts : "order_id"
    payment_order_context ||--o| payment_cod_collections : "order_id"
    payment_attempts ||--o| payment_refunds : "attempt_id"
    payment_order_context ||--o{ payment_refunds : "order_id"
    payment_attempts ||--o{ payment_webhook_receipts : "attempt_id,environment"
    payment_attempts ||--o{ payment_webhook_receipts : "attempt_id"
```
