package service

import (
	"context"
	"errors"
	"io"
	"strings"
	"testing"

	"cardwise/backend/internal/storage"

	"github.com/google/uuid"
	"go.uber.org/zap"
)

// Only the operations used by these tests are implemented. An unexpected call
// to the embedded interface fails the test instead of silently succeeding.
type assetRepo struct {
	Repository
	card      Card
	pending   []Asset
	saved     []string
	completed bool
}

func (r *assetRepo) GetCard(context.Context, uuid.UUID) (Card, error) {
	return r.card, nil
}

func (r *assetRepo) PendingAssets(context.Context, string) ([]Asset, error) {
	return r.pending, nil
}

func (r *assetRepo) SaveAsset(_ context.Context, _ Asset, key string) error {
	r.saved = append(r.saved, key)
	return nil
}

func (r *assetRepo) CompleteImages(context.Context, string) error {
	r.completed = true
	return nil
}

type imageSource struct {
	Source
	calls    []string
	failures map[string]error
}

func (s *imageSource) Image(_ context.Context, source string) ([]byte, error) {
	s.calls = append(s.calls, source)
	return []byte("image"), s.failures[source]
}

type assetStorage struct {
	AssetStorage
	keys []string
	err  error
}

func (s *assetStorage) Put(_ context.Context, key, _ string, _ []byte) error {
	s.keys = append(s.keys, key)
	return s.err
}

func (s *assetStorage) Get(context.Context, string) (io.ReadCloser, error) {
	if s.err != nil {
		return nil, s.err
	}
	return io.NopCloser(strings.NewReader("image")), nil
}

func TestSyncAssetsSkipsMissingAndDefersOutage(t *testing.T) {
	repo := &assetRepo{}
	for _, source := range []string{"missing", "available", "outage", "later"} {
		repo.pending = append(repo.pending, Asset{
			ID: uuid.New(), Source: source, Kind: "cards/low", Suffix: "/low.webp",
		})
	}
	source := &imageSource{failures: map[string]error{
		"missing/low.webp": errors.New("404"),
		"outage/low.webp":  ErrSourceUnavailable,
	}}
	assets := &assetStorage{}
	svc := New(repo, source, assets, zap.NewNop())
	if err := svc.syncAssets(context.Background(), "de"); err != nil {
		t.Fatal(err)
	}
	if len(source.calls) != 3 || len(repo.saved) != 1 || len(assets.keys) != 1 || !repo.completed {
		t.Fatalf(
			"calls=%v saved=%v uploads=%v complete=%v",
			source.calls, repo.saved, assets.keys, repo.completed,
		)
	}
}

func TestImageMapsStorageErrors(t *testing.T) {
	key := "catalog/cards/low.webp"
	repo := &assetRepo{card: Card{ImageLow: &key}}
	assets := &assetStorage{}
	svc := New(repo, nil, assets, zap.NewNop())
	ctx := context.Background()
	id := uuid.New()
	body, err := svc.Image(ctx, id, "low")
	if err != nil {
		t.Fatal(err)
	}
	defer func() {
		if err := body.Close(); err != nil {
			t.Errorf("close: %v", err)
		}
	}()
	if _, err := svc.Image(ctx, id, "high"); !errors.Is(err, ErrNotFound) {
		t.Fatalf("expected not found: %v", err)
	}
	assets.err = storage.ErrNotFound
	if _, err := svc.Image(ctx, id, "low"); !errors.Is(err, ErrNotFound) {
		t.Fatalf("expected not found: %v", err)
	}
	assets.err = errors.New("connection failed")
	if _, err := svc.Image(ctx, id, "low"); !errors.Is(err, ErrStorageUnavailable) {
		t.Fatalf("expected unavailable: %v", err)
	}
}
