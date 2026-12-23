-- Idempotent Flyway beforeMigrate callback for fresh PostgreSQL databases (e.g. new Cloud SQL, staging, CI).
-- Historical migrations V1..V7 reference users(user_id) because the users table was originally created
-- before Flyway was introduced. Checking the active target schema via current_schema() ensures:
--   1. Fresh/empty databases (on 'public' or a custom search_path schema) create the baseline users table right before V1 executes.
--   2. Existing databases with a users table in the active schema (including least-privilege runtime roles) execute zero DDL.
--   3. Incompatible existing users tables are NOT masked; Hibernate ddl-auto=validate will fail clearly.
-- Historical migrations V1..V7 and their checksums remain completely untouched.

DO $$
DECLARE
    target_schema TEXT := current_schema();
BEGIN
    IF target_schema IS NOT NULL AND to_regclass(format('%I.users', target_schema)) IS NULL THEN
        EXECUTE format(
            'CREATE TABLE %I.users (
                user_id         UUID PRIMARY KEY,
                full_name       VARCHAR(255),
                phone_number    VARCHAR(255),
                email           VARCHAR(255) NOT NULL UNIQUE,
                hashed_password VARCHAR(255),
                user_role       SMALLINT,
                avatar_id       VARCHAR(64),
                created_at      TIMESTAMPTZ
            )',
            target_schema
        );
    END IF;
END
$$;
