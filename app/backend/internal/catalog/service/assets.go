package service

import (
	"context"
	"errors"
	"fmt"
	"io"
	"strings"
	"time"

	"cardwise/backend/internal/storage"

	"github.com/google/uuid"
	"go.uber.org/zap"
)

// Image resolves the stored key and opens the object. The caller closes it.
func (s *Service) Image(ctx context.Context, id uuid.UUID, quality string) (io.ReadCloser, error) {
	if quality != "low" && quality != "high" {
		return nil, ErrNotFound
	}
	if s.assets == nil {
		return nil, ErrNotFound
	}
	lookupCtx, cancel := context.WithTimeout(ctx, 5*time.Second)
	card, err := s.repo.GetCard(lookupCtx, id)
	cancel()
	if err != nil {
		return nil, err
	}
	key := card.ImageLow
	if quality == "high" {
		key = card.ImageHigh
	}
	if key == nil {
		return nil, ErrNotFound
	}
	return s.openAsset(ctx, *key)
}

func (s *Service) SetLogo(ctx context.Context, id uuid.UUID) (io.ReadCloser, error) {
	if s.assets == nil {
		return nil, ErrNotFound
	}
	lookupCtx, cancel := context.WithTimeout(ctx, 5*time.Second)
	defer cancel()
	key, err := s.repo.GetSetLogo(lookupCtx, id)
	if err != nil {
		return nil, err
	}
	return s.openAsset(ctx, key)
}

func (s *Service) openAsset(ctx context.Context, key string) (io.ReadCloser, error) {
	if key == "" {
		return nil, ErrNotFound
	}
	body, err := s.assets.Get(ctx, key)
	if errors.Is(err, storage.ErrNotFound) {
		return nil, ErrNotFound
	}
	if err != nil {
		return nil, fmt.Errorf("%w: %w", ErrStorageUnavailable, err)
	}
	return body, nil
}

func (s *Service) syncAssets(ctx context.Context, locale string) error {
	if s.assets == nil {
		return nil
	}
	pending, err := s.repo.PendingAssets(ctx, locale)
	if err != nil {
		return err
	}
	for _, asset := range pending {
		if err := ctx.Err(); err != nil {
			return err
		}
		parts := strings.SplitN(asset.Kind, "/", 2)
		if len(parts) != 2 {
			return fmt.Errorf("invalid asset kind %q", asset.Kind)
		}
		key := "catalog/" + parts[0] + "/" + locale + "/" + asset.ID.String() + "/" + parts[1] + ".webp"
		data, err := s.source.Image(ctx, asset.Source+asset.Suffix)
		if err != nil {
			if ctx.Err() != nil {
				return ctx.Err()
			}
			s.log.Warn(
				"catalog image download failed",
				zap.String("id", asset.ID.String()),
				zap.String("source", asset.Source+asset.Suffix),
				zap.Error(err),
			)
			// An individual missing image is not fatal; an upstream outage should not
			// produce thousands of consecutive requests. Pending objects remain retryable.
			if errors.Is(err, ErrSourceUnavailable) {
				break
			}
			continue
		}
		if err := s.assets.Put(ctx, key, "image/webp", data); err != nil {
			if ctx.Err() != nil {
				return ctx.Err()
			}
			s.log.Warn("catalog image upload failed", zap.String("key", key), zap.Error(err))
			break
		}
		if err := s.repo.SaveAsset(ctx, asset, key); err != nil {
			return err
		}
	}
	return s.repo.CompleteImages(ctx, locale)
}
