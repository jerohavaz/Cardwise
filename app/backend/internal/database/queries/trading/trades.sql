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
    o.receiver_id,
    r.username AS receiver_username,
    o.status,
    o.message,
    o.countered_from_id,
    o.created_at,
    o.updated_at
FROM trade_offers o
JOIN users s ON s.id = o.sender_id
JOIN users r ON r.id = o.receiver_id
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
