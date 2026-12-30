package main

import (
	"context"
	"fmt"

	"cardwise/backend/internal/api"
	"cardwise/backend/internal/config"
	"cardwise/backend/internal/database"
	db "cardwise/backend/internal/database/generated"
	"cardwise/backend/internal/httpclient"
	"cardwise/backend/internal/identity/mailer"
	identityservice "cardwise/backend/internal/identity/service"
	identitystore "cardwise/backend/internal/identity/store"
	inventoryservice "cardwise/backend/internal/inventory/service"
	"cardwise/backend/internal/logging"
	socialservice "cardwise/backend/internal/social/service"
	"cardwise/backend/internal/storage/seaweedfs"
	"cardwise/backend/internal/token"
	tradingservice "cardwise/backend/internal/trading/service"
	tradingstore "cardwise/backend/internal/trading/store"
)

func runServe(ctx context.Context) error {
	cfg, err := config.LoadServe()
	if err != nil {
		return fmt.Errorf("load serve configuration: %w", err)
	}

	logger, err := logging.New(cfg.AppEnv.IsDevelopment())
	if err != nil {
		return fmt.Errorf("initialize logger: %w", err)
	}
	defer func() { _ = logger.Sync() }()

	pool, err := database.Open(ctx, cfg.DatabaseURL)
	if err != nil {
		return fmt.Errorf("open database: %w", err)
	}
	defer pool.Close()

	signer, err := token.NewSigner(
		cfg.JWTKeyPath,
		token.Config{Issuer: cfg.JWTIssuer, Audience: cfg.JWTAudience, AccessTTL: cfg.JWTAccessTTL},
	)
	if err != nil {
		return fmt.Errorf("initialize signer: %w", err)
	}

	verifier, err := token.NewVerifier(signer.PublicKey(), cfg.JWTIssuer, cfg.JWTAudience)
	if err != nil {
		return fmt.Errorf("initialize verifier: %w", err)
	}

	sender, err := mailer.NewSender(cfg.AppEnv, cfg.SMTP, logger)
	if err != nil {
		return fmt.Errorf("initialize mailer: %w", err)
	}

	catalogCfg, err := config.LoadCatalog()
	if err != nil {
		return err
	}

	store := identitystore.NewStore(pool)
	identity, err := identityservice.New(
		store.Repositories(),
		store,
		sender,
		signer,
		seaweedfs.New(httpclient.New(), catalogCfg.FilerURL),
		cfg.Identity,
		logger,
	)
	if err != nil {
		return fmt.Errorf("initialize identity: %w", err)
	}
	catalog := newCatalog(pool, catalogCfg, logger)
	syncCtx, stopSync := context.WithCancel(ctx)
	done := make(chan struct{})
	go func() {
		defer close(done)
		if catalogCfg.SyncEnabled {
			catalog.Run(syncCtx, catalogCfg.Locales, catalogCfg.Daily, catalogCfg.RetryInterval)
		}
	}()
	defer func() {
		stopSync()
		<-done
	}()

	inventory := inventoryservice.New(db.New(pool))
	social := socialservice.New(pool, inventory)
	trading := tradingservice.New(tradingstore.New(pool))
	return api.Serve(
		ctx,
		cfg.HTTPAddr,
		api.Router(
			identity,
			verifier,
			logger,
			catalog,
			inventory,
			social,
			trading,
			cfg.DocsEnabled,
		),
		logger,
	)
}
