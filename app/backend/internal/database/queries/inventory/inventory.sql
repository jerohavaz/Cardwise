-- name: ListInventoryEntries :many
SELECT
    e.id,
    e.variant,
    e.quantity,
    e.created_at,
    e.updated_at,
    c.card::jsonb AS card
FROM inventory_entries e
JOIN catalog_card_details c
    ON c.id = e.card_id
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
ORDER BY
    CASE WHEN sqlc.arg(sort)::text = 'newest' THEN c.release_date END DESC NULLS LAST,
    CASE WHEN sqlc.arg(sort)::text = 'price_asc' THEN c.trend END ASC NULLS LAST,
    CASE WHEN sqlc.arg(sort)::text = 'price_desc' THEN c.trend END DESC NULLS LAST,
    lower(c.name),
    e.variant,
    e.id
LIMIT sqlc.arg(page_limit)::integer
OFFSET sqlc.arg(page_offset)::integer;

-- name: GetInventoryEntry :one
SELECT
    e.id,
    e.variant,
    e.quantity,
    e.created_at,
    e.updated_at,
    c.card::jsonb AS card
FROM inventory_entries e
JOIN catalog_card_details c
    ON c.id = e.card_id
WHERE e.id = sqlc.arg(id)::uuid
  AND e.user_id = sqlc.arg(user_id)::uuid;

-- name: InventoryEntryExists :one
SELECT EXISTS (
    SELECT 1
    FROM inventory_entries
    WHERE id = sqlc.arg(id)::uuid
      AND user_id = sqlc.arg(user_id)::uuid
);

-- name: ActiveCatalogCardExists :one
SELECT EXISTS (
    SELECT 1
    FROM catalog_cards
    WHERE id = sqlc.arg(id)::uuid
      AND is_active
);

-- name: AddInventoryEntry :one
INSERT INTO inventory_entries (
    user_id,
    card_id,
    variant,
    quantity
)
SELECT
    sqlc.arg(user_id)::uuid,
    c.id,
    sqlc.arg(variant)::text,
    sqlc.arg(quantity)::integer
FROM catalog_cards c
WHERE c.id = sqlc.arg(card_id)::uuid
  AND c.is_active
ON CONFLICT (user_id, card_id, variant) DO UPDATE
SET
    quantity = inventory_entries.quantity + EXCLUDED.quantity,
    updated_at = NOW()
WHERE inventory_entries.quantity + EXCLUDED.quantity <= 9999
RETURNING
    id,
    -- xmax is zero only for freshly inserted rows.
    (xmax = 0)::boolean AS created;

-- name: ChangeInventoryQuantity :one
UPDATE inventory_entries
SET
    quantity = quantity + sqlc.arg(delta)::integer,
    updated_at = NOW()
WHERE id = sqlc.arg(id)::uuid
  AND user_id = sqlc.arg(user_id)::uuid
  AND quantity + sqlc.arg(delta)::integer BETWEEN 1 AND 9999
RETURNING id;

-- name: DeleteInventoryEntry :execrows
DELETE FROM inventory_entries
WHERE id = sqlc.arg(id)::uuid
  AND user_id = sqlc.arg(user_id)::uuid;
