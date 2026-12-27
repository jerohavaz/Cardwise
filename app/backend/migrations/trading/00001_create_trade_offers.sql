-- +goose Up
CREATE TABLE trade_offers (
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    sender_id UUID NOT NULL REFERENCES users (id) ON DELETE CASCADE,
    receiver_id UUID NOT NULL REFERENCES users (id) ON DELETE CASCADE,
    status TEXT NOT NULL DEFAULT 'pending'
        CHECK (status IN ('pending', 'accepted', 'declined', 'cancelled', 'countered')),
    message TEXT CHECK (message IS NULL OR char_length(message) BETWEEN 1 AND 500),
    countered_from_id UUID REFERENCES trade_offers (id) ON DELETE SET NULL,
    created_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    updated_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),

    CHECK (sender_id <> receiver_id)
);

CREATE INDEX trade_offers_sender_idx
    ON trade_offers (sender_id, status, created_at DESC);

CREATE INDEX trade_offers_receiver_idx
    ON trade_offers (receiver_id, status, created_at DESC);

CREATE UNIQUE INDEX trade_offers_countered_from_id_key
    ON trade_offers (countered_from_id)
    WHERE countered_from_id IS NOT NULL;

CREATE TABLE trade_offer_items (
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    offer_id UUID NOT NULL REFERENCES trade_offers (id) ON DELETE CASCADE,
    variant_id UUID NOT NULL REFERENCES catalog_card_variants (id) ON DELETE RESTRICT,
    side TEXT NOT NULL CHECK (side IN ('give', 'get')),
    quantity INTEGER NOT NULL CHECK (quantity BETWEEN 1 AND 9999),

    UNIQUE (offer_id, side, variant_id)
);

CREATE INDEX trade_offer_items_variant_id_idx
    ON trade_offer_items (variant_id);

-- +goose Down
DROP TABLE trade_offer_items;
DROP TABLE trade_offers;
