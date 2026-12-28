package integration

import (
	"context"
	"testing"
	"time"

	"cardwise/backend/migrations"

	"github.com/jackc/pgx/v5/stdlib"
)

func TestMigrationsIdempotent(t *testing.T) {
	pool := integrationPool(t)
	ctx, cancel := context.WithTimeout(context.Background(), 20*time.Second)
	defer cancel()
	cfg := pool.Config()
	db := stdlib.OpenDB(*cfg.ConnConfig)
	defer func() {
		if err := db.Close(); err != nil {
			t.Errorf("close migration database: %v", err)
		}
	}()
	if err := migrations.Up(ctx, db); err != nil {
		t.Fatal(err)
	}
	for _, table := range []string{
		"users",
		"auth_challenges",
		"refresh_sessions",
		"email_change_requests",
		"goose_identity_version",
		"friendships",
		"goose_social_version",
		"trade_offers",
		"trade_offer_items",
		"goose_trading_version",
	} {
		var present bool
		if err := pool.QueryRow(
			ctx,
			"SELECT to_regclass($1) IS NOT NULL",
			table,
		).Scan(&present); err != nil ||
			!present {
			t.Fatalf("missing migration table %s: %v", table, err)
		}
	}
}
