package main

import (
	"context"
	"fmt"
	"os"

	"cardwise/backend/internal/catalog/snapshot"
	"cardwise/backend/internal/config"
	"cardwise/backend/internal/database"
	"cardwise/backend/internal/httpclient"
	"cardwise/backend/internal/storage/seaweedfs"
)

// Use stdin/stdout to avoid mounting writable directories or adding tools to
// the distroless backend image. The caller writes/reads files on the host.
func runSnapshot(ctx context.Context, export bool) error {
	cfg, err := config.LoadCatalog()
	if err != nil {
		return err
	}
	url, err := config.LoadDatabaseURL()
	if err != nil {
		return err
	}
	pool, err := database.Open(ctx, url)
	if err != nil {
		return err
	}
	defer pool.Close()

	manager := snapshot.New(pool, seaweedfs.New(httpclient.New(), cfg.FilerURL))
	if export {
		if err := manager.Export(ctx, os.Stdout, cfg.Locales); err != nil {
			return fmt.Errorf("export catalog snapshot: %w", err)
		}
		return nil
	}
	if err := manager.Import(ctx, os.Stdin, cfg.Locales, cfg.SnapshotSHA256); err != nil {
		return fmt.Errorf("import catalog snapshot: %w", err)
	}
	_, err = fmt.Fprintln(os.Stderr, "catalog snapshot restored")
	return err
}
