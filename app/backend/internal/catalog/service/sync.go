package service

import (
	"context"
	"errors"
	"fmt"
	"time"

	"go.uber.org/zap"
)

// Sync is used by bootstrap and the manual catalog-sync command.
// Bootstrap imports missing metadata immediately, even if scheduling is disabled.
func (s *Service) Sync(ctx context.Context, locales []string, force bool) error {
	return s.sync(ctx, locales, force, nil)
}

func (s *Service) sync(ctx context.Context, locales []string, force bool, due *time.Time) error {
	if s.source == nil {
		return errors.New("catalog source is not configured")
	}
	unlock, err := s.repo.Lock(ctx)
	if err != nil {
		return err
	}
	defer unlock()

	// Complete metadata/prices for every due locale before starting the slower
	// optional asset pass. Successful locales do not need to repeat on retry.
	var failures []error
	var assets []string
	for _, locale := range locales {
		if err := ctx.Err(); err != nil {
			return err
		}
		complete, err := s.repo.BootstrapComplete(ctx, locale)
		if err == nil && due != nil && complete {
			complete, err = s.repo.SyncCompleteSince(ctx, locale, *due)
			if err == nil && complete {
				continue
			}
		}
		if err == nil && (!complete || force || due != nil) {
			err = s.importMetadata(ctx, locale)
		}
		if err != nil {
			failures = append(failures, fmt.Errorf("sync locale %s: %w", locale, err))
			continue
		}
		assets = append(assets, locale)
	}
	for _, locale := range assets {
		if err := s.syncAssets(ctx, locale); err != nil {
			failures = append(failures, fmt.Errorf("sync assets %s: %w", locale, err))
		}
	}
	return errors.Join(failures...)
}

func (s *Service) importMetadata(ctx context.Context, locale string) error {
	if err := s.repo.StartSync(ctx, locale); err != nil {
		return err
	}
	s.log.Info("catalog metadata synchronization started", zap.String("locale", locale))
	if err := s.importLocale(ctx, locale); err != nil {
		return err
	}
	if err := s.repo.CompleteSync(ctx, locale); err != nil {
		return err
	}
	s.log.Info("catalog metadata synchronization completed", zap.String("locale", locale))
	return nil
}

func (s *Service) importLocale(ctx context.Context, locale string) error {
	series, err := s.source.List(ctx, locale, "series")
	if err != nil {
		return err
	}
	for _, id := range series {
		doc, err := s.source.Detail(ctx, locale, "series", id)
		if err != nil {
			return err
		}
		if err := s.repo.UpsertSeries(ctx, locale, doc.Payload); err != nil {
			return fmt.Errorf("series %s: %w", id, err)
		}
	}
	sets, err := s.source.List(ctx, locale, "sets")
	if err != nil {
		return err
	}
	for _, id := range sets {
		if err := s.importSet(ctx, locale, id); err != nil {
			return fmt.Errorf("set %s: %w", id, err)
		}
	}
	return nil
}

func (s *Service) importSet(ctx context.Context, locale, id string) error {
	doc, err := s.source.Detail(ctx, locale, "sets", id)
	if err != nil {
		return err
	}
	if err := s.repo.UpsertSet(ctx, locale, doc.Payload); err != nil {
		return err
	}
	for _, cardID := range doc.CardIDs {
		card, err := s.source.Detail(ctx, locale, "cards", cardID)
		if err != nil {
			return err
		}
		if err := s.repo.UpsertCard(ctx, locale, card.Payload); err != nil {
			return fmt.Errorf("card %s: %w", cardID, err)
		}
	}
	s.log.Info(
		"catalog set imported",
		zap.String("locale", locale),
		zap.String("set", id),
		zap.Int("cards", len(doc.CardIDs)),
	)
	return nil
}
