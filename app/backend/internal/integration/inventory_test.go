package integration

import (
	"encoding/json"
	"fmt"
	"net/http"
	"testing"

	catalogstore "cardwise/backend/internal/catalog/store"

	"github.com/google/uuid"
)

type collectionEntry struct {
	ID       uuid.UUID `json:"id"`
	Variant  string    `json:"variant"`
	Quantity int32     `json:"quantity"`
	Card     struct {
		Data struct {
			Name string `json:"name"`
		} `json:"data"`
		Pricing struct {
			Cardmarket *struct {
				Trend *float64 `json:"trend"`
			} `json:"cardmarket"`
		} `json:"pricing"`
	} `json:"card"`
}

func seedCollectionCards(f *fixture) map[string]string {
	f.t.Helper()
	s := catalogstore.NewStore(f.pool)
	if err := s.UpsertSeries(f.ctx, "de", json.RawMessage(`{"id":"sv","name":"Karmesin & Purpur"}`)); err != nil {
		f.t.Fatal(err)
	}
	if err := s.UpsertSet(f.ctx, "de", json.RawMessage(`{"id":"sv03.5","name":"151","serie":{"id":"sv"}}`)); err != nil {
		f.t.Fatal(err)
	}
	for _, card := range []string{
		`{"id":"sv03.5-025","localId":"025","name":"Pikachu","category":"Pokemon","types":["Lightning"],"set":{"id":"sv03.5"},"pricing":{"cardmarket":{"trend":1.5,"updated":"2026-01-02T00:00:00Z"}}}`,
		`{"id":"sv03.5-006","localId":"006","name":"Glurak-ex","category":"Pokemon","types":["Fire"],"set":{"id":"sv03.5"},"pricing":{"cardmarket":{"trend":40,"updated":"2026-01-02T00:00:00Z"}}}`,
		`{"id":"sv03.5-001","localId":"001","name":"Bisasam","category":"Pokemon","types":["Grass"],"set":{"id":"sv03.5"}}`,
	} {
		if err := s.UpsertCard(f.ctx, "de", json.RawMessage(card)); err != nil {
			f.t.Fatal(err)
		}
	}
	ids := map[string]string{}
	for _, name := range []string{"Pikachu", "Glurak-ex", "Bisasam"} {
		var id string
		if err := f.pool.QueryRow(f.ctx, "SELECT id::text FROM catalog_cards WHERE name = $1", name).Scan(&id); err != nil {
			f.t.Fatal(err)
		}
		ids[name] = id
	}
	return ids
}

func (f *fixture) addToCollection(access string, body map[string]any, want int) collectionEntry {
	f.t.Helper()
	return decode[collectionEntry](f.t, f.http("POST", "/v1/collection", body, access, want))
}

func (f *fixture) collectionNames(access, query string) []string {
	f.t.Helper()
	entries := decode[[]collectionEntry](f.t, f.http("GET", "/v1/collection"+query, nil, access, 200))
	names := []string{}
	for _, e := range entries {
		names = append(names, e.Card.Data.Name)
	}
	return names
}

func TestCollectionAdd(t *testing.T) {
	f := setup(t)
	cards := seedCollectionCards(f)
	f.http("GET", "/v1/collection", nil, "", http.StatusUnauthorized)
	_, auth := f.signIn(testEmail)
	access := auth.AccessToken

	first := f.addToCollection(access, map[string]any{"cardId": cards["Pikachu"]}, http.StatusCreated)
	if first.Variant != "normal" || first.Quantity != 1 || first.Card.Data.Name != "Pikachu" {
		t.Fatalf("unexpected entry: %+v", first)
	}
	if p := first.Card.Pricing.Cardmarket; p == nil || p.Trend == nil || *p.Trend != 1.5 {
		t.Fatalf("expected price 1.5, got %+v", first.Card.Pricing)
	}

	merged := f.addToCollection(access, map[string]any{"cardId": cards["Pikachu"], "quantity": 2}, http.StatusOK)
	if merged.ID != first.ID || merged.Quantity != 3 {
		t.Fatalf("expected merged entry with quantity 3, got %+v", merged)
	}
	reverse := f.addToCollection(access, map[string]any{"cardId": cards["Pikachu"], "variant": "reverse"}, http.StatusCreated)
	if reverse.ID == first.ID {
		t.Fatal("expected separate entry for reverse variant")
	}
	unpriced := f.addToCollection(access, map[string]any{"cardId": cards["Bisasam"]}, http.StatusCreated)
	if unpriced.Card.Pricing.Cardmarket != nil {
		t.Fatalf("expected no price, got %+v", unpriced.Card.Pricing.Cardmarket)
	}

	f.http("POST", "/v1/collection", map[string]any{"cardId": uuid.NewString()}, access, http.StatusNotFound)
	f.http("POST", "/v1/collection", map[string]any{"cardId": cards["Pikachu"], "variant": "gold"}, access, http.StatusUnprocessableEntity)
	f.http("POST", "/v1/collection", map[string]any{"cardId": cards["Pikachu"], "quantity": 9997}, access, http.StatusConflict)
}

func TestCollectionList(t *testing.T) {
	f := setup(t)
	cards := seedCollectionCards(f)
	_, auth := f.signIn(testEmail)
	access := auth.AccessToken
	for _, name := range []string{"Pikachu", "Glurak-ex", "Bisasam"} {
		f.addToCollection(access, map[string]any{"cardId": cards[name]}, http.StatusCreated)
	}

	for query, want := range map[string]string{
		"":                 "[Bisasam Glurak-ex Pikachu]",
		"?q=pika":          "[Pikachu]",
		"?q=006":           "[Glurak-ex]",
		"?type=Fire":       "[Glurak-ex]",
		"?sort=price_desc": "[Glurak-ex Pikachu Bisasam]",
	} {
		if got := fmt.Sprint(f.collectionNames(access, query)); got != want {
			t.Errorf("GET /v1/collection%s: got %s, want %s", query, got, want)
		}
	}
}

func TestCollectionQuantityAndDelete(t *testing.T) {
	f := setup(t)
	cards := seedCollectionCards(f)
	_, auth := f.signIn(testEmail)
	access := auth.AccessToken
	entry := f.addToCollection(access, map[string]any{"cardId": cards["Pikachu"]}, http.StatusCreated)
	path := "/v1/collection/" + entry.ID.String()

	up := decode[collectionEntry](t, f.http("PATCH", path, map[string]any{"delta": 1}, access, http.StatusOK))
	if up.Quantity != 2 {
		t.Fatalf("expected quantity 2, got %d", up.Quantity)
	}
	f.http("PATCH", path, map[string]any{"delta": -1}, access, http.StatusOK)
	f.http("PATCH", path, map[string]any{"delta": -1}, access, http.StatusConflict)
	f.http("PATCH", path, map[string]any{"delta": 2}, access, http.StatusUnprocessableEntity)

	f.http("DELETE", path, nil, access, http.StatusNoContent)
	f.http("DELETE", path, nil, access, http.StatusNotFound)
	if names := f.collectionNames(access, ""); len(names) != 0 {
		t.Fatalf("expected empty collection, got %v", names)
	}
}

func TestCollectionOtherUser(t *testing.T) {
	f := setup(t)
	cards := seedCollectionCards(f)
	_, owner := f.signIn(testEmail)
	_, other := f.signIn("other@example.com")
	entry := f.addToCollection(owner.AccessToken, map[string]any{"cardId": cards["Pikachu"]}, http.StatusCreated)
	path := "/v1/collection/" + entry.ID.String()

	if names := f.collectionNames(other.AccessToken, ""); len(names) != 0 {
		t.Fatalf("other user sees foreign entries: %v", names)
	}
	f.http("PATCH", path, map[string]any{"delta": 1}, other.AccessToken, http.StatusNotFound)
	f.http("DELETE", path, nil, other.AccessToken, http.StatusNotFound)
	if names := f.collectionNames(owner.AccessToken, ""); len(names) != 1 {
		t.Fatalf("owner entry was changed: %v", names)
	}
}
