-- AUTH: create auth tables.
-- Columns, keys and checks are grouped in CREATE TABLE for maintenance.
-- Uses the current Flyway schema (public locally).

-- Table: users
CREATE TABLE users (
    id TEXT NOT NULL,
    email TEXT NOT NULL,
    password_hash TEXT NOT NULL,
    full_name TEXT NOT NULL,
    phone TEXT,
    role TEXT NOT NULL,
    created_at TIMESTAMPTZ NOT NULL,
    updated_at TIMESTAMPTZ NOT NULL,
    CONSTRAINT users_pkey PRIMARY KEY (id)
);

CREATE UNIQUE INDEX users_email_unique ON users (lower(email));

-- Table: password_reset_challenges
CREATE TABLE password_reset_challenges (
    user_id TEXT NOT NULL,
    code_hash TEXT NOT NULL,
    issued_at TIMESTAMPTZ NOT NULL,
    expires_at TIMESTAMPTZ NOT NULL,
    attempts INTEGER DEFAULT 0 NOT NULL,
    consumed_at TIMESTAMPTZ,
    CONSTRAINT password_reset_challenges_attempts_check CHECK (attempts >= 0),
    CONSTRAINT password_reset_challenges_pkey PRIMARY KEY (user_id),
    CONSTRAINT password_reset_challenges_user_id_fkey FOREIGN KEY (user_id) REFERENCES users(id)
);

-- Table: refresh_sessions
CREATE TABLE refresh_sessions (
    id TEXT NOT NULL,
    user_id TEXT NOT NULL,
    created_at TIMESTAMPTZ NOT NULL,
    expires_at TIMESTAMPTZ NOT NULL,
    consumed_at TIMESTAMPTZ,
    revoked_at TIMESTAMPTZ,
    CONSTRAINT refresh_sessions_pkey PRIMARY KEY (id),
    CONSTRAINT refresh_sessions_user_id_fkey FOREIGN KEY (user_id) REFERENCES users(id)
);

CREATE INDEX refresh_sessions_expiry_idx ON refresh_sessions (expires_at);

CREATE INDEX refresh_sessions_user_idx ON refresh_sessions (user_id);

-- Import receipt: business_data_migrations
CREATE TABLE business_data_migrations (
    id TEXT NOT NULL,
    source_sha256 TEXT NOT NULL,
    imported_at TIMESTAMPTZ DEFAULT CURRENT_TIMESTAMP NOT NULL,
    CONSTRAINT business_data_migrations_pkey PRIMARY KEY (id)
);
