package store

import (
	"context"
	"encoding/json"
	"errors"

	"cardwise/backend/internal/catalog/service"
	db "cardwise/backend/internal/database/generated"

	"github.com/google/uuid"
	"github.com/jackc/pgx/v5"
)

func (s *Store) GetCard(ctx context.Context, id uuid.UUID) (service.Card, error) {
	var card service.Card
	raw, err := s.q.GetCatalogCard(ctx, id)
	if errors.Is(err, pgx.ErrNoRows) {
		return card, service.ErrNotFound
	}
	if err != nil {
		return card, err
	}
	err = json.Unmarshal(raw, &card)
	return card, err
}

func (s *Store) SearchCards(ctx context.Context, p service.SearchParams) ([]service.Card, error) {
	return decodeRows[service.Card](s.q.SearchCatalogCards(ctx, db.SearchCatalogCardsParams{
		Locale:     p.Locale,
		Search:     p.Query,
		CardType:   p.CardType,
		Rarity:     p.Rarity,
		Variant:    p.Variant,
		Sort:       p.Sort,
		PageLimit:  p.Limit,
		PageOffset: p.Offset,
	}))
}

func (s *Store) GetFilters(ctx context.Context, locale string) (service.Filters, error) {
	var filters service.Filters
	raw, err := s.q.GetCatalogFilters(ctx, locale)
	if err != nil {
		return filters, err
	}
	err = json.Unmarshal(raw, &filters)
	return filters, err
}
