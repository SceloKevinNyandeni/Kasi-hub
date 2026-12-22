-- Kasi Hub Listings Module - PostGIS Spatial Schema Migration
-- Compatible with PostgreSQL + PostGIS extension (SRID 4326 / WGS 84)
-- References existing users(user_id) table managed by the User module.

CREATE EXTENSION IF NOT EXISTS postgis;

CREATE TABLE IF NOT EXISTS listings (
    id              UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    provider_id     UUID                     NOT NULL,
    category        VARCHAR(50)              NOT NULL,
    title           VARCHAR(150)             NOT NULL,
    description     TEXT,
    price_cents     BIGINT,
    whatsapp_number VARCHAR(20)              NOT NULL,
    location        GEOMETRY(Point, 4326)    NOT NULL,
    address_text    VARCHAR(255),
    capacity        INTEGER,
    is_active       BOOLEAN                  NOT NULL DEFAULT TRUE,
    created_at      TIMESTAMPTZ              NOT NULL DEFAULT NOW(),

    CONSTRAINT fk_listings_provider
        FOREIGN KEY (provider_id) REFERENCES users (user_id) ON DELETE CASCADE,
    CONSTRAINT chk_listings_category
        CHECK (category IN ('SCHOOL_TRANSPORT', 'WORK_TRANSPORT', 'BACKROOM', 'DAYCARE', 'DRIVING_SCHOOL')),
    CONSTRAINT chk_listings_price_non_negative
        CHECK (price_cents IS NULL OR price_cents >= 0),
    CONSTRAINT chk_listings_capacity_positive
        CHECK (capacity IS NULL OR capacity >= 1)
);

-- GiST spatial index on geometry column (Section 7)
CREATE INDEX IF NOT EXISTS idx_listings_location_gist
    ON listings USING GIST (location);

-- Functional GiST spatial index on geography projection for ST_DWithin(location::geography, ..., radiusMeters)
CREATE INDEX IF NOT EXISTS idx_listings_location_geog_gist
    ON listings USING GIST ((location::geography));

-- Filtered category + active status index
CREATE INDEX IF NOT EXISTS idx_listings_category_active
    ON listings (category, is_active);

-- Provider lookup index
CREATE INDEX IF NOT EXISTS idx_listings_provider_id
    ON listings (provider_id);
