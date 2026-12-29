-- +goose Up
ALTER TABLE users
    ADD COLUMN avatar_object_key TEXT
        CONSTRAINT users_avatar_object_key_not_empty
            CHECK (avatar_object_key <> '');

-- +goose Down
ALTER TABLE users
    DROP COLUMN avatar_object_key;
