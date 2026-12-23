package service

import (
	"encoding/json"
	"time"

	"cardwise/backend/internal/shared/card"

	"github.com/google/uuid"
)

type (
	Card            = card.Card
	CardData        = card.CardData
	CatalogSet      = card.CatalogSet
	CatalogSeries   = card.CatalogSeries
	Attack          = card.Attack
	Ability         = card.Ability
	Damage          = card.Damage
	CardPricing     = card.CardPricing
	CardmarketPrice = card.CardmarketPrice
	Variant         = card.Variant
)

type PriceSnapshot struct {
	VariantID       uuid.UUID       `json:"variantId"`
	Provider        string          `json:"provider" enum:"cardmarket"`
	Currency        string          `json:"currency" enum:"EUR"`
	FetchedAt       time.Time       `json:"fetchedAt"`
	SourceUpdatedAt *time.Time      `json:"sourceUpdatedAt"`
	Pricing         CardmarketPrice `json:"pricing"`
}

type Asset struct {
	ID     uuid.UUID `json:"id"`
	Source string    `json:"source"`
	Kind   string    `json:"kind"`
	Suffix string    `json:"suffix"`
}

type Document struct {
	ID      string
	Payload json.RawMessage
	// CardIDs is populated for set documents.
	CardIDs []string
}

type SearchParams struct {
	Locale, Query, CardType, Rarity, Variant, Sort string
	Limit, Offset                                  int32
}

type Filters = card.Filters
