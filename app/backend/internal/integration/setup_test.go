package integration

import (
	"context"
	"crypto/rand"
	"errors"
	"net/http"
	"os"
	"path/filepath"
	"strings"
	"testing"
	"time"

	"cardwise/backend/internal/api"
	catalogservice "cardwise/backend/internal/catalog/service"
	catalogstore "cardwise/backend/internal/catalog/store"
	db "cardwise/backend/internal/database/generated"
	identity "cardwise/backend/internal/identity/service"
	identitystore "cardwise/backend/internal/identity/store"
	inventoryservice "cardwise/backend/internal/inventory/service"
	socialservice "cardwise/backend/internal/social/service"
	"cardwise/backend/internal/token"
	tradingservice "cardwise/backend/internal/trading/service"
	tradingstore "cardwise/backend/internal/trading/store"
	"cardwise/backend/migrations"

	"github.com/google/uuid"
	"github.com/jackc/pgx/v5"
	"github.com/jackc/pgx/v5/pgxpool"
	"github.com/jackc/pgx/v5/stdlib"
	"go.uber.org/zap"
)

const (
	testIssuer   = "cardwise-identity"
	testAudience = "cardwise-api"
	testEmail    = "integration@example.com"
)

// Each test gets its own schema, even when using a shared test database.
func integrationPool(t *testing.T) *pgxpool.Pool {
	t.Helper()
	url := os.Getenv("TEST_DATABASE_URL")
	if url == "" {
		t.Skip("TEST_DATABASE_URL not set")
	}
	ctx, cancel := context.WithTimeout(context.Background(), 20*time.Second)
	defer cancel()
	admin, err := pgxpool.New(ctx, url)
	if err != nil {
		t.Fatal(err)
	}
	t.Cleanup(admin.Close)
	id, err := uuid.NewRandom()
	if err != nil {
		t.Fatal(err)
	}
	schema := "cw_test_" + strings.ReplaceAll(id.String(), "-", "")
	quoted := pgx.Identifier{schema}.Sanitize()
	if _, err := admin.Exec(ctx, "CREATE SCHEMA "+quoted); err != nil {
		t.Fatal(err)
	}
	t.Cleanup(func() {
		ctx, cancel := context.WithTimeout(context.Background(), 10*time.Second)
		defer cancel()
		if _, err := admin.Exec(ctx, "DROP SCHEMA "+quoted+" CASCADE"); err != nil {
			t.Errorf("clean test schema: %v", err)
		}
	})
	cfg, err := pgxpool.ParseConfig(url)
	if err != nil {
		t.Fatal(err)
	}
	cfg.ConnConfig.RuntimeParams["search_path"] = schema
	pool, err := pgxpool.NewWithConfig(ctx, cfg)
	if err != nil {
		t.Fatal(err)
	}
	t.Cleanup(pool.Close)
	// Apply the actual embedded migrations in this isolated schema.
	migrationDB := stdlib.OpenDB(*cfg.ConnConfig)
	defer func() {
		if err := migrationDB.Close(); err != nil {
			t.Errorf("close migration database: %v", err)
		}
	}()
	if err := migrations.Up(ctx, migrationDB); err != nil {
		t.Fatalf("embedded migrations: %v", err)
	}

	return pool
}

// A real signer is used except in the specific failure injection test.
var errInjected = errors.New("injected dependency failure")

type controllableSigner struct {
	*token.Signer
	fail bool
}

func (s *controllableSigner) Issue(id uuid.UUID) (string, error) {
	if s.fail {
		return "", errInjected
	}
	return s.Signer.Issue(id)
}

type fixture struct {
	t      *testing.T
	ctx    context.Context
	pool   *pgxpool.Pool
	store  *identitystore.Store
	svc    *identity.Service
	mail   *captureMailer
	files  *memoryStorage
	signer *controllableSigner
	cfg    identity.Config
	router http.Handler
}

func setup(t *testing.T) *fixture {
	t.Helper()
	pool := integrationPool(t)
	ctx, cancel := context.WithTimeout(context.Background(), 45*time.Second)
	t.Cleanup(cancel)
	path := filepath.Join(t.TempDir(), "jwt.pem")
	if _, err := token.EnsurePrivateKey(path); err != nil {
		t.Fatal(err)
	}
	signer, err := token.NewSigner(
		path,
		token.Config{Issuer: testIssuer, Audience: testAudience, AccessTTL: 15 * time.Minute},
	)
	if err != nil {
		t.Fatal(err)
	}
	verifier, err := token.NewVerifier(signer.PublicKey(), testIssuer, testAudience)
	if err != nil {
		t.Fatal(err)
	}
	secret := make([]byte, 32)
	if _, err := rand.Read(secret); err != nil {
		t.Fatal(err)
	}
	cfg := identity.DefaultConfig(secret)
	cfg.RefreshTTL = time.Hour
	store := identitystore.NewStore(pool)
	mail := &captureMailer{}
	controlled := &controllableSigner{Signer: signer}
	files := newMemoryStorage()
	logger := zap.NewNop()
	svc, err := identity.New(store.Repositories(), store, mail, controlled, files, cfg, logger)
	if err != nil {
		t.Fatal(err)
	}
	inventory := inventoryservice.New(db.New(pool))
	return &fixture{
		t:      t,
		ctx:    ctx,
		pool:   pool,
		store:  store,
		svc:    svc,
		mail:   mail,
		files:  files,
		signer: controlled,
		cfg:    cfg,
		router: api.Router(
			svc,
			verifier,
			logger,
			catalogservice.New(catalogstore.NewStore(pool), nil, nil, logger),
			inventory,
			socialservice.New(pool, inventory),
			tradingservice.New(tradingstore.New(pool)),
			true,
		),
	}
}
