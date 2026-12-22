-- Kasi Hub Users Table Performance Indexes
-- Accelerates case-insensitive email lookups and role-based aggregate counts.

CREATE INDEX IF NOT EXISTS idx_users_email_lower
    ON users (LOWER(email));

CREATE INDEX IF NOT EXISTS idx_users_user_role
    ON users (user_role);
