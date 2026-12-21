package integration

import (
	"encoding/json"
	"fmt"
	"net/http"
	"testing"

	catalogstore "cardwise/backend/internal/catalog/store"
	"cardwise/backend/internal/shared/card"

	"github.com/google/uuid"
)

type collectionEntry struct {
	ID      uuid.UUID `json:"id"`
	Variant struct {
		Type    string `json:"type"`
		Pricing *struct {
			Cardmarket *struct {
				Trend *float64 `json:"trend"`
			} `json:"cardmarket"`
		} `json:"pricing"`
	} `json:"variant"`
	Quantity int32 `json:"quantity"`
	Card     struct {
		Data struct {
			Name string `json:"name"`
		} `json:"data"`
	} `json:"card"`
}

func seedCollectionCards(f *fixture) map[string]string {
	f.t.Helper()
	s := catalogstore.NewStore(f.pool)
	series := json.RawMessage(`{"id":"sv","name":"Karmesin & Purpur"}`)
	if err := s.UpsertSeries(f.ctx, "de", series); err != nil {
		f.t.Fatal(err)
	}
	set := json.RawMessage(`{"id":"sv03.5","name":"151","serie":{"id":"sv"}}`)
	if err := s.UpsertSet(f.ctx, "de", set); err != nil {
		f.t.Fatal(err)
	}
	for _, card := range []string{
		`{"id":"sv03.5-025","localId":"025","name":"Pikachu","category":"Pokemon","variants_detailed":[{"variantId":"generated","type":"normal"},{"variantId":"generated","type":"reverse"}],"types":["Lightning"],"set":{"id":"sv03.5"},"pricing":{"cardmarket":{"idProduct":101,"trend":1.5,"trend-holo":3,"updated":"2026-01-02T00:00:00Z"}}}`,
		`{"id":"sv03.5-006","localId":"006","name":"Glurak-ex","category":"Pokemon","variants_detailed":[{"variantId":"generated","type":"holo"}],"types":["Fire"],"set":{"id":"sv03.5"},"pricing":{"cardmarket":{"idProduct":102,"trend":40,"updated":"2026-01-02T00:00:00Z"}}}`,
		`{"id":"sv03.5-001","localId":"001","name":"Bisasam","category":"Pokemon","variants_detailed":[{"variantId":"generated","type":"normal"}],"types":["Grass"],"set":{"id":"sv03.5"}}`,
	} {
		if err := s.UpsertCard(f.ctx, "de", json.RawMessage(card)); err != nil {
			f.t.Fatal(err)
		}
	}
	ids := map[string]string{}
	for _, name := range []string{"Pikachu", "Glurak-ex", "Bisasam"} {
		var id string
		row := f.pool.QueryRow(
			f.ctx,
			"SELECT v.id::text FROM catalog_cards c JOIN catalog_card_variants v ON v.card_id = c.id WHERE c.name = $1 AND v.type <> 'reverse'",
			name,
		)
		if err := row.Scan(&id); err != nil {
			f.t.Fatal(err)
		}
		ids[name] = id
	}
	var reverse string
	if err := f.pool.QueryRow(f.ctx, "SELECT id::text FROM catalog_card_variants WHERE type = 'reverse'").
		Scan(&reverse); err != nil {
		f.t.Fatal(err)
	}
	ids["Reverse"] = reverse
	return ids
}

func (f *fixture) addToCollection(access string, body map[string]any, want int) collectionEntry {
	f.t.Helper()
	return decode[collectionEntry](f.t, f.http("POST", "/v1/collection", body, access, want))
}

func (f *fixture) collectionNames(access, query string) []string {
	f.t.Helper()
	rec := f.http("GET", "/v1/collection"+query, nil, access, http.StatusOK)
	names := []string{}
	for _, e := range decode[[]collectionEntry](f.t, rec) {
		names = append(names, e.Card.Data.Name)
	}
	return names
}

func TestCollectionAdd(t *testing.T) {
	f := setup(t)
	cards := seedCollectionCards(f)
	pikachu := cards["Pikachu"]
	f.http("GET", "/v1/collection", nil, "", http.StatusUnauthorized)
	_, auth := f.signIn(testEmail)
	add := func(body map[string]any, want int) collectionEntry {
		return f.addToCollection(auth.AccessToken, body, want)
	}

	first := add(map[string]any{"variantId": pikachu}, http.StatusCreated)
	if first.Variant.Type != "normal" || first.Quantity != 1 || first.Card.Data.Name != "Pikachu" {
		t.Fatalf("unexpected entry: %+v", first)
	}
	if first.Variant.Pricing == nil {
		t.Fatal("missing normal price")
	}
	if p := first.Variant.Pricing.Cardmarket; p == nil || p.Trend == nil || *p.Trend != 1.5 {
		t.Fatalf("expected price 1.5, got %+v", first.Variant.Pricing)
	}

	merged := add(map[string]any{"variantId": pikachu, "quantity": 2}, http.StatusOK)
	if merged.ID != first.ID || merged.Quantity != 3 {
		t.Fatalf("expected merged entry with quantity 3, got %+v", merged)
	}
	reverse := add(map[string]any{"variantId": cards["Reverse"]}, http.StatusCreated)
	if reverse.ID == first.ID || reverse.Variant.Pricing == nil ||
		reverse.Variant.Pricing.Cardmarket == nil ||
		reverse.Variant.Pricing.Cardmarket.Trend == nil ||
		*reverse.Variant.Pricing.Cardmarket.Trend != 3 {
		t.Fatal("expected separate entry for reverse variant")
	}
	unpriced := add(map[string]any{"variantId": cards["Bisasam"]}, http.StatusCreated)
	if unpriced.Variant.Pricing != nil {
		t.Fatalf("expected no price, got %+v", unpriced.Variant.Pricing)
	}

	add(map[string]any{"variantId": uuid.NewString()}, http.StatusNotFound)
	add(map[string]any{"variantId": "gold"}, http.StatusUnprocessableEntity)
	add(map[string]any{"variantId": pikachu, "quantity": 9997}, http.StatusConflict)
}

func TestCollectionList(t *testing.T) {
	f := setup(t)
	cards := seedCollectionCards(f)
	_, auth := f.signIn(testEmail)
	for _, name := range []string{"Pikachu", "Glurak-ex", "Bisasam"} {
		body := map[string]any{"variantId": cards[name]}
		f.addToCollection(auth.AccessToken, body, http.StatusCreated)
	}

	filters := decode[card.Filters](
		t,
		f.http("GET", "/v1/collection/filters", nil, auth.AccessToken, http.StatusOK),
	)
	if fmt.Sprint(filters.Variants) != "[holo normal]" {
		t.Fatalf("unexpected owned filters: %+v", filters)
	}

	for _, tc := range []struct{ query, want string }{
		{"", "[Bisasam Glurak-ex Pikachu]"},
		{"?q=pika", "[Pikachu]"},
		{"?q=006", "[Glurak-ex]"},
		{"?q=151", "[Bisasam Glurak-ex Pikachu]"},
		{"?q=Glurak-ex+006", "[Glurak-ex]"},
		{"?q=006%2F165", "[Glurak-ex]"},
		{"?q=Glurak-ex+006%2F165", "[Glurak-ex]"},
		{"?q=Glurak-ex+06", "[]"},
		{"?q=Glurak-ex+025", "[]"},
		{"?q=165", "[]"},
		{"?type=Fire", "[Glurak-ex]"},
		{"?variant=holo", "[Glurak-ex]"},
		{"?sort=price_desc", "[Glurak-ex Pikachu Bisasam]"},
	} {
		got := fmt.Sprint(f.collectionNames(auth.AccessToken, tc.query))
		if got != tc.want {
			t.Errorf("GET /v1/collection%s: got %s, want %s", tc.query, got, tc.want)
		}
	}
}

func TestCollectionQuantityAndDelete(t *testing.T) {
	f := setup(t)
	cards := seedCollectionCards(f)
	_, auth := f.signIn(testEmail)
	access := auth.AccessToken
	body := map[string]any{"variantId": cards["Pikachu"]}
	entry := f.addToCollection(access, body, http.StatusCreated)
	path := "/v1/collection/" + entry.ID.String()

	rec := f.http("PATCH", path, map[string]any{"quantity": 2}, access, http.StatusOK)
	if up := decode[collectionEntry](t, rec); up.Quantity != 2 {
		t.Fatalf("expected quantity 2, got %d", up.Quantity)
	}
	f.http("PATCH", path, map[string]any{"quantity": 1}, access, http.StatusOK)
	f.http("PATCH", path, map[string]any{"quantity": 1}, access, http.StatusOK)
	f.http("PATCH", path, map[string]any{"quantity": 0}, access, http.StatusUnprocessableEntity)
	f.http("PATCH", path, map[string]any{"quantity": 10000}, access, http.StatusUnprocessableEntity)

	f.http("DELETE", path, nil, access, http.StatusNoContent)
	f.http("DELETE", path, nil, access, http.StatusNotFound)
	if names := f.collectionNames(access, ""); len(names) != 0 {
		t.Fatalf("expected empty collection, got %v", names)
	}
}

func TestInactivePrintingRemainsOwned(t *testing.T) {
	f := setup(t)
	cards := seedCollectionCards(f)
	_, auth := f.signIn(testEmail)
	body := map[string]any{"variantId": cards["Reverse"]}
	entry := f.addToCollection(auth.AccessToken, body, http.StatusCreated)
	if _, err := f.pool.Exec(
		f.ctx,
		"UPDATE catalog_card_variants SET is_active = FALSE WHERE id = $1::uuid",
		cards["Reverse"],
	); err != nil {
		t.Fatal(err)
	}
	names := f.collectionNames(auth.AccessToken, "?variant=reverse")
	if fmt.Sprint(names) != "[Pikachu]" {
		t.Fatalf("inactive ownership disappeared: %v", names)
	}
	f.addToCollection(auth.AccessToken, body, http.StatusNotFound)
	f.http(
		"PATCH",
		"/v1/collection/"+entry.ID.String(),
		map[string]any{"quantity": 4},
		auth.AccessToken,
		http.StatusOK,
	)
}

func TestCollectionOtherUser(t *testing.T) {
	f := setup(t)
	cards := seedCollectionCards(f)
	_, owner := f.signIn(testEmail)
	_, other := f.signIn("other@example.com")
	body := map[string]any{"variantId": cards["Pikachu"]}
	entry := f.addToCollection(owner.AccessToken, body, http.StatusCreated)
	path := "/v1/collection/" + entry.ID.String()

	if names := f.collectionNames(other.AccessToken, ""); len(names) != 0 {
		t.Fatalf("other user sees foreign entries: %v", names)
	}
	f.http("PATCH", path, map[string]any{"quantity": 2}, other.AccessToken, http.StatusNotFound)
	f.http("DELETE", path, nil, other.AccessToken, http.StatusNotFound)
	if names := f.collectionNames(owner.AccessToken, ""); len(names) != 1 {
		t.Fatalf("owner entry was changed: %v", names)
	}
}
