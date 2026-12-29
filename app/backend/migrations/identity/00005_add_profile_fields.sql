-- +goose Up
ALTER TABLE users
    ADD COLUMN display_name TEXT
        CONSTRAINT users_display_name_length
            CHECK (char_length(display_name) BETWEEN 1 AND 40),
    ADD COLUMN bio TEXT
        CONSTRAINT users_bio_length
            CHECK (char_length(bio) BETWEEN 1 AND 180);

-- +goose Down
ALTER TABLE users
    DROP COLUMN bio,
    DROP COLUMN display_name;
