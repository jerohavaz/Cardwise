
-- ============================================================
-- User Retrieval
-- ============================================================

-- name: GetUserByID :one
SELECT *
FROM users
WHERE id = sqlc.arg(id)::uuid;

-- name: GetUserByEmail :one
-- Performs a case-insensitive lookup using the email index.
SELECT *
FROM users
WHERE lower(email) = lower(sqlc.arg(email)::text);


-- ============================================================
-- User Locking
-- ============================================================

-- name: LockUserByID :one
-- Locks an existing user before transactional account changes.
SELECT *
FROM users
WHERE id = sqlc.arg(id)::uuid
FOR UPDATE;

-- name: LockUserByEmail :one
-- Locks an existing user during passwordless authentication.
-- Does not acquire a row lock when the user does not yet exist.
SELECT *
FROM users
WHERE lower(email) = lower(sqlc.arg(email)::text)
FOR UPDATE;


-- ============================================================
-- Account Creation
-- ============================================================

-- name: InsertVerifiedUser :exec
-- Creates an account after successful email verification.
-- Existing accounts remain unchanged, allowing registration
-- and sign-in to share the same authentication flow.
INSERT INTO users (
    email,
    email_verified_at
)
VALUES (
    lower(sqlc.arg(email)::text),
    NOW()
)
ON CONFLICT (lower(email)) DO NOTHING;


-- ============================================================
-- Username Onboarding
-- ============================================================

-- name: ClaimUsername :one
-- Assigns a username during initial account onboarding.
-- Existing usernames cannot be overwritten by this operation.
UPDATE users
SET
    username = sqlc.narg(username)::text,
    updated_at = NOW()
WHERE id = sqlc.arg(id)::uuid
  AND is_active
  AND username IS NULL
RETURNING *;


-- ============================================================
-- Email Management
-- ============================================================

-- name: UpdateUserEmail :one
-- Updates the verified email address of an active account.
-- Requires the current address to match the expected value,
-- preventing stale email change requests from modifying it.
UPDATE users
SET
    email = lower(sqlc.arg(new_email)::text),
    email_verified_at = NOW(),
    updated_at = NOW()
WHERE id = sqlc.arg(id)::uuid
  AND is_active
  AND lower(email) = lower(sqlc.arg(current_email)::text)
RETURNING *;


-- name: UpdateUserProfile :one
UPDATE users
SET
    display_name = CASE
        WHEN sqlc.arg(set_display_name)::boolean THEN sqlc.narg(display_name)::text
        ELSE display_name
    END,
    bio = CASE
        WHEN sqlc.arg(set_bio)::boolean THEN sqlc.narg(bio)::text
        ELSE bio
    END,
    updated_at = NOW()
WHERE id = sqlc.arg(id)::uuid
  AND is_active
RETURNING *;

-- name: GetUserStats :one
SELECT
    (
        SELECT COALESCE(SUM(e.quantity), 0)
        FROM inventory_entries e
        WHERE e.user_id = sqlc.arg(id)::uuid
    )::bigint AS total_cards,
    (
        SELECT COUNT(*)
        FROM inventory_entries e
        WHERE e.user_id = sqlc.arg(id)::uuid
    )::bigint AS unique_cards,
    (
        SELECT COUNT(*)
        FROM friendships f
        JOIN users u
            ON u.id = CASE
                WHEN f.sender_id = sqlc.arg(id)::uuid THEN f.receiver_id
                ELSE f.sender_id
            END
        WHERE f.status = 'accepted'
          AND (f.sender_id = sqlc.arg(id)::uuid OR f.receiver_id = sqlc.arg(id)::uuid)
          AND u.is_active
    )::bigint AS friends;

-- name: SetUserAvatar :one
UPDATE users
SET
    avatar_object_key = sqlc.narg(avatar_object_key)::text,
    updated_at = NOW()
WHERE id = sqlc.arg(id)::uuid
  AND is_active
RETURNING *;
