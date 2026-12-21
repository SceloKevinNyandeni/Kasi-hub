-- Add user-defined single-word avatar name to users table (letters, numbers, and ASCII characters only)

ALTER TABLE users
    ADD COLUMN IF NOT EXISTS avatar_name VARCHAR(30);
