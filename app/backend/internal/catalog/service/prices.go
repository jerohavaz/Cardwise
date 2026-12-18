package service

import (
	"context"

	"github.com/google/uuid"
)

func (s *Service) PriceHistory(
	ctx context.Context,
	id uuid.UUID,
	variantID *uuid.UUID,
	provider string,
	limit, offset int32,
) ([]PriceSnapshot, error) {
	if _, err := s.repo.GetCard(ctx, id); err != nil {
		return nil, err
	}
	return s.repo.PriceHistory(ctx, id, variantID, provider, limit, offset)
}
