package store

import (
	"context"
	"errors"
	"fmt"

	"cardwise/backend/internal/catalog/service"
	db "cardwise/backend/internal/database/generated"

	"github.com/google/uuid"
	"github.com/jackc/pgx/v5"
)

func (s *Store) PendingAssets(ctx context.Context, locale string) ([]service.Asset, error) {
	return decodeRows[service.Asset](s.q.ListPendingCatalogAssets(ctx, locale))
}

func (s *Store) SaveAsset(ctx context.Context, a service.Asset, key string) error {
	switch a.Kind {
	case "sets/logo":
		return s.q.SetCatalogSetLogo(
			ctx,
			db.SetCatalogSetLogoParams{ID: a.ID, ObjectKey: key, SourceUrl: a.Source},
		)
	case "cards/low":
		return s.q.SetCatalogCardLow(
			ctx,
			db.SetCatalogCardLowParams{ID: a.ID, ObjectKey: key, SourceUrl: a.Source},
		)
	case "cards/high":
		return s.q.SetCatalogCardHigh(
			ctx,
			db.SetCatalogCardHighParams{ID: a.ID, ObjectKey: key, SourceUrl: a.Source},
		)
	default:
		return fmt.Errorf("unknown catalog asset kind %q", a.Kind)
	}
}

func (s *Store) CompleteImages(ctx context.Context, locale string) error {
	return s.q.CompleteCatalogCardImages(ctx, locale)
}

func (s *Store) GetSetLogo(ctx context.Context, id uuid.UUID) (string, error) {
	key, err := s.q.GetCatalogSetLogo(ctx, id)
	if errors.Is(err, pgx.ErrNoRows) {
		return "", service.ErrNotFound
	}
	return key, err
}
