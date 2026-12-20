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

## customer

```mermaid
erDiagram
    customer_customer_users {
        text user_id PK
    }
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
