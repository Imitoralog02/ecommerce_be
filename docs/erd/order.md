# ecommerce_order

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
    admin_creation_requests {
        text scope PK
        text actor_id PK
        uuid request_key PK
        jsonb submission
        jsonb response
        timestamptz created_at
    }
    admin_manual_orders {
        text order_id PK,FK
        text created_by
        timestamptz created_at
    }
    admin_order_notes {
        text order_id PK,FK
        text note
        text updated_by
        timestamptz updated_at
    }
    ordering_orders ||--o| admin_manual_orders : "order_id"
    ordering_orders ||--o| admin_order_notes : "order_id"
```

## ordering

```mermaid
erDiagram
    ordering_order_events {
        text event_id PK
        text order_id FK
        int8 sequence
        text event_type
        text from_status
        text to_status
        text actor_type
        text actor_id
        text reason_code
        timestamptz occurred_at
        jsonb payload
        int4 schema_version
        bool publish_required
        timestamptz published_at
        int4 attempts
        timestamptz next_attempt_at
        text claim_id
        timestamptz claimed_until
    }
    ordering_order_items {
        text order_id PK,FK
        int4 position PK
        text user_id
        bool active
        text cart_item_id
        text product_id
        text title
        text image_path
        text selected_size
        text selected_color
        int4 quantity
        numeric unit_price
        numeric subtotal
        text flash_sale_id
        int8 cart_item_revision
    }
    ordering_orders {
        text id PK
        text user_id
        text status
        text inventory_state
        numeric subtotal
        numeric shipping_fee
        numeric discount
        numeric total
        text shipping_type
        text payment_type
        text recipient_name
        text phone
        text address_line
        text request_fingerprint
        timestamptz inventory_claimed_until
        timestamptz cart_cleared_at
        text tracking_number
        timestamptz created_at
        timestamptz updated_at
        text coupon_code
        text inventory_claim_id
        text currency
        timestamptz rejection_reconciled_at
        date estimated_delivery
        timestamptz payment_expires_at
    }
    ordering_orders ||--o{ ordering_order_events : "order_id"
    ordering_orders ||--o{ ordering_order_items : "order_id"
```

## payment

```mermaid
erDiagram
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
    payment_event_receipts {
        uuid event_id PK
        text order_id FK
        timestamptz received_at
    }
    payment_online_status {
        text order_id PK,FK
        text status
        numeric amount
        text currency
        uuid attempt_id
        timestamptz updated_at
    }
    ordering_orders ||--o| payment_cod_collections : "order_id"
    ordering_orders ||--o{ payment_event_receipts : "order_id"
    ordering_orders ||--o| payment_online_status : "order_id"
```

## promotion

```mermaid
erDiagram
    promotion_promotion_claims {
        text code PK,FK
        text order_id PK,FK
        text user_id
        timestamptz claimed_at
    }
    promotion_promotions {
        text code PK
        text title
        text type
        numeric value
        numeric min_subtotal
        numeric max_discount
        timestamptz starts_at
        timestamptz ends_at
        bool active
        int4 max_total_uses
        int4 max_uses_per_user
        int4 total_uses
        timestamptz archived_at
    }
    ordering_orders ||--o| promotion_promotion_claims : "order_id"
    promotion_promotions ||--o{ promotion_promotion_claims : "code"
```

## reporting

```mermaid
erDiagram
    reporting_test_accounts {
        text user_id PK
        text reason
        text classified_by
        timestamptz classified_at
    }
```
