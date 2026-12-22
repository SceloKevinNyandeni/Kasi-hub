-- Pre-creates the Hibernate-managed users table in an ephemeral PostGIS Testcontainer
-- so Flyway V1..V4 migrations (which reference users(user_id)) execute end-to-end.
CREATE TABLE IF NOT EXISTS users (
    user_id         UUID PRIMARY KEY,
    full_name       VARCHAR(255),
    phone_number    VARCHAR(255),
    email           VARCHAR(255) NOT NULL UNIQUE,
    hashed_password VARCHAR(255),
    user_role       SMALLINT,
    avatar_id       VARCHAR(64),
    created_at      TIMESTAMPTZ
);
