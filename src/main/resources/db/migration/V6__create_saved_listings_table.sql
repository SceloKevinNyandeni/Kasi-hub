-- Kasi Hub Saved Listings (User Bookmarks)
-- Allows authenticated users to bookmark listings for easy comparison across devices.

CREATE TABLE IF NOT EXISTS saved_listings (
    id          UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    user_id     UUID        NOT NULL,
    listing_id  UUID        NOT NULL,
    created_at  TIMESTAMPTZ NOT NULL DEFAULT NOW(),

    CONSTRAINT fk_saved_listings_user
        FOREIGN KEY (user_id) REFERENCES users (user_id) ON DELETE CASCADE,
    CONSTRAINT fk_saved_listings_listing
        FOREIGN KEY (listing_id) REFERENCES listings (id) ON DELETE CASCADE,
    CONSTRAINT uq_saved_listings_user_listing
        UNIQUE (user_id, listing_id)
);

CREATE INDEX IF NOT EXISTS idx_saved_listings_user_created
    ON saved_listings (user_id, created_at DESC);
