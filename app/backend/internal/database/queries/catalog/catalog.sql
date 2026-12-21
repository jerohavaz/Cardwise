-- ============================================================
-- Catalog Metadata Import
-- ============================================================

-- name: UpsertCatalogSeries :exec
-- Imports localized series metadata while preserving its internal UUID.
INSERT INTO catalog_series (
    locale,
    tcgdex_id,
    name
)
SELECT
    sqlc.arg(locale)::text,
    j->>'id',
    j->>'name'
FROM (
    SELECT sqlc.arg(payload)::jsonb AS j
) x
WHERE TRUE
ON CONFLICT (locale, tcgdex_id) DO UPDATE
SET
    name = excluded.name,
    fetched_at = NOW(),
    updated_at = NOW();

-- name: UpsertCatalogSet :exec
-- Imports localized set metadata and its series relationship.
-- Invalidates the stored logo reference when the source URL changes.
INSERT INTO catalog_sets (
    locale,
    tcgdex_id,
    series_tcgdex_id,
    name,
    source_logo_url,
    release_date
)
SELECT
    sqlc.arg(locale)::text,
    j->>'id',
    j#>>'{serie,id}',
    j->>'name',
    NULLIF(j->>'logo', ''),
    NULLIF(j->>'releaseDate', '')::date
FROM (
    SELECT sqlc.arg(payload)::jsonb AS j
) x
WHERE TRUE
ON CONFLICT (locale, tcgdex_id) DO UPDATE
SET
    series_tcgdex_id = excluded.series_tcgdex_id,
    name = excluded.name,
    logo_object_key = CASE
        WHEN catalog_sets.source_logo_url IS DISTINCT FROM excluded.source_logo_url
        THEN NULL
        ELSE catalog_sets.logo_object_key
    END,
    logo_synced_at = CASE
        WHEN catalog_sets.source_logo_url IS DISTINCT FROM excluded.source_logo_url
        THEN NULL
        ELSE catalog_sets.logo_synced_at
    END,
    source_logo_url = excluded.source_logo_url,
    release_date = excluded.release_date,
    fetched_at = NOW(),
    updated_at = NOW();

-- name: UpsertCatalogCard :one
-- Imports the selected card fields and returns the stable internal UUID.
-- Whitelists nested attack and ability fields rather than storing
-- the complete upstream payload.
--
-- A changed image URL invalidates the stored image references. A temporarily
-- missing URL must not erase an existing image.
INSERT INTO catalog_cards (
    locale,
    tcgdex_id,
    set_tcgdex_id,
    local_id,
    name,
    source_image_url,
    category,
    rarity,
    hp,
    types,
    description,
    abilities,
    attacks,
    effect,
    source_updated_at
)
SELECT
    sqlc.arg(locale)::text,
    j->>'id',
    j#>>'{set,id}',
    j->>'localId',
    j->>'name',
    NULLIF(j->>'image', ''),
    j->>'category',
    j->>'rarity',
    (j->>'hp')::int,
    CASE
        WHEN jsonb_typeof(j->'types') = 'array'
        THEN ARRAY(
            SELECT jsonb_array_elements_text(j->'types')
        )
    END,
    j->>'description',
    CASE
        WHEN jsonb_typeof(j->'abilities') = 'array'
        THEN COALESCE(
            (
                SELECT jsonb_agg(
                    jsonb_strip_nulls(
                        jsonb_build_object(
                            'name', a.value->'name',
                            'effect', a.value->'effect'
                        )
                    ) ORDER BY a.ord
                )
                FROM jsonb_array_elements(j->'abilities')
                    WITH ORDINALITY AS a(value, ord)
            ),
            '[]'::jsonb
        )
    END,
    CASE
        WHEN jsonb_typeof(j->'attacks') = 'array'
        THEN COALESCE(
            (
                SELECT jsonb_agg(
                    jsonb_strip_nulls(
                        jsonb_build_object(
                            'name', a.value->'name',
                            'damage', a.value->'damage',
                            'effect', a.value->'effect'
                        )
                    ) ORDER BY a.ord
                )
                FROM jsonb_array_elements(j->'attacks')
                    WITH ORDINALITY AS a(value, ord)
            ),
            '[]'::jsonb
        )
    END,
    j->>'effect',
    NULLIF(j->>'updated', '')::timestamptz
FROM (
    SELECT sqlc.arg(payload)::jsonb AS j
) x
WHERE TRUE
ON CONFLICT (locale, tcgdex_id) DO UPDATE
SET
    set_tcgdex_id = excluded.set_tcgdex_id,
    local_id = excluded.local_id,
    name = excluded.name,
    image_low_object_key = CASE
        WHEN excluded.source_image_url IS NOT NULL
          AND catalog_cards.source_image_url IS DISTINCT FROM excluded.source_image_url
        THEN NULL
        ELSE catalog_cards.image_low_object_key
    END,
    image_high_object_key = CASE
        WHEN excluded.source_image_url IS NOT NULL
          AND catalog_cards.source_image_url IS DISTINCT FROM excluded.source_image_url
        THEN NULL
        ELSE catalog_cards.image_high_object_key
    END,
    image_synced_at = CASE
        WHEN excluded.source_image_url IS NOT NULL
          AND catalog_cards.source_image_url IS DISTINCT FROM excluded.source_image_url
        THEN NULL
        ELSE catalog_cards.image_synced_at
    END,
    source_image_url = COALESCE(excluded.source_image_url, catalog_cards.source_image_url),
    category = excluded.category,
    rarity = excluded.rarity,
    hp = excluded.hp,
    types = excluded.types,
    description = excluded.description,
    abilities = excluded.abilities,
    attacks = excluded.attacks,
    effect = excluded.effect,
    source_updated_at = excluded.source_updated_at,
    is_active = TRUE,
    fetched_at = NOW(),
    updated_at = NOW()
RETURNING id;


-- ============================================================
-- Card Retrieval and Search
-- ============================================================

-- name: GetCatalogCard :one
-- Retrieves a card, including inactive cards still owned by users.
SELECT card::jsonb
FROM catalog_card_details
WHERE id = sqlc.arg(id)::uuid;

-- name: SearchCatalogCards :many
-- Matches every search term against the localized card name, set name, or exact collector number.
-- Printed collector numbers (e.g. 60/102) match by their numerator. Full card IDs also match exactly.
--
-- Supports release-date and price sorting, with missing values last.
-- The name and UUID provide a deterministic order for pagination.
SELECT card::jsonb
FROM catalog_card_details
WHERE locale = sqlc.arg(locale)::text
  AND is_active
  AND (
      tcgdex_id = sqlc.arg(search)::text
      OR local_id = sqlc.arg(search)::text
      OR NOT EXISTS (
          SELECT 1
          FROM regexp_split_to_table(lower(sqlc.arg(search)::text), '[[:space:]]+') AS terms(term)
          WHERE term <> ''
            AND strpos(lower(name), term) = 0
            AND strpos(lower(set_name), term) = 0
            AND lower(local_id) <> term
            AND NOT (
                term ~ '^[^/]+/[0-9]+$'
                AND lower(local_id) = split_part(term, '/', 1)
            )
      )
  )
  AND (
      sqlc.arg(card_type)::text = ''
      OR types @> ARRAY[sqlc.arg(card_type)::text]
  )
  AND (
      sqlc.arg(rarity)::text = ''
      OR rarity = sqlc.arg(rarity)::text
  )
  AND (
      sqlc.arg(variant)::text = ''
      OR EXISTS (
          SELECT 1
          FROM catalog_card_variants v
          WHERE v.card_id = catalog_card_details.id
            AND v.is_active
            AND v.type = sqlc.arg(variant)::text
      )
  )
ORDER BY
    CASE WHEN sqlc.arg(sort)::text = 'newest' THEN release_date END DESC NULLS LAST,
    CASE WHEN sqlc.arg(sort)::text = 'price_asc' THEN (
        SELECT min(v.trend) FROM catalog_variant_details v
        WHERE v.card_id = catalog_card_details.id AND v.is_active
          AND (sqlc.arg(variant)::text = '' OR v.type = sqlc.arg(variant)::text)
    ) END ASC NULLS LAST,
    CASE WHEN sqlc.arg(sort)::text = 'price_desc' THEN (
        SELECT max(v.trend) FROM catalog_variant_details v
        WHERE v.card_id = catalog_card_details.id AND v.is_active
          AND (sqlc.arg(variant)::text = '' OR v.type = sqlc.arg(variant)::text)
    ) END DESC NULLS LAST,
    lower(name),
    id
LIMIT sqlc.arg(page_limit)::integer
OFFSET sqlc.arg(page_offset)::integer;

-- name: GetCatalogFilters :one
-- Derives localized filter options from the stored catalog.
-- Returns empty arrays when no options exist.
SELECT jsonb_build_object(
    'types', COALESCE(
        (
            SELECT jsonb_agg(t ORDER BY t)
            FROM (
                SELECT DISTINCT unnest(types) AS t
                FROM catalog_cards
                WHERE locale = sqlc.arg(locale)::text
                  AND is_active
            ) options
        ),
        '[]'::jsonb
    ),
    'rarities', COALESCE(
        (
            SELECT jsonb_agg(rarity ORDER BY rarity)
            FROM (
                SELECT DISTINCT rarity
                FROM catalog_cards
                WHERE locale = sqlc.arg(locale)::text
                  AND is_active
                  AND rarity IS NOT NULL
            ) options
        ),
        '[]'::jsonb
    ),
    'variants', COALESCE((
        SELECT jsonb_agg(type ORDER BY type)
        FROM (
            SELECT DISTINCT v.type
            FROM catalog_card_variants v
            JOIN catalog_cards c ON c.id = v.card_id
            WHERE c.locale = sqlc.arg(locale)::text
              AND c.is_active AND v.is_active
        ) options
    ), '[]'::jsonb)
)::jsonb AS filters;


-- ============================================================
-- Price History
-- ============================================================

-- name: SyncCatalogVariants :exec
-- The normalized payload contains one observation per printing.
WITH incoming AS (
    SELECT
        j->>'key' AS key,
        j->>'upstream_id' AS upstream_id,
        j->>'type' AS type,
        j->>'subtype' AS subtype,
        j->>'size' AS size,
        j->>'foil' AS foil,
        ARRAY(
            SELECT jsonb_array_elements_text(
                CASE
                    WHEN jsonb_typeof(j->'stamps') = 'array'
                    THEN j->'stamps'
                    ELSE '[]'::jsonb
                END
            )
        ) AS stamps,
        NULLIF(j->>'product_id', '')::bigint AS product_id,
        j->>'price_key' AS price_key,
        j->>'source' AS price_source,
        j->>'resolution' AS resolution,
        NULLIF(j->>'trend', '')::numeric AS trend,
        NULLIF(j->>'avg30', '')::numeric AS avg30,
        NULLIF(j->>'updated', '')::timestamptz AS updated
    FROM (
        SELECT jsonb_array_elements(sqlc.arg(payload)::jsonb) AS j
    ) AS payload
), retired AS (
    UPDATE catalog_card_variants
    SET is_active = FALSE
    WHERE card_id = sqlc.arg(card_id)::uuid
      AND EXISTS (SELECT 1 FROM incoming)
      AND NOT EXISTS (SELECT 1 FROM incoming WHERE key = source_key)
), variants AS (
    INSERT INTO catalog_card_variants (
        card_id, source_key, tcgdex_variant_id, type, subtype,
        size, foil, stamps, cardmarket_product_id
    )
    SELECT
        sqlc.arg(card_id)::uuid, key, NULLIF(upstream_id, ''), type,
        NULLIF(subtype, ''), NULLIF(size, ''), NULLIF(foil, ''),
        COALESCE(stamps, '{}'), product_id
    FROM incoming
    WHERE TRUE
    ON CONFLICT (card_id, source_key) DO UPDATE
    SET
        tcgdex_variant_id = EXCLUDED.tcgdex_variant_id,
        type = EXCLUDED.type,
        subtype = EXCLUDED.subtype,
        size = EXCLUDED.size,
        foil = EXCLUDED.foil,
        stamps = EXCLUDED.stamps,
        cardmarket_product_id = EXCLUDED.cardmarket_product_id,
        is_active = TRUE,
        fetched_at = NOW()
    RETURNING id, source_key
)
INSERT INTO catalog_card_prices (
    variant_id, cardmarket_product_id, source_price_key,
    price_source, resolution, trend, avg30, source_updated_at
)
SELECT
    variants.id, incoming.product_id, NULLIF(incoming.price_key, ''),
    NULLIF(incoming.price_source, ''), incoming.resolution,
    incoming.trend, incoming.avg30, incoming.updated
FROM variants
JOIN incoming ON incoming.key = variants.source_key
ON CONFLICT (variant_id, observed_on) DO UPDATE
SET
    cardmarket_product_id = EXCLUDED.cardmarket_product_id,
    source_price_key = EXCLUDED.source_price_key,
    price_source = EXCLUDED.price_source,
    resolution = EXCLUDED.resolution,
    trend = EXCLUDED.trend,
    avg30 = EXCLUDED.avg30,
    source_updated_at = EXCLUDED.source_updated_at,
    fetched_at = EXCLUDED.fetched_at;

-- name: GetCatalogCardPriceHistory :many
-- All observations identify their variant; optional filtering selects one.
SELECT jsonb_build_object(
    'variantId', p.variant_id,
    'provider', 'cardmarket',
    'currency', 'EUR',
    'sourceUpdatedAt', p.source_updated_at,
    'fetchedAt', p.fetched_at,
    'pricing', jsonb_build_object(
        'trend', CASE WHEN NOT conflict.detected THEN p.trend END,
        'avg30', CASE WHEN NOT conflict.detected THEN p.avg30 END,
        'sourcePriceKey', CASE WHEN NOT conflict.detected THEN p.source_price_key END,
        'source', CASE WHEN NOT conflict.detected THEN p.price_source END,
        'resolution', CASE WHEN conflict.detected THEN 'unavailable' ELSE p.resolution END,
        'currency', 'EUR',
        'updated', p.source_updated_at,
        'fetchedAt', p.fetched_at
    )
)::jsonb AS snapshot
FROM catalog_card_prices p
JOIN catalog_card_variants v ON v.id = p.variant_id
JOIN catalog_cards c ON c.id = v.card_id
CROSS JOIN LATERAL (
    SELECT EXISTS (
        SELECT 1
        FROM catalog_cards other
        WHERE other.is_active
          AND other.tcgdex_id <> c.tcgdex_id
          AND other.cardmarket_product_ids @> ARRAY[p.cardmarket_product_id]
    ) AS detected
) conflict
WHERE v.card_id = sqlc.arg(card_id)::uuid
  AND (sqlc.narg(variant_id)::uuid IS NULL OR v.id = sqlc.narg(variant_id)::uuid)
  AND sqlc.arg(provider)::text = 'cardmarket'
ORDER BY p.fetched_at DESC, p.id DESC
LIMIT sqlc.arg(page_limit)::integer
OFFSET sqlc.arg(page_offset)::integer;


-- ============================================================
-- Synchronization State
-- ============================================================

-- name: CatalogBootstrapComplete :one
-- Checks whether the locale has completed its initial metadata import.
SELECT EXISTS (
    SELECT 1
    FROM catalog_bootstrap_state
    WHERE locale = sqlc.arg(locale)::text
      AND completed_at IS NOT NULL
)::boolean AS complete;

-- name: StartCatalogSync :exec
-- Records the start of a synchronization attempt without replacing
-- the timestamp of the last successfully completed synchronization.
INSERT INTO catalog_bootstrap_state (
    locale,
    last_sync_started_at
)
VALUES (
    sqlc.arg(locale)::text,
    NOW()
)
ON CONFLICT (locale) DO UPDATE
SET last_sync_started_at = NOW();

-- name: CompleteCatalogSync :exec
-- Records successful metadata synchronization and preserves
-- the original bootstrap completion timestamp.
UPDATE catalog_bootstrap_state
SET
    completed_at = COALESCE(completed_at, NOW()),
    last_sync_completed_at = NOW()
WHERE locale = sqlc.arg(locale)::text;

-- name: CatalogSyncCompleteSince :one
-- Checks whether a successful synchronization satisfies the scheduled slot.
SELECT EXISTS (
    SELECT 1
    FROM catalog_bootstrap_state
    WHERE locale = sqlc.arg(locale)::text
      AND last_sync_completed_at >= sqlc.arg(scheduled_at)::timestamptz
)::boolean AS complete;


-- ============================================================
-- Asset Retrieval and Synchronization
-- ============================================================

-- name: GetCatalogSetLogo :one
-- Retrieves the stored logo object key for a set.
-- An empty string indicates that no logo is available.
SELECT COALESCE(logo_object_key, '')::text AS object_key
FROM catalog_sets
WHERE id = sqlc.arg(id)::uuid;

-- name: ListPendingCatalogAssets :many
-- Lists set logos and both card image qualities that still require download.
-- Previously stored assets and records without source URLs are excluded.
SELECT jsonb_build_object(
    'id', id,
    'source', source_logo_url,
    'kind', 'sets/logo',
    'suffix', '.webp'
)::jsonb AS asset
FROM catalog_sets
WHERE locale = sqlc.arg(locale)::text
  AND source_logo_url IS NOT NULL
  AND logo_object_key IS NULL

UNION ALL

SELECT jsonb_build_object(
    'id', id,
    'source', source_image_url,
    'kind', 'cards/low',
    'suffix', '/low.webp'
)::jsonb AS asset
FROM catalog_cards
WHERE locale = sqlc.arg(locale)::text
  AND source_image_url IS NOT NULL
  AND image_low_object_key IS NULL

UNION ALL

SELECT jsonb_build_object(
    'id', id,
    'source', source_image_url,
    'kind', 'cards/high',
    'suffix', '/high.webp'
)::jsonb AS asset
FROM catalog_cards
WHERE locale = sqlc.arg(locale)::text
  AND source_image_url IS NOT NULL
  AND image_high_object_key IS NULL;

-- name: SetCatalogSetLogo :exec
-- Records the downloaded logo only if its source URL still matches,
-- preventing an outdated download from overwriting a newer reference.
UPDATE catalog_sets
SET
    logo_object_key = sqlc.arg(object_key)::text,
    logo_synced_at = NOW()
WHERE id = sqlc.arg(id)::uuid
  AND source_logo_url = sqlc.arg(source_url)::text;

-- name: SetCatalogCardLow :exec
-- Records the low-resolution image if its source URL still matches.
UPDATE catalog_cards
SET image_low_object_key = sqlc.arg(object_key)::text
WHERE id = sqlc.arg(id)::uuid
  AND source_image_url = sqlc.arg(source_url)::text;

-- name: SetCatalogCardHigh :exec
-- Records the high-resolution image if its source URL still matches.
UPDATE catalog_cards
SET image_high_object_key = sqlc.arg(object_key)::text
WHERE id = sqlc.arg(id)::uuid
  AND source_image_url = sqlc.arg(source_url)::text;

-- name: CompleteCatalogCardImages :exec
-- Marks image synchronization complete only when both qualities exist.
UPDATE catalog_cards
SET image_synced_at = NOW()
WHERE locale = sqlc.arg(locale)::text
  AND image_synced_at IS NULL
  AND image_low_object_key IS NOT NULL
  AND image_high_object_key IS NOT NULL;


-- ============================================================
-- Synchronization Locking
-- ============================================================

-- name: TryCatalogLock :one
-- Attempts to acquire the session-level catalog synchronization lock.
-- Prevents simultaneous scheduled, manual and bootstrap imports.
SELECT pg_try_advisory_lock(68390421)::boolean AS locked;

-- name: ReleaseCatalogLock :one
-- Releases the synchronization lock on the same database connection.
SELECT pg_advisory_unlock(68390421)::boolean AS unlocked;
-- name: UpdateCatalogMarketplace :exec
-- Replace the parent reference and all declared IDs together with the card import.
UPDATE catalog_cards
SET cardmarket_reference = sqlc.narg(reference)::jsonb,
    cardmarket_product_ids = sqlc.arg(product_ids)::bigint[]
WHERE id = sqlc.arg(card_id)::uuid;
