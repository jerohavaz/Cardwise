-- +goose Up

-- ============================================================
-- Catalog Series
-- ============================================================

-- Stores localized series metadata.
-- The internal UUID remains stable across imports.
CREATE TABLE catalog_series (
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),

    locale TEXT NOT NULL,
    tcgdex_id TEXT NOT NULL,

    name TEXT NOT NULL,

    fetched_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    created_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    updated_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),

    UNIQUE (locale, tcgdex_id)
);


-- ============================================================
-- Catalog Sets
-- ============================================================

-- Stores localized set metadata and its parent series.
-- Logo object keys reference the downloaded assets in SeaweedFS.
CREATE TABLE catalog_sets (
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),

    locale TEXT NOT NULL,
    tcgdex_id TEXT NOT NULL,
    series_tcgdex_id TEXT NOT NULL,

    name TEXT NOT NULL,

    source_logo_url TEXT,
    logo_object_key TEXT,
    logo_synced_at TIMESTAMPTZ,

    release_date DATE,

    fetched_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    created_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    updated_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),

    UNIQUE (locale, tcgdex_id),

    FOREIGN KEY (locale, series_tcgdex_id)
        REFERENCES catalog_series (locale, tcgdex_id)
        ON DELETE RESTRICT
);

-- Supports lookups of sets belonging to a localized series.
CREATE INDEX catalog_sets_series_idx
    ON catalog_sets (locale, series_tcgdex_id);

-- Supports release-date ordering within a locale.
CREATE INDEX catalog_sets_release_date_idx
    ON catalog_sets (locale, release_date DESC);


-- ============================================================
-- Catalog Cards
-- ============================================================

-- Stores only the card metadata required by the application.
-- Cards reference sets in the same locale.
CREATE TABLE catalog_cards (
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),

    locale TEXT NOT NULL,
    tcgdex_id TEXT NOT NULL,
    set_tcgdex_id TEXT NOT NULL,

    -- Collector numbers retain leading zeros and suffixes.
    local_id TEXT NOT NULL,
    name TEXT NOT NULL,

    -- Source artwork URL and stored SeaweedFS object references.
    source_image_url TEXT,
    image_low_object_key TEXT,
    image_high_object_key TEXT,
    image_synced_at TIMESTAMPTZ,

    category TEXT NOT NULL,
    rarity TEXT,
    hp INTEGER CHECK (hp >= 0),
    types TEXT[],
    description TEXT,

    -- A parent price is a market reference, not an owned variant valuation.
    cardmarket_reference JSONB CHECK (jsonb_typeof(cardmarket_reference) = 'object'),
    -- All declared products, including unmapped printings, for collision detection.
    cardmarket_product_ids BIGINT[] NOT NULL DEFAULT '{}',

    -- The importer retains only name and effect, plus attack damage.
    abilities JSONB CHECK (jsonb_typeof(abilities) = 'array'),
    attacks JSONB CHECK (jsonb_typeof(attacks) = 'array'),
    effect TEXT,

    source_updated_at TIMESTAMPTZ,
    is_active BOOLEAN NOT NULL DEFAULT TRUE,

    fetched_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    created_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    updated_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),

    UNIQUE (locale, tcgdex_id),

    FOREIGN KEY (locale, set_tcgdex_id)
        REFERENCES catalog_sets (locale, tcgdex_id)
        ON DELETE RESTRICT
);

-- Supports set filtering and collector-number lookups within a set.
CREATE INDEX catalog_cards_set_idx
    ON catalog_cards (
        locale,
        set_tcgdex_id,
        local_id
    );

-- Supports case-insensitive name ordering.
CREATE INDEX catalog_cards_name_idx
    ON catalog_cards (locale, lower(name));

-- Supports rarity filtering within a locale.
CREATE INDEX catalog_cards_rarity_idx
    ON catalog_cards (locale, rarity);

-- Supports containment queries against the card's type array.
CREATE INDEX catalog_cards_types_idx
    ON catalog_cards USING GIN (types);


-- ============================================================
-- Catalog Variants and Cardmarket Price History
-- ============================================================

CREATE INDEX catalog_cards_marketplace_products_idx
    ON catalog_cards USING GIN (cardmarket_product_ids)
    WHERE is_active;

CREATE TABLE catalog_card_variants (
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    card_id UUID NOT NULL REFERENCES catalog_cards (id) ON DELETE RESTRICT,

    -- Printing keys use an upstream ID or a hash of generated printing attributes.
    source_key TEXT NOT NULL
        CONSTRAINT catalog_card_variants_source_key_check
        CHECK (
            source_key LIKE 'tcgdex:_%'
            OR source_key ~ '^generated:[0-9a-f]{64}$'
        ),
    tcgdex_variant_id TEXT,
    type TEXT NOT NULL,
    subtype TEXT,
    size TEXT,
    foil TEXT,
    stamps TEXT[] NOT NULL DEFAULT '{}',
    cardmarket_product_id BIGINT,
    is_active BOOLEAN NOT NULL DEFAULT TRUE,

    fetched_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    UNIQUE (card_id, source_key)
);

CREATE INDEX catalog_card_variants_type_idx
    ON catalog_card_variants (type, card_id)
    WHERE is_active;

CREATE TABLE catalog_card_prices (
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    variant_id UUID NOT NULL REFERENCES catalog_card_variants (id) ON DELETE RESTRICT,

    cardmarket_product_id BIGINT,
    source_price_key TEXT CHECK (source_price_key IN ('standard', 'foil')),
    price_source TEXT CHECK (price_source IN ('card', 'variant')),
    resolution TEXT NOT NULL CHECK (resolution IN ('mapped', 'shared', 'unavailable')),
    trend NUMERIC CHECK (trend > 0),
    avg30 NUMERIC CHECK (avg30 > 0),

    source_updated_at TIMESTAMPTZ,
    fetched_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    observed_on DATE GENERATED ALWAYS AS (
        (fetched_at AT TIME ZONE 'UTC')::DATE
    ) STORED,

    CHECK (
        (resolution = 'unavailable' AND trend IS NULL AND avg30 IS NULL
            AND price_source IS NULL)
        OR (resolution <> 'unavailable' AND source_price_key IS NOT NULL
            AND price_source IS NOT NULL
            AND (trend IS NOT NULL OR avg30 IS NOT NULL))
    )
);

-- Availability is observed daily, even when the provider timestamp is absent.
CREATE UNIQUE INDEX catalog_card_prices_observation_unique_idx
    ON catalog_card_prices (variant_id, observed_on);

CREATE INDEX catalog_card_prices_history_idx
    ON catalog_card_prices (variant_id, fetched_at DESC, id DESC);


-- ============================================================
-- Catalog Read Projections
-- ============================================================

-- Builds the set projection with its series metadata.
-- JSON is assembled on read rather than stored as a duplicate payload.
CREATE VIEW catalog_set_details AS
SELECT
    s.id,
    s.locale,
    s.tcgdex_id,
    s.name,
    s.release_date,
    s.logo_object_key,
    jsonb_build_object(
        'id', s.tcgdex_id,
        'uuid', s.id,
        'name', s.name,
        'releaseDate', s.release_date,
        'logo', s.logo_object_key,
        'serie', jsonb_build_object(
            'id', r.tcgdex_id,
            'name', r.name
        )
    ) AS data
FROM catalog_sets s
JOIN catalog_series r
    ON r.locale = s.locale
   AND r.tcgdex_id = s.series_tcgdex_id;

-- The latest observation, including unavailable prices, belongs to a variant.
CREATE VIEW catalog_variant_details AS
SELECT
    v.id,
    v.card_id,
    v.type,
    (v.is_active AND c.is_active)::boolean AS is_active,
    CASE WHEN v.is_active AND c.is_active AND p.resolution = 'mapped' AND NOT p.conflicted THEN p.trend END AS trend,
    jsonb_build_object(
        'id', v.id,
        'tcgdexId', v.tcgdex_variant_id,
        'type', v.type,
        'subtype', v.subtype,
        'size', v.size,
        'foil', v.foil,
        'stamps', v.stamps,
        'isActive', v.is_active AND c.is_active,
        'pricing', CASE
            WHEN v.is_active AND c.is_active AND p.resolution IN ('mapped', 'shared')
                 AND NOT p.conflicted THEN jsonb_build_object(
                'cardmarket', jsonb_build_object(
                    'trend', p.trend,
                    'avg30', p.avg30,
                    'currency', 'EUR',
                    'resolution', p.resolution,
                    'sourcePriceKey', p.source_price_key,
                    'source', p.price_source,
                    'updated', p.source_updated_at,
                    'fetchedAt', p.fetched_at
                )
            )
            ELSE NULL
        END
    ) AS variant
FROM catalog_card_variants v
JOIN catalog_cards c ON c.id = v.card_id
LEFT JOIN LATERAL (
    SELECT price.*, EXISTS (
        SELECT 1
        FROM catalog_cards other
        WHERE other.is_active
          AND other.tcgdex_id <> c.tcgdex_id
          AND other.cardmarket_product_ids @> ARRAY[price.cardmarket_product_id]
    ) AS conflicted
    FROM catalog_card_prices price
    WHERE price.variant_id = v.id
    ORDER BY price.fetched_at DESC, price.id DESC
    LIMIT 1
) p ON TRUE;

-- Includes inactive cards for existing ownership; catalog endpoints filter them.
CREATE VIEW catalog_card_details AS
SELECT
    c.id,
    c.locale,
    c.tcgdex_id,
    c.local_id,
    c.name,
    c.set_tcgdex_id,
    c.rarity,
    c.types,
    c.is_active,
    s.name AS set_name,
    s.release_date,
    v.min_trend AS trend,
    v.max_trend,
    jsonb_build_object(
        'id', c.id,
        'locale', c.locale,
        'isActive', c.is_active,
        'data', jsonb_strip_nulls(
            jsonb_build_object(
                'id', c.tcgdex_id,
                'localId', c.local_id,
                'name', c.name,
                'image', c.source_image_url,
                'category', c.category,
                'rarity', c.rarity,
                'set', s.data,
                'types', c.types,
                'hp', c.hp,
                'description', c.description,
                'attacks', c.attacks,
                'abilities', c.abilities,
                'effect', c.effect,
                'updated', c.source_updated_at
            )
        ),
        'imageLow', c.image_low_object_key,
        'imageHigh', c.image_high_object_key,
        'variants', COALESCE(v.variants, '[]'::jsonb),
        'referencePricing', CASE
            WHEN c.is_active AND c.cardmarket_reference IS NOT NULL
                 AND c.cardmarket_reference->>'productId' IS NOT NULL
                 AND NOT EXISTS (
                     SELECT 1
                     FROM catalog_cards other
                     WHERE other.is_active
                       AND other.tcgdex_id <> c.tcgdex_id
                       AND other.cardmarket_product_ids @> ARRAY[
                           (c.cardmarket_reference->>'productId')::bigint
                       ]
                 )
            THEN c.cardmarket_reference
            ELSE NULL
        END
    ) AS card
FROM catalog_cards c
JOIN catalog_set_details s
    ON s.locale = c.locale
   AND s.tcgdex_id = c.set_tcgdex_id
LEFT JOIN LATERAL (
    SELECT
        jsonb_agg(variant ORDER BY type, id) AS variants,
        min(trend) AS min_trend,
        max(trend) AS max_trend
    FROM catalog_variant_details
    WHERE card_id = c.id
      AND is_active
) v ON TRUE;


-- ============================================================
-- Catalog Synchronization State
-- ============================================================

-- Tracks initial bootstrap and recurring metadata synchronization
-- independently for each locale.
-- Successful completion timestamps survive backend restarts.
CREATE TABLE catalog_bootstrap_state (
    locale TEXT PRIMARY KEY,

    started_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    completed_at TIMESTAMPTZ,

    last_sync_started_at TIMESTAMPTZ,
    last_sync_completed_at TIMESTAMPTZ,

    CHECK (
        completed_at IS NULL
        OR completed_at >= started_at
    )
);


-- +goose Down

-- Remove views and dependent tables in reverse dependency order.
DROP TABLE catalog_bootstrap_state;
DROP VIEW catalog_card_details;
DROP VIEW catalog_variant_details;
DROP VIEW catalog_set_details;
DROP TABLE catalog_card_prices;
DROP TABLE catalog_card_variants;
DROP TABLE catalog_cards;
DROP TABLE catalog_sets;
DROP TABLE catalog_series;