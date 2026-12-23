package service

import (
	"context"
	"strings"

	"github.com/google/uuid"
)

func (s *Service) GetCard(ctx context.Context, id uuid.UUID) (Card, error) {
	return s.repo.GetCard(ctx, id)
}

func (s *Service) SearchCards(ctx context.Context, params SearchParams) ([]Card, error) {
	params.Query = strings.TrimSpace(params.Query)
	params.Variant = strings.ToLower(strings.TrimSpace(params.Variant))
	return s.repo.SearchCards(ctx, params)
}

func (s *Service) GetFilters(ctx context.Context, locale string) (Filters, error) {
	return s.repo.GetFilters(ctx, locale)
}
