package store

import (
	"context"
	"encoding/json"
	"time"

	"cardwise/backend/internal/database"
	db "cardwise/backend/internal/database/generated"

	"github.com/jackc/pgx/v5"
)

func (s *Store) BootstrapComplete(ctx context.Context, locale string) (bool, error) {
	return s.q.CatalogBootstrapComplete(ctx, locale)
}

func (s *Store) SyncCompleteSince(
	ctx context.Context,
	locale string,
	since time.Time,
) (bool, error) {
	return s.q.CatalogSyncCompleteSince(ctx, db.CatalogSyncCompleteSinceParams{
		Locale: locale, ScheduledAt: since,
	})
}

func (s *Store) StartSync(ctx context.Context, locale string) error {
	return s.q.StartCatalogSync(ctx, locale)
}

func (s *Store) CompleteSync(ctx context.Context, locale string) error {
	return s.q.CompleteCatalogSync(ctx, locale)
}

func (s *Store) UpsertSeries(ctx context.Context, locale string, payload json.RawMessage) error {
	return s.q.UpsertCatalogSeries(
		ctx,
		db.UpsertCatalogSeriesParams{Locale: locale, Payload: payload},
	)
}

func (s *Store) UpsertSet(ctx context.Context, locale string, payload json.RawMessage) error {
	return s.q.UpsertCatalogSet(ctx, db.UpsertCatalogSetParams{Locale: locale, Payload: payload})
}

func (s *Store) UpsertCard(ctx context.Context, locale string, payload json.RawMessage) error {
	return database.WithinTx(ctx, s.pool, func(tx pgx.Tx) error {
		q := s.q.WithTx(tx)
		id, err := q.UpsertCatalogCard(
			ctx,
			db.UpsertCatalogCardParams{Locale: locale, Payload: payload},
		)
		if err != nil {
			return err
		}
		productIDs, reference, err := marketplaceReference(payload)
		if err != nil {
			return err
		}
		if err := q.UpdateCatalogMarketplace(ctx, db.UpdateCatalogMarketplaceParams{
			CardID: id, ProductIds: productIDs, Reference: reference,
		}); err != nil {
			return err
		}

		variants, err := normalizeVariants(payload)
		if err != nil {
			return err
		}
		if len(variants) == 0 {
			// Incomplete upstream metadata must not retire existing printings.
			return nil
		}
		normalized, err := json.Marshal(variants)
		if err != nil {
			return err
		}
		return q.SyncCatalogVariants(
			ctx,
			db.SyncCatalogVariantsParams{CardID: id, Payload: normalized},
		)
	})
}
