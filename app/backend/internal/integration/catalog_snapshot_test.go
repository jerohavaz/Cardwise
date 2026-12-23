package integration

import (
	"bytes"
	"context"
	"crypto/sha256"
	"encoding/json"
	"fmt"
	"io"
	"strings"
	"testing"
	"time"

	"cardwise/backend/internal/catalog/service"
	"cardwise/backend/internal/catalog/snapshot"
	"cardwise/backend/internal/catalog/store"
	"cardwise/backend/internal/storage"
)

type snapshotAssets map[string][]byte

func (a snapshotAssets) Put(_ context.Context, key, _ string, data []byte) error {
	a[key] = bytes.Clone(data)
	return nil
}

func (a snapshotAssets) Get(_ context.Context, key string) (io.ReadCloser, error) {
	data, ok := a[key]
	if !ok {
		return nil, storage.ErrNotFound
	}
	return io.NopCloser(bytes.NewReader(data)), nil
}

func TestCatalogSnapshotRoundTrip(t *testing.T) {
	source := integrationPool(t)
	target := integrationPool(t)
	ctx, cancel := context.WithTimeout(context.Background(), 30*time.Second)
	defer cancel()

	s := store.NewStore(source)
	if err := s.UpsertSeries(ctx, "de", json.RawMessage(
		`{"id":"base","name":"Base"}`,
	)); err != nil {
		t.Fatal(err)
	}
	if err := s.UpsertSet(ctx, "de", json.RawMessage(
		`{"id":"base1","name":"Base Set","serie":{"id":"base"}}`,
	)); err != nil {
		t.Fatal(err)
	}
	if err := s.UpsertCard(ctx, "de", json.RawMessage(
		`{"id":"base1-1","localId":"1","name":"Card","category":"Pokemon","variants_detailed":[{"variantId":"generated","type":"normal"}],"set":{"id":"base1"},"image":"https://assets.tcgdex.net/de/base/base1/1","pricing":{"cardmarket":{"idProduct":101,"trend":2.5,"updated":"2026-12-01T00:00:00Z","unit":"EUR"}}}`,
	)); err != nil {
		t.Fatal(err)
	}
	if err := s.StartSync(ctx, "de"); err != nil {
		t.Fatal(err)
	}
	if err := s.CompleteSync(ctx, "de"); err != nil {
		t.Fatal(err)
	}
	cards, err := s.SearchCards(ctx, service.SearchParams{Locale: "de", Limit: 10})
	if err != nil || len(cards) != 1 {
		t.Fatalf("cards=%v err=%v", cards, err)
	}
	assets := snapshotAssets{}
	pending, err := s.PendingAssets(ctx, "de")
	if err != nil || len(pending) != 2 {
		t.Fatalf("pending=%v err=%v", pending, err)
	}
	for _, asset := range pending {
		quality := strings.TrimPrefix(asset.Kind, "cards/")
		key := "catalog/cards/de/" + asset.ID.String() + "/" + quality + ".webp"
		assets[key] = []byte("RIFF0000WEBP")
		if err := s.SaveAsset(ctx, asset, key); err != nil {
			t.Fatal(err)
		}
	}
	var archive bytes.Buffer
	if err := snapshot.New(source, assets).Export(ctx, &archive, []string{"de"}); err != nil {
		t.Fatal(err)
	}
	hash := fmt.Sprintf("%x", sha256.Sum256(archive.Bytes()))
	targetAssets := snapshotAssets{}
	manager := snapshot.New(target, targetAssets)

	// A checksum failure rolls back all catalog rows, even after asset writes.
	err = manager.Import(
		ctx,
		bytes.NewReader(archive.Bytes()),
		[]string{"de"},
		strings.Repeat("0", 64),
	)
	if err == nil {
		t.Fatal("accepted incorrect checksum")
	}
	if empty, err := manager.Empty(ctx); err != nil || !empty {
		t.Fatalf("failed restore left catalog rows: empty=%v err=%v", empty, err)
	}
	if err := manager.Import(
		ctx,
		bytes.NewReader(archive.Bytes()),
		[]string{"de"},
		hash,
	); err != nil {
		t.Fatal(err)
	}
	if complete, err := manager.Initialized(ctx, []string{"de"}); err != nil || !complete {
		t.Fatalf("restored catalog not initialized: %v %v", complete, err)
	}
	got, err := store.NewStore(target).GetCard(ctx, cards[0].ID)
	if err != nil || got.ImageLow == nil || len(got.Variants) != 1 ||
		got.Variants[0].Pricing == nil ||
		got.Variants[0].Pricing.Cardmarket == nil ||
		got.ReferencePricing == nil || got.ReferencePricing.ProductID != 101 ||
		got.Variants[0].Pricing.Cardmarket.Source == nil || *got.Variants[0].Pricing.Cardmarket.Source != "card" ||
		got.Variants[0].Pricing.Cardmarket.Trend == nil ||
		*got.Variants[0].Pricing.Cardmarket.Trend != 2.5 {
		t.Fatalf("restored card=%+v err=%v", got, err)
	}
	if !bytes.Equal(assets[*got.ImageLow], targetAssets[*got.ImageLow]) || len(targetAssets) != 2 {
		t.Fatalf("restored assets=%v", targetAssets)
	}
	if err := manager.Import(
		ctx,
		bytes.NewReader(archive.Bytes()),
		[]string{"de"},
		hash,
	); err == nil {
		t.Fatal("accepted restore into non-empty catalog")
	}
}
