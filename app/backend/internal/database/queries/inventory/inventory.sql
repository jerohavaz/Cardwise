-- name: ListInventoryEntries :many
SELECT
    e.id,
    v.variant::jsonb AS variant,
    e.quantity,
    e.created_at,
    e.updated_at,
    c.card::jsonb AS card
FROM inventory_entries e
JOIN catalog_variant_details v ON v.id = e.variant_id
JOIN catalog_card_details c ON c.id = v.card_id
WHERE e.user_id = sqlc.arg(user_id)::uuid
  AND (
      c.tcgdex_id = sqlc.arg(search)::text
      OR c.local_id = sqlc.arg(search)::text
      OR NOT EXISTS (
          SELECT 1
          FROM regexp_split_to_table(lower(sqlc.arg(search)::text), '[[:space:]]+') AS terms(term)
          WHERE term <> ''
            AND strpos(lower(c.name), term) = 0
            AND strpos(lower(c.set_name), term) = 0
            AND lower(c.local_id) <> term
            AND NOT (
                term ~ '^[^/]+/[0-9]+$'
                AND lower(c.local_id) = split_part(term, '/', 1)
            )
      )
  )
  AND (
      sqlc.arg(card_type)::text = ''
      OR c.types @> ARRAY[sqlc.arg(card_type)::text]
  )
  AND (
      sqlc.arg(rarity)::text = ''
      OR c.rarity = sqlc.arg(rarity)::text
  )
  AND (sqlc.arg(variant)::text = '' OR v.type = sqlc.arg(variant)::text)
ORDER BY
    CASE WHEN sqlc.arg(sort)::text = 'newest' THEN c.release_date END DESC NULLS LAST,
    CASE WHEN sqlc.arg(sort)::text = 'price_asc' THEN v.trend END ASC NULLS LAST,
    CASE WHEN sqlc.arg(sort)::text = 'price_desc' THEN v.trend END DESC NULLS LAST,
    lower(c.name),
    v.id,
    e.id
LIMIT sqlc.arg(page_limit)::integer
OFFSET sqlc.arg(page_offset)::integer;

-- name: GetInventorySummary :one
-- Use the same reliable variant trend as collection price sorting.
SELECT jsonb_build_object(
    'totalCards', COALESCE(SUM(e.quantity), 0),
    'uniqueCards', COUNT(*),
    'totalValueEur', COALESCE(SUM(e.quantity * v.trend), 0),
    'cardsWithoutPrice', COALESCE(SUM(e.quantity) FILTER (WHERE v.trend IS NULL), 0),
    'priceSource', 'cardmarket',
    'priceUpdatedAt', MAX((v.variant #>> '{pricing,cardmarket,updated}')::timestamptz)
        FILTER (WHERE v.trend IS NOT NULL)
)::jsonb AS summary
FROM inventory_entries e
JOIN catalog_variant_details v ON v.id = e.variant_id
WHERE e.user_id = sqlc.arg(user_id)::uuid;

-- name: GetInventoryFilters :one
-- Filter choices reflect the user's actual ownership, including retired printings.
WITH owned AS (
    SELECT c.types, c.rarity, v.type
    FROM inventory_entries e
    JOIN catalog_card_variants v ON v.id = e.variant_id
    JOIN catalog_cards c ON c.id = v.card_id
    WHERE e.user_id = sqlc.arg(user_id)::uuid
)
SELECT jsonb_build_object(
    'types', COALESCE((
        SELECT jsonb_agg(t ORDER BY t)
        FROM (SELECT DISTINCT unnest(types) AS t FROM owned) options
    ), '[]'::jsonb),
    'rarities', COALESCE((
        SELECT jsonb_agg(rarity ORDER BY rarity)
        FROM (SELECT DISTINCT rarity FROM owned WHERE rarity IS NOT NULL) options
    ), '[]'::jsonb),
    'variants', COALESCE((
        SELECT jsonb_agg(type ORDER BY type)
        FROM (SELECT DISTINCT type FROM owned) options
    ), '[]'::jsonb)
)::jsonb AS filters;

-- name: GetInventoryEntry :one
SELECT
    e.id,
    v.variant::jsonb AS variant,
    e.quantity,
    e.created_at,
    e.updated_at,
    c.card::jsonb AS card
FROM inventory_entries e
JOIN catalog_variant_details v ON v.id = e.variant_id
JOIN catalog_card_details c ON c.id = v.card_id
WHERE e.id = sqlc.arg(id)::uuid
  AND e.user_id = sqlc.arg(user_id)::uuid;

-- name: InventoryEntryExists :one
SELECT EXISTS (
    SELECT 1
    FROM inventory_entries
    WHERE id = sqlc.arg(id)::uuid
      AND user_id = sqlc.arg(user_id)::uuid
);

-- name: ActiveCatalogVariantExists :one
SELECT EXISTS (
    SELECT 1
    FROM catalog_card_variants v
    JOIN catalog_cards c ON c.id = v.card_id
    WHERE v.id = sqlc.arg(id)::uuid
      AND v.is_active AND c.is_active
);

-- name: AddInventoryEntry :one
INSERT INTO inventory_entries (user_id, variant_id, quantity)
SELECT sqlc.arg(user_id)::uuid, v.id, sqlc.arg(quantity)::integer
FROM catalog_card_variants v
JOIN catalog_cards c ON c.id = v.card_id
WHERE v.id = sqlc.arg(variant_id)::uuid
  AND v.is_active AND c.is_active
ON CONFLICT (user_id, variant_id) DO UPDATE
SET
    quantity = inventory_entries.quantity + EXCLUDED.quantity,
    updated_at = NOW()
WHERE inventory_entries.quantity + EXCLUDED.quantity <= 9999
RETURNING id, (xmax = 0)::boolean AS created;

-- name: SetInventoryQuantity :one
UPDATE inventory_entries
SET quantity = sqlc.arg(quantity)::integer, updated_at = NOW()
WHERE id = sqlc.arg(id)::uuid
  AND user_id = sqlc.arg(user_id)::uuid
RETURNING id;

-- name: DeleteInventoryEntry :execrows
DELETE FROM inventory_entries
WHERE id = sqlc.arg(id)::uuid
  AND user_id = sqlc.arg(user_id)::uuid;
