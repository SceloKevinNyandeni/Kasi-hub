-- Kasi Hub Separate Admin Portal - Admin Accounts & Independent Sessions Schema
-- Strictly isolated from the regular users table and user sessions.

CREATE TABLE IF NOT EXISTS admin_accounts (
    id              UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    full_name       VARCHAR(100) NOT NULL,
    email           VARCHAR(150) NOT NULL UNIQUE,
    password_hash   VARCHAR(255) NOT NULL,
    admin_level     VARCHAR(40)  NOT NULL,
    is_active       BOOLEAN      NOT NULL DEFAULT TRUE,
    last_login_at   TIMESTAMPTZ,
    created_at      TIMESTAMPTZ  NOT NULL DEFAULT NOW(),
    updated_at      TIMESTAMPTZ  NOT NULL DEFAULT NOW(),

    CONSTRAINT chk_admin_accounts_level
        CHECK (admin_level IN ('SUPER_ADMIN', 'PLATFORM_ADMIN', 'MODERATOR', 'SUPPORT_ADMIN'))
);

CREATE TABLE IF NOT EXISTS admin_sessions (
    id                UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    admin_id          UUID         NOT NULL,
    token_hash        VARCHAR(64)  NOT NULL UNIQUE,
    expires_at        TIMESTAMPTZ  NOT NULL,
    revoked_at        TIMESTAMPTZ,
    user_agent        VARCHAR(255),
    ip_address        VARCHAR(64),
    created_at        TIMESTAMPTZ  NOT NULL DEFAULT NOW(),
    last_accessed_at  TIMESTAMPTZ  NOT NULL DEFAULT NOW(),

    CONSTRAINT fk_admin_sessions_account
        FOREIGN KEY (admin_id) REFERENCES admin_accounts (id) ON DELETE CASCADE
);

-- Fast case-insensitive email lookup for admin authentication
CREATE INDEX IF NOT EXISTS idx_admin_accounts_email_lower
    ON admin_accounts (LOWER(email));

-- Lookup active sessions by hashed token
CREATE INDEX IF NOT EXISTS idx_admin_sessions_token_hash
    ON admin_sessions (token_hash);

-- Lookup/revoke active sessions for a specific administrator
CREATE INDEX IF NOT EXISTS idx_admin_sessions_admin_active
    ON admin_sessions (admin_id, revoked_at, expires_at);
