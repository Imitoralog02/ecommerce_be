# ecommerce_customer

Generated from PostgreSQL after Flyway. Entity names use schema_table; cross-module parents keep their owning schema prefix.

## address

```mermaid
erDiagram
    address_shipping_addresses {
        text id PK
        text user_id FK
        text recipient_name
        text phone_number
        text street_address
        text ward
        text district
        text city
        bool is_default
        text label
        timestamptz created_at
        timestamptz updated_at
    }
    customer_customer_users ||--o{ address_shipping_addresses : "user_id"
```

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

## aftersale

```mermaid
erDiagram
    aftersale_events {
        uuid id PK
        uuid request_id FK
        int4 sequence
        text status
        text note
        text actor_id
        timestamptz created_at
    }
    aftersale_evidence {
        uuid id PK
        uuid request_id FK
        int4 position
        bytea payload
    }
    aftersale_items {
        uuid request_id PK,FK
        int4 position PK
        text product_id
        text title
        text selected_size
        text selected_color
        int4 quantity
        text target_size
    }
    aftersale_requests {
        uuid id PK
        text user_id FK
        uuid request_key
        jsonb submission
        text order_id
        text reason
        text solution
        text note
        text status
        numeric max_refund_amount
        numeric refund_amount
        text resolution_reference
        timestamptz created_at
        timestamptz updated_at
    }
    aftersale_requests ||--o{ aftersale_events : "request_id"
    aftersale_requests ||--o{ aftersale_evidence : "request_id"
    aftersale_requests ||--o{ aftersale_items : "request_id"
    customer_customer_users ||--o{ aftersale_requests : "user_id"
```

## customer

```mermaid
erDiagram
    customer_customer_users {
        text user_id PK
    }
```

## media

```mermaid
erDiagram
    media_images {
        uuid id PK
        text user_id FK
        text purpose
        text content_type
        int4 size_bytes
        int4 width
        int4 height
        bytea payload
        timestamptz created_at
    }
    customer_customer_users ||--o{ media_images : "user_id"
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

## review

```mermaid
erDiagram
    review_helpful_votes {
        uuid review_id PK,FK
        text user_id PK,FK
    }
    review_product_reviews {
        uuid id PK
        text user_id FK
        text order_id
        text product_id
        text selected_size
        text selected_color
        int4 rating
        text comment
        text fit
        int4 height_cm
        int4 weight_kg
        _uuid source_image_ids
        timestamptz created_at
        text status
        text shop_reply
        text moderation_reason
    }
    review_published_images {
        uuid id PK
        uuid review_id FK
        int4 position
        bytea payload
    }
    review_product_reviews ||--o{ review_helpful_votes : "review_id"
    customer_customer_users ||--o{ review_helpful_votes : "user_id"
    customer_customer_users ||--o{ review_product_reviews : "user_id"
    review_product_reviews ||--o{ review_published_images : "review_id"
```

## support

```mermaid
erDiagram
    support_images {
        text id PK
        text ticket_id FK
        int4 position
        bytea payload
    }
    support_messages {
        text id PK
        text ticket_id FK
        text actor_id
        text actor_type
        uuid request_key
        text body
        timestamptz created_at
    }
    support_tickets {
        text id PK
        text user_id FK
        uuid request_key
        jsonb submission
        text order_id
        text subject
        text topic
        text status
        text priority
        timestamptz created_at
        timestamptz updated_at
    }
    support_tickets ||--o{ support_images : "ticket_id"
    support_tickets ||--o{ support_messages : "ticket_id"
    customer_customer_users ||--o{ support_tickets : "user_id"
```

## wishlist

```mermaid
erDiagram
    wishlist_wishlist_items {
        text user_id PK,FK
        text product_id PK
        timestamptz added_at
    }
    customer_customer_users ||--o{ wishlist_wishlist_items : "user_id"
```
