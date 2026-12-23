-- name: LockFriendshipPair :exec
SELECT pg_advisory_xact_lock(
    hashtextextended(
        LEAST(sqlc.arg(a)::uuid, sqlc.arg(b)::uuid)::text
            || GREATEST(sqlc.arg(a)::uuid, sqlc.arg(b)::uuid)::text,
        0
    )
);

-- name: LockFriendshipByPair :one
SELECT *
FROM friendships
WHERE LEAST(sender_id, receiver_id) = LEAST(sqlc.arg(a)::uuid, sqlc.arg(b)::uuid)
  AND GREATEST(sender_id, receiver_id) = GREATEST(sqlc.arg(a)::uuid, sqlc.arg(b)::uuid)
FOR UPDATE;

-- name: LockFriendshipByID :one
SELECT *
FROM friendships
WHERE id = sqlc.arg(id)::uuid
FOR UPDATE;

-- name: InsertFriendRequest :one
INSERT INTO friendships (sender_id, receiver_id)
VALUES (sqlc.arg(sender_id)::uuid, sqlc.arg(receiver_id)::uuid)
RETURNING *;

-- name: AcceptFriendRequest :one
UPDATE friendships
SET status = 'accepted',
    accepted_at = NOW()
WHERE id = sqlc.arg(id)::uuid
  AND status = 'pending'
RETURNING *;

-- name: DeleteFriendship :exec
DELETE FROM friendships
WHERE id = sqlc.arg(id)::uuid;

-- name: GetSocialUser :one
SELECT id, username, is_active
FROM users
WHERE id = sqlc.arg(id)::uuid;

-- name: SearchUsers :many
SELECT
    u.id,
    u.username,
    f.id AS friendship_id,
    f.sender_id AS friendship_sender_id,
    f.status AS friendship_status
FROM users u
LEFT JOIN friendships f
    ON LEAST(f.sender_id, f.receiver_id) = LEAST(u.id, sqlc.arg(viewer_id)::uuid)
   AND GREATEST(f.sender_id, f.receiver_id) = GREATEST(u.id, sqlc.arg(viewer_id)::uuid)
WHERE u.is_active
  AND u.username IS NOT NULL
  AND u.id <> sqlc.arg(viewer_id)::uuid
  AND strpos(lower(u.username), lower(sqlc.arg(query)::text)) > 0
ORDER BY
    lower(u.username) = lower(sqlc.arg(query)::text) DESC,
    strpos(lower(u.username), lower(sqlc.arg(query)::text)) = 1 DESC,
    lower(u.username),
    u.id
LIMIT sqlc.arg(page_limit)::integer
OFFSET sqlc.arg(page_offset)::integer;
