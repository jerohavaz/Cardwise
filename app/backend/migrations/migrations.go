// Package migrations bundles the schema and preserves existing Goose histories.
package migrations

import (
	"context"
	"database/sql"
	"embed"
	"fmt"
	"io/fs"

	"github.com/pressly/goose/v3"
	"github.com/pressly/goose/v3/lock"
)

//go:embed identity/*.sql catalog/*.sql inventory/*.sql social/*.sql trading/*.sql
var files embed.FS

// Up migrates each domain in dependency order, preserving its version table.
func Up(ctx context.Context, db *sql.DB) error {
	for _, module := range []string{"identity", "catalog", "inventory", "social", "trading"} {
		source, err := fs.Sub(files, module)
		if err != nil {
			return err
		}
		locker, err := lock.NewPostgresSessionLocker()
		if err != nil {
			return err
		}
		provider, err := goose.NewProvider(
			goose.DialectPostgres,
			db,
			source,
			goose.WithTableName("goose_"+module+"_version"),
			goose.WithSessionLocker(locker),
		)
		if err != nil {
			return fmt.Errorf("prepare %s migrations: %w", module, err)
		}
		if _, err := provider.Up(ctx); err != nil {
			return fmt.Errorf("migrate %s: %w", module, err)
		}
	}
	return nil
}
