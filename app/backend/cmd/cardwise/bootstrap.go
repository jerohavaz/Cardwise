package main

import (
	"context"
	"fmt"
	"time"

	"cardwise/backend/internal/catalog/service"
	"cardwise/backend/internal/catalog/snapshot"
	"cardwise/backend/internal/catalog/store"
	"cardwise/backend/internal/catalog/tcgdex"
	"cardwise/backend/internal/config"
	"cardwise/backend/internal/database"
	"cardwise/backend/internal/httpclient"
	"cardwise/backend/internal/logging"
	"cardwise/backend/internal/storage/seaweedfs"

	"github.com/jackc/pgx/v5/pgxpool"
	"go.uber.org/zap"
)

func newCatalog(pool *pgxpool.Pool, cfg config.CatalogConfig, logger *zap.Logger) *service.Service {
	client := httpclient.New()
	source := tcgdex.New(client, tcgdex.BaseURL, time.Second/time.Duration(cfg.RequestsPerSecond))
	return service.New(store.NewStore(pool), source, seaweedfs.New(client, cfg.FilerURL), logger)
}

func runCatalog(ctx context.Context, force bool) error {
	cfg, err := config.LoadCatalog()
	if err != nil {
		return err
	}
	env, err := config.LoadAppEnv()
	if err != nil {
		return err
	}
	logger, err := logging.New(env.IsDevelopment())
	if err != nil {
		return err
	}
	defer func() { _ = logger.Sync() }()

	url, err := config.LoadDatabaseURL()
	if err != nil {
		return err
	}
	pool, err := database.Open(ctx, url)
	if err != nil {
		return err
	}
	defer pool.Close()
	if !force {
		manager := snapshot.New(pool, seaweedfs.New(httpclient.New(), cfg.FilerURL))
		initialized, err := manager.Initialized(ctx, cfg.Locales)
		if err != nil {
			return err
		}
		if initialized {
			logger.Info("catalog already initialized; startup import skipped")
			return nil
		}
		if cfg.SnapshotURL == "" {
			return newCatalog(pool, cfg, logger).Sync(ctx, cfg.Locales, force)
		}
		empty, err := manager.Empty(ctx)
		if err != nil {
			return err
		}
		if empty {
			logger.Info("restoring catalog snapshot")
			body, err := snapshot.OpenURL(ctx, cfg.SnapshotURL)
			if err != nil {
				return err
			}
			defer func() { _ = body.Close() }()
			if err := manager.Import(ctx, body, cfg.Locales, cfg.SnapshotSHA256); err != nil {
				return fmt.Errorf("restore catalog snapshot: %w", err)
			}
			logger.Info("catalog snapshot restored")
			// Do not wait for missing upstream images during seeded startup.
			// The scheduler can catch up after the API begins serving.
			return nil
		}
		logger.Info("existing partial catalog; using normal synchronization")
	}
	return newCatalog(pool, cfg, logger).Sync(ctx, cfg.Locales, force)
}
