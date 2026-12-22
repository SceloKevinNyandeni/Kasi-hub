-- Kasi Hub Customer-to-Service-Provider In-App Messaging Schema
-- Enforces one conversation per (customer, service_provider, listing),
-- preserves message history if a listing becomes inactive or is removed,
-- and indexes participant inboxes, timelines, and unread receipt lookups.

CREATE TABLE IF NOT EXISTS conversations (
    id                        UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    customer_id               UUID         NOT NULL,
    service_provider_id       UUID         NOT NULL,
    listing_id                UUID,
    listing_title_snapshot    VARCHAR(150) NOT NULL,
    listing_category_snapshot VARCHAR(50),
    status                    VARCHAR(20)  NOT NULL DEFAULT 'ACTIVE',
    created_at                TIMESTAMPTZ  NOT NULL DEFAULT NOW(),
    updated_at                TIMESTAMPTZ  NOT NULL DEFAULT NOW(),
    last_message_at           TIMESTAMPTZ,

    CONSTRAINT fk_conversations_customer
        FOREIGN KEY (customer_id) REFERENCES users (user_id) ON DELETE CASCADE,
    CONSTRAINT fk_conversations_provider
        FOREIGN KEY (service_provider_id) REFERENCES users (user_id) ON DELETE CASCADE,
    CONSTRAINT fk_conversations_listing
        FOREIGN KEY (listing_id) REFERENCES listings (id) ON DELETE SET NULL,
    CONSTRAINT uq_conversations_customer_provider_listing
        UNIQUE (customer_id, service_provider_id, listing_id),
    CONSTRAINT chk_conversations_distinct_participants
        CHECK (customer_id <> service_provider_id),
    CONSTRAINT chk_conversations_status
        CHECK (status IN ('ACTIVE', 'CLOSED'))
);

CREATE INDEX IF NOT EXISTS idx_conversations_customer_activity
    ON conversations (customer_id, last_message_at DESC, created_at DESC);

CREATE INDEX IF NOT EXISTS idx_conversations_provider_activity
    ON conversations (service_provider_id, last_message_at DESC, created_at DESC);

CREATE INDEX IF NOT EXISTS idx_conversations_listing_id
    ON conversations (listing_id);

CREATE TABLE IF NOT EXISTS messages (
    id                UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    conversation_id   UUID        NOT NULL,
    sender_id         UUID        NOT NULL,
    client_message_id VARCHAR(64),
    content           TEXT        NOT NULL,
    created_at        TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    updated_at        TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    edited_at         TIMESTAMPTZ,
    deleted_at        TIMESTAMPTZ,

    CONSTRAINT fk_messages_conversation
        FOREIGN KEY (conversation_id) REFERENCES conversations (id) ON DELETE CASCADE,
    CONSTRAINT fk_messages_sender
        FOREIGN KEY (sender_id) REFERENCES users (user_id) ON DELETE CASCADE,
    CONSTRAINT uq_messages_client_dedup
        UNIQUE (conversation_id, sender_id, client_message_id)
);

CREATE INDEX IF NOT EXISTS idx_messages_conversation_created
    ON messages (conversation_id, created_at DESC);

CREATE INDEX IF NOT EXISTS idx_messages_sender_id
    ON messages (sender_id);

CREATE TABLE IF NOT EXISTS message_receipts (
    id           UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    message_id   UUID NOT NULL,
    recipient_id UUID NOT NULL,
    delivered_at TIMESTAMPTZ,
    read_at      TIMESTAMPTZ,

    CONSTRAINT fk_message_receipts_message
        FOREIGN KEY (message_id) REFERENCES messages (id) ON DELETE CASCADE,
    CONSTRAINT fk_message_receipts_recipient
        FOREIGN KEY (recipient_id) REFERENCES users (user_id) ON DELETE CASCADE,
    CONSTRAINT uq_message_receipts_message_recipient
        UNIQUE (message_id, recipient_id)
);

CREATE INDEX IF NOT EXISTS idx_message_receipts_recipient_unread
    ON message_receipts (recipient_id, read_at);

CREATE INDEX IF NOT EXISTS idx_message_receipts_message_id
    ON message_receipts (message_id);
