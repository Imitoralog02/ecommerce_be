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
    flash_sale_flash_sale_offers {
        text campaign_id PK,FK
        text product_id PK,FK
        int4 position
        numeric sale_price
        int4 quota
    }
    flash_sale_flash_sales {
        text id PK
        text title
        timestamptz starts_at
        timestamptz ends_at
        bool active
        timestamptz archived_at
    }
    flash_sale_flash_sales ||--o{ flash_sale_flash_sale_offers : "campaign_id"
    product_products ||--o{ flash_sale_flash_sale_offers : "product_id"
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
