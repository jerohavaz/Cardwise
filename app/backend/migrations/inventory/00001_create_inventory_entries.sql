-- +goose Up

-- Ownership references a specific printing, independently of market pricing.
CREATE TABLE inventory_entries (
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    user_id UUID NOT NULL REFERENCES users (id) ON DELETE CASCADE,
    variant_id UUID NOT NULL REFERENCES catalog_card_variants (id) ON DELETE RESTRICT,
    quantity INTEGER NOT NULL CHECK (quantity BETWEEN 1 AND 9999),
    created_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    updated_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),

    UNIQUE (user_id, variant_id)
);

CREATE INDEX inventory_entries_variant_id_idx
    ON inventory_entries (variant_id);

-- +goose Down
DROP TABLE inventory_entries;
