-- Kasi Hub Password Recovery - Dedicated Password Reset Requests Table
-- References existing users(user_id) table without altering user records.

CREATE TABLE IF NOT EXISTS password_reset_requests (
    id                      UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    user_id                 UUID         NOT NULL,
    verification_code_hash  VARCHAR(255) NOT NULL,
    expires_at              TIMESTAMPTZ  NOT NULL,
    attempt_count           INTEGER      NOT NULL DEFAULT 0,
    verified_at             TIMESTAMPTZ,
    reset_token_hash        VARCHAR(255),
    reset_token_expires_at  TIMESTAMPTZ,
    used_at                 TIMESTAMPTZ,
    created_at              TIMESTAMPTZ  NOT NULL DEFAULT NOW(),

    CONSTRAINT fk_password_reset_requests_user
        FOREIGN KEY (user_id) REFERENCES users (user_id) ON DELETE CASCADE,
    CONSTRAINT chk_password_reset_attempt_count_non_negative
        CHECK (attempt_count >= 0)
);

-- Lookup latest active request per user
CREATE INDEX IF NOT EXISTS idx_password_reset_requests_user_created
    ON password_reset_requests (user_id, created_at DESC);

-- Lookup verified reset request by hashed authorization token
CREATE INDEX IF NOT EXISTS idx_password_reset_requests_token_hash
    ON password_reset_requests (reset_token_hash);

-- Efficient cleanup of expired requests
CREATE INDEX IF NOT EXISTS idx_password_reset_requests_expires_at
    ON password_reset_requests (expires_at);
