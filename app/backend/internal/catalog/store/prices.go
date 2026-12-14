package store

import (
	"context"

	"cardwise/backend/internal/catalog/service"
	db "cardwise/backend/internal/database/generated"

	"github.com/google/uuid"
)

func (s *Store) PriceHistory(
	ctx context.Context,
	id uuid.UUID,
	variantID *uuid.UUID,
	provider string,
	limit, offset int32,
) ([]service.PriceSnapshot, error) {
	return decodeRows[service.PriceSnapshot](s.q.GetCatalogCardPriceHistory(
		ctx,
		db.GetCatalogCardPriceHistoryParams{
			CardID:     id,
			VariantID:  variantID,
			Provider:   provider,
			PageLimit:  limit,
			PageOffset: offset,
		},
	))
}
