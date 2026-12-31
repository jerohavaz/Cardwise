-- name: GetTradeParticipant :one
SELECT id, username
FROM users
WHERE id = sqlc.arg(id)::uuid
  AND is_active
  AND username IS NOT NULL;

-- name: TradePartnersAreFriends :one
SELECT EXISTS (
    SELECT 1
    FROM friendships
    WHERE status = 'accepted'
      AND LEAST(sender_id, receiver_id) = LEAST(sqlc.arg(a)::uuid, sqlc.arg(b)::uuid)
      AND GREATEST(sender_id, receiver_id) = GREATEST(sqlc.arg(a)::uuid, sqlc.arg(b)::uuid)
)::boolean AS friends;

-- name: GetOwnedQuantities :many
SELECT variant_id, quantity
FROM inventory_entries
WHERE user_id = sqlc.arg(user_id)::uuid
  AND variant_id = ANY(sqlc.arg(variant_ids)::uuid[]);

-- name: InsertTradeOffer :one
INSERT INTO trade_offers (sender_id, receiver_id, message, countered_from_id)
VALUES (
    sqlc.arg(sender_id)::uuid,
    sqlc.arg(receiver_id)::uuid,
    sqlc.narg(message)::text,
    sqlc.narg(countered_from_id)::uuid
)
RETURNING id;

-- name: InsertTradeOfferItem :exec
INSERT INTO trade_offer_items (offer_id, variant_id, side, quantity)
VALUES (
    sqlc.arg(offer_id)::uuid,
    sqlc.arg(variant_id)::uuid,
    sqlc.arg(side)::text,
    sqlc.arg(quantity)::integer
);

-- name: GetTradeOffer :one
SELECT
    o.id,
    o.sender_id,
    s.username AS sender_username,
    s.avatar_object_key AS sender_avatar_object_key,
    o.receiver_id,
    r.username AS receiver_username,
    r.avatar_object_key AS receiver_avatar_object_key,
    o.status,
    o.message,
    o.countered_from_id,
    counter.id AS counter_offer_id,
    o.created_at,
    o.updated_at
FROM trade_offers o
JOIN users s ON s.id = o.sender_id
JOIN users r ON r.id = o.receiver_id
LEFT JOIN trade_offers counter ON counter.countered_from_id = o.id
WHERE o.id = sqlc.arg(id)::uuid;

-- name: ListTradeOfferItems :many
SELECT
    i.side,
    i.quantity,
    v.variant::jsonb AS variant,
    c.card::jsonb AS card
FROM trade_offer_items i
JOIN catalog_variant_details v ON v.id = i.variant_id
JOIN catalog_card_details c ON c.id = v.card_id
WHERE i.offer_id = sqlc.arg(offer_id)::uuid
ORDER BY i.side, lower(c.name), v.id;

-- name: ListTradeOffers :many
SELECT
    o.id,
    o.sender_id,
    o.status,
    o.created_at,
    o.updated_at,
    u.id AS other_id,
    u.username AS other_username,
    u.avatar_object_key AS other_avatar_object_key
FROM trade_offers o
JOIN users u
    ON u.id = CASE
        WHEN o.sender_id = sqlc.arg(user_id)::uuid THEN o.receiver_id
        ELSE o.sender_id
    END
WHERE CASE sqlc.arg(box)::text
    WHEN 'incoming' THEN o.receiver_id = sqlc.arg(user_id)::uuid AND o.status = 'pending'
    WHEN 'sent' THEN o.sender_id = sqlc.arg(user_id)::uuid AND o.status = 'pending'
    ELSE (o.sender_id = sqlc.arg(user_id)::uuid OR o.receiver_id = sqlc.arg(user_id)::uuid)
        AND o.status <> 'pending'
END
ORDER BY
    CASE WHEN sqlc.arg(box)::text = 'done' THEN o.updated_at ELSE o.created_at END DESC,
    o.id
LIMIT sqlc.arg(page_limit)::integer
OFFSET sqlc.arg(page_offset)::integer;

-- name: ListTradeOfferThumbnails :many
SELECT
    i.offer_id,
    i.side,
    i.quantity,
    c.card::jsonb AS card
FROM trade_offer_items i
JOIN catalog_card_variants v ON v.id = i.variant_id
JOIN catalog_card_details c ON c.id = v.card_id
WHERE i.offer_id = ANY(sqlc.arg(offer_ids)::uuid[])
ORDER BY i.offer_id, i.side, lower(c.name), v.id;

-- name: CountOpenTradeOffers :one
SELECT
    COUNT(*) FILTER (WHERE receiver_id = sqlc.arg(user_id)::uuid)::bigint AS incoming,
    COUNT(*) FILTER (WHERE sender_id = sqlc.arg(user_id)::uuid)::bigint AS sent
FROM trade_offers
WHERE status = 'pending'
  AND (sender_id = sqlc.arg(user_id)::uuid OR receiver_id = sqlc.arg(user_id)::uuid);

-- name: ListTradeOfferHistory :many
WITH RECURSIVE chain AS (
    SELECT p.id, p.sender_id, p.status, p.countered_from_id, p.created_at, p.updated_at, 1 AS depth
    FROM trade_offers p
    WHERE p.id = (SELECT o.countered_from_id FROM trade_offers o WHERE o.id = sqlc.arg(id)::uuid)
    UNION ALL
    SELECT p.id, p.sender_id, p.status, p.countered_from_id, p.created_at, p.updated_at, chain.depth + 1
    FROM trade_offers p
    JOIN chain ON p.id = chain.countered_from_id
)
SELECT id, sender_id, status, created_at, updated_at
FROM chain
ORDER BY depth DESC;

-- name: LockTradeOffer :one
SELECT id, sender_id, receiver_id, status
FROM trade_offers
WHERE id = sqlc.arg(id)::uuid
FOR UPDATE;

-- name: SetTradeOfferStatus :exec
UPDATE trade_offers
SET status = sqlc.arg(status)::text,
    updated_at = NOW()
WHERE id = sqlc.arg(id)::uuid;

-- name: ListTradeOfferItemKeys :many
SELECT side, variant_id, quantity
FROM trade_offer_items
WHERE offer_id = sqlc.arg(offer_id)::uuid
ORDER BY side, variant_id;

-- name: LockInventoryEntries :exec
SELECT e.id
FROM inventory_entries e
JOIN (
    SELECT
        unnest(sqlc.arg(user_ids)::uuid[]) AS user_id,
        unnest(sqlc.arg(variant_ids)::uuid[]) AS variant_id
) k ON e.user_id = k.user_id AND e.variant_id = k.variant_id
ORDER BY e.user_id, e.variant_id
FOR UPDATE OF e;

-- name: DecreaseInventoryQuantity :execrows
UPDATE inventory_entries
SET quantity = quantity - sqlc.arg(quantity)::integer,
    updated_at = NOW()
WHERE user_id = sqlc.arg(user_id)::uuid
  AND variant_id = sqlc.arg(variant_id)::uuid
  AND quantity > sqlc.arg(quantity)::integer;

-- name: DeleteInventoryQuantity :execrows
DELETE FROM inventory_entries
WHERE user_id = sqlc.arg(user_id)::uuid
  AND variant_id = sqlc.arg(variant_id)::uuid
  AND quantity = sqlc.arg(quantity)::integer;

-- name: IncreaseInventoryQuantity :execrows
INSERT INTO inventory_entries (user_id, variant_id, quantity)
VALUES (sqlc.arg(user_id)::uuid, sqlc.arg(variant_id)::uuid, sqlc.arg(quantity)::integer)
ON CONFLICT (user_id, variant_id) DO UPDATE
SET quantity = inventory_entries.quantity + EXCLUDED.quantity,
    updated_at = NOW()
WHERE inventory_entries.quantity + EXCLUDED.quantity <= 9999;
