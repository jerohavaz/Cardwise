package integration

import (
	"net/http"
	"testing"
	"time"

	inventory "cardwise/backend/internal/inventory/service"
)

func TestCollectionSummary(t *testing.T) {
	f := setup(t)
	cards := seedCollectionCards(f)
	owner, auth := f.signIn(testEmail)
	_, other := f.signIn("other@example.com")
	const path = "/v1/collection/summary"
	f.http("GET", path, nil, "", http.StatusUnauthorized)

	get := func(access, query string) inventory.Summary {
		t.Helper()
		return decode[inventory.Summary](t, f.http("GET", path+query, nil, access, http.StatusOK))
	}
	assert := func(got inventory.Summary, total, unique, unpriced int64, value float64, updated string) {
		t.Helper()
		if got.TotalCards != total || got.UniqueCards != unique || got.TotalValueEur != value ||
			got.CardsWithoutPrice != unpriced || got.PriceSource != "cardmarket" {
			t.Fatalf("unexpected summary: %+v", got)
		}
		if updated == "" {
			if got.PriceUpdatedAt != nil {
				t.Fatalf("expected no price update, got %v", got.PriceUpdatedAt)
			}
		} else if got.PriceUpdatedAt == nil || got.PriceUpdatedAt.UTC().Format(time.RFC3339) != updated {
			t.Fatalf("expected price update %s, got %v", updated, got.PriceUpdatedAt)
		}
	}

	assert(get(auth.AccessToken, ""), 0, 0, 0, 0, "")
	add := func(name string, quantity int) collectionEntry {
		t.Helper()
		return f.addToCollection(auth.AccessToken, map[string]any{
			"variantId": cards[name], "quantity": quantity,
		}, http.StatusCreated)
	}
	add("Bisasam", 4)
	assert(get(auth.AccessToken, ""), 4, 1, 4, 0, "")
	normal := add("Pikachu", 3)
	add("Reverse", 2)
	retired := add("Glurak-ex", 5)

	// A later update for an uncounted price must not affect the price date.
	if _, err := f.pool.Exec(f.ctx, `
		UPDATE catalog_card_prices
		SET source_updated_at = CASE WHEN variant_id = $1::uuid
			THEN '2026-01-03T00:00:00Z'::timestamptz ELSE '2026-01-04T00:00:00Z'::timestamptz END
		WHERE variant_id IN ($1::uuid, $2::uuid)
	`, cards["Reverse"], cards["Glurak-ex"]); err != nil {
		t.Fatal(err)
	}
	if _, err := f.pool.Exec(f.ctx, `
		UPDATE catalog_card_variants SET is_active = FALSE WHERE id = $1::uuid
	`, cards["Glurak-ex"]); err != nil {
		t.Fatal(err)
	}
	f.addToCollection(other.AccessToken, map[string]any{
		"variantId": cards["Pikachu"], "quantity": 10,
	}, http.StatusCreated)

	// Seed enough additional unpriced printings to exceed the list's maximum page.
	if _, err := f.pool.Exec(f.ctx, `
		WITH printings AS (
			INSERT INTO catalog_card_variants (card_id, source_key, type)
			SELECT v.card_id, 'tcgdex:summary-' || n, 'normal'
			FROM catalog_card_variants v CROSS JOIN generate_series(1, 101) n
			WHERE v.id = $1::uuid
			RETURNING id
		)
		INSERT INTO inventory_entries (user_id, variant_id, quantity)
		SELECT $2::uuid, id, 1 FROM printings
	`, cards["Bisasam"], owner.ID); err != nil {
		t.Fatal(err)
	}
	assert(get(auth.AccessToken, ""), 115, 105, 110, 10.5, "2026-01-03T00:00:00Z")
	assert(
		get(
			auth.AccessToken,
			"?q=missing&type=Fire&variant=holo&rarity=missing&limit=1&offset=100",
		),
		115,
		105,
		110,
		10.5,
		"2026-01-03T00:00:00Z",
	)
	assert(get(other.AccessToken, ""), 10, 1, 0, 15, "2026-01-02T00:00:00Z")

	// Quantity edits and deletes apply immediately, including retired ownership.
	f.http("PATCH", "/v1/collection/"+normal.ID.String(),
		map[string]any{"quantity": 1}, auth.AccessToken, http.StatusOK)
	f.http(
		"DELETE",
		"/v1/collection/"+retired.ID.String(),
		nil,
		auth.AccessToken,
		http.StatusNoContent,
	)
	assert(get(auth.AccessToken, ""), 108, 104, 105, 7.5, "2026-01-03T00:00:00Z")
}

func TestCollectionSummaryUnreliableTrend(t *testing.T) {
	f := setup(t)
	cards := seedCollectionCards(f)
	_, auth := f.signIn(testEmail)
	for _, name := range []string{"Pikachu", "Reverse", "Glurak-ex"} {
		f.addToCollection(auth.AccessToken, map[string]any{
			"variantId": cards[name], "quantity": 2,
		}, http.StatusCreated)
	}

	// Shared, average-only and superseded trend prices are not reliable valuations.
	if _, err := f.pool.Exec(f.ctx, `
		UPDATE catalog_card_prices SET resolution = 'shared' WHERE variant_id = $1::uuid
	`, cards["Pikachu"]); err != nil {
		t.Fatal(err)
	}
	if _, err := f.pool.Exec(f.ctx, `
		UPDATE catalog_card_prices SET trend = NULL, avg30 = 1 WHERE variant_id = $1::uuid
	`, cards["Reverse"]); err != nil {
		t.Fatal(err)
	}
	if _, err := f.pool.Exec(f.ctx, `
		INSERT INTO catalog_card_prices (variant_id, resolution, fetched_at)
		SELECT variant_id, 'unavailable', MAX(fetched_at) + INTERVAL '1 day'
		FROM catalog_card_prices WHERE variant_id = $1::uuid GROUP BY variant_id
	`, cards["Glurak-ex"]); err != nil {
		t.Fatal(err)
	}
	got := decode[inventory.Summary](t,
		f.http("GET", "/v1/collection/summary", nil, auth.AccessToken, http.StatusOK))
	if got.TotalCards != 6 || got.UniqueCards != 3 || got.CardsWithoutPrice != 6 ||
		got.TotalValueEur != 0 || got.PriceUpdatedAt != nil {
		t.Fatalf("unexpected summary for unreliable prices: %+v", got)
	}
}
