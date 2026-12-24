# ecommerce_catalog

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
```

## flash_sale

```mermaid
erDiagram
    flash_sale_flash_sale_allocations {
        text id PK
        text campaign_id FK
        text product_id FK
        int4 capacity
        int4 available
    }
    flash_sale_flash_sale_offers {
        text campaign_id PK,FK
        text product_id PK,FK
        int4 position
        numeric sale_price
        int4 quota
    }
    flash_sale_flash_sale_reservations {
        text allocation_id PK,FK
        text order_id PK,FK
        int4 quantity
    }
    flash_sale_flash_sales {
        text id PK
        text title
        timestamptz starts_at
        timestamptz ends_at
        bool active
        timestamptz archived_at
    }
    flash_sale_flash_sale_offers ||--o| flash_sale_flash_sale_allocations : "campaign_id,product_id"
    flash_sale_flash_sales ||--o{ flash_sale_flash_sale_offers : "campaign_id"
    product_products ||--o{ flash_sale_flash_sale_offers : "product_id"
    inventory_reservation_batches ||--o{ flash_sale_flash_sale_reservations : "order_id"
    flash_sale_flash_sale_allocations ||--o{ flash_sale_flash_sale_reservations : "allocation_id"
```

## inventory

```mermaid
erDiagram
    inventory_inventory_reservations {
        text variant_id PK,FK
        text order_id PK,FK
        int4 quantity
    }
    inventory_inventory_variants {
        text id PK
        text product_id FK
        text size FK
        text color FK
        int4 available
        bool active
    }
    inventory_reservation_batches {
        text order_id PK
        text lines_fingerprint
        text state
        bool legacy_import
        timestamptz created_at
        timestamptz updated_at
    }
    inventory_stock_movements {
        text id PK
        text variant_id FK
        text order_id FK
        text operation_key
        text kind
        int4 quantity
        int4 delta_available
        int4 available_after
        text actor_type
        text actor_id
        text reason
        timestamptz occurred_at
    }
    inventory_warehouse_balances {
        text warehouse_id PK,FK
        text variant_id PK,FK
        int4 available
    }
    inventory_warehouse_holds {
        text warehouse_id PK,FK
        text variant_id PK,FK
        text order_id PK,FK
        int4 quantity
    }
    inventory_warehouse_movements {
        text id PK
        text warehouse_id FK
        text variant_id FK
        text order_id FK
        text kind
        int4 quantity
        int4 delta_available
        int4 available_after
        text operation_key
        text actor_id
        text reason
        timestamptz occurred_at
    }
    inventory_warehouses {
        text id PK
        text name
        text address
        int4 position
        bool active
        timestamptz created_at
    }
    inventory_reservation_batches ||--o{ inventory_inventory_reservations : "order_id"
    inventory_inventory_variants ||--o{ inventory_inventory_reservations : "variant_id"
    product_product_colors ||--o{ inventory_inventory_variants : "product_id,color"
    product_product_sizes ||--o{ inventory_inventory_variants : "product_id,size"
    product_products ||--o{ inventory_inventory_variants : "product_id"
    inventory_reservation_batches ||--o{ inventory_stock_movements : "order_id"
    inventory_inventory_variants ||--o{ inventory_stock_movements : "variant_id"
    inventory_inventory_variants ||--o{ inventory_warehouse_balances : "variant_id"
    inventory_warehouses ||--o{ inventory_warehouse_balances : "warehouse_id"
    inventory_reservation_batches ||--o{ inventory_warehouse_holds : "order_id"
    inventory_warehouse_balances ||--o{ inventory_warehouse_holds : "warehouse_id,variant_id"
    inventory_reservation_batches ||--o{ inventory_warehouse_movements : "order_id"
    inventory_inventory_variants ||--o{ inventory_warehouse_movements : "variant_id"
    inventory_warehouses ||--o{ inventory_warehouse_movements : "warehouse_id"
```

## product

```mermaid
erDiagram
    product_product_colors {
        text product_id PK,FK
        int4 position PK
        text color_code
        text color_name
    }
    product_product_sizes {
        text product_id PK,FK
        int4 position PK
        text size
    }
    product_products {
        text id PK
        text piece_number
        text title
        text brand
        text sub_category
        text category
        numeric price
        numeric original_price
        text composition
        text description
        text image_type
        text image_path
        text tag
        bool hero_piece
        float8 rating
        int4 review_count
        int4 sold_count
        bool active
        timestamptz created_at
        timestamptz updated_at
        timestamptz deleted_at
    }
    product_products ||--o{ product_product_colors : "product_id"
    product_products ||--o{ product_product_sizes : "product_id"
```

## storefront

```mermaid
erDiagram
    storefront_banner_clicks {
        text banner_id PK,FK
        uuid event_key PK
        timestamptz created_at
    }
    storefront_banners {
        text id PK
        text title
        text subtitle
        text cta_text
        text badge_text
        text theme
        text image_id FK
        text target_type
        text target_value
        int4 position
        bool active
        timestamptz starts_at
        timestamptz ends_at
        timestamptz created_at
        timestamptz updated_at
    }
    storefront_categories {
        text id PK
        text name
        text parent_id FK
        text description
        int4 position
        bool visible
        timestamptz updated_at
    }
    storefront_image_owners {
        text actor_id PK
    }
    storefront_images {
        text id PK
        text actor_id
        uuid request_key
        bytea payload
        int4 width
        int4 height
        bool archived
        timestamptz created_at
    }
    storefront_product_images {
        text product_id PK,FK
        text image_id FK
        int4 position PK
    }
    storefront_settings {
        int4 id PK
        text app_name
        text support_email
        text hotline
        int4 low_stock_threshold
    }
    storefront_banners ||--o{ storefront_banner_clicks : "banner_id"
    storefront_images ||--o{ storefront_banners : "image_id"
    storefront_categories ||--o{ storefront_categories : "parent_id"
    storefront_images ||--o{ storefront_product_images : "image_id"
    product_products ||--o{ storefront_product_images : "product_id"
```
