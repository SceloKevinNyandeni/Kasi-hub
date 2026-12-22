-- Idempotent Flyway beforeMigrate callback for fresh PostgreSQL databases (e.g. new Cloud SQL, staging, CI).
-- Historical migrations V1..V7 reference users(user_id) because the users table was originally created
-- before Flyway was introduced. Guarding with to_regclass('public.users') ensures:
--   1. Fresh/empty databases create the baseline users table right before V1 executes.
--   2. Existing databases (or least-privilege runtime roles when no migrations are pending) execute zero DDL.
-- Historical migrations V1..V7 and their checksums remain completely untouched.

DO $$
BEGIN
    IF to_regclass('public.users') IS NULL THEN
        CREATE TABLE users (
            user_id         UUID PRIMARY KEY,
            full_name       VARCHAR(255),
            phone_number    VARCHAR(255),
            email           VARCHAR(255) NOT NULL UNIQUE,
            hashed_password VARCHAR(255),
            user_role       SMALLINT,
            avatar_id       VARCHAR(64),
            created_at      TIMESTAMPTZ
        );
    END IF;
END
$$;
