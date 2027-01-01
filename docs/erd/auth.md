# ecommerce_auth

Generated from PostgreSQL after Flyway. Entity names use schema_table; cross-module parents keep their owning schema prefix.

## account

```mermaid
erDiagram
    account_users {
        text id PK
        text email
        text password_hash
        text full_name
        text phone
        text role
        timestamptz created_at
        timestamptz updated_at
        bool enabled
        text admin_scope
        int8 security_version
        date birthday
        text gender
    }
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
    admin_customer_membership_events {
        uuid id PK
        text actor_id
        uuid request_key
        text user_id FK
        int4 delta
        text requested_tier
        text reason
        int4 points_after
        text tier_after
        timestamptz created_at
    }
    admin_customer_memberships {
        text user_id PK,FK
        text tier
        int4 points
        timestamptz updated_at
    }
    admin_customer_notes {
        text user_id PK,FK
        text note
        text updated_by
        timestamptz updated_at
    }
    admin_policy_lock {
        int4 id PK
    }
    account_users ||--o{ admin_customer_membership_events : "user_id"
    account_users ||--o| admin_customer_memberships : "user_id"
    account_users ||--o| admin_customer_notes : "user_id"
```

## recovery

```mermaid
erDiagram
    recovery_password_reset_challenges {
        text user_id PK,FK
        text code_hash
        timestamptz issued_at
        timestamptz expires_at
        int4 attempts
        timestamptz consumed_at
    }
    account_users ||--o| recovery_password_reset_challenges : "user_id"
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

## session

```mermaid
erDiagram
    session_refresh_sessions {
        text id PK
        text user_id FK
        timestamptz created_at
        timestamptz expires_at
        timestamptz consumed_at
        timestamptz revoked_at
    }
    account_users ||--o{ session_refresh_sessions : "user_id"
```
