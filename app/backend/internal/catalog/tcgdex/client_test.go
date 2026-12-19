package tcgdex

import (
	"context"
	"encoding/json"
	"net/http"
	"net/http/httptest"
	"testing"

	"cardwise/backend/internal/httpclient"
)

func TestGetFullCard(t *testing.T) {
	server := httptest.NewServer(http.HandlerFunc(func(w http.ResponseWriter, r *http.Request) {
		if r.URL.Path != "/de/cards/swsh3-136" {
			t.Errorf("unexpected path: %s", r.URL.Path)
		}
		w.Header().Set("Content-Type", "application/json")
		_, _ = w.Write(
			[]byte(
				`{"id":"swsh3-136","name":"Furret","additionalField":true,"image":"https://assets.tcgdex.net/de/swsh/swsh3/136"}`,
			),
		)
	}))
	defer server.Close()
	client := New(httpclient.New(), server.URL, 0)
	card, err := client.Detail(context.Background(), "de", "cards", "swsh3-136")
	if err != nil || card.ID != "swsh3-136" || len(card.Payload) == 0 {
		t.Fatalf("card=%+v raw=%s err=%v", card, card.Payload, err)
	}
}

func TestNotFound(t *testing.T) {
	server := httptest.NewServer(http.NotFoundHandler())
	defer server.Close()
	if _, err := New(
		httpclient.New(),
		server.URL,
		0,
	).Detail(context.Background(), "de", "cards", "missing"); err == nil {
		t.Fatal("expected error")
	}
}

func TestListExcludesPocket(t *testing.T) {
	for _, tc := range []struct {
		resource string
		filter   string
		id       string
	}{
		{"series", "id", "base"},
		{"sets", "serie.id", "base1"},
	} {
		t.Run(tc.resource, func(t *testing.T) {
			server := httptest.NewServer(
				http.HandlerFunc(func(w http.ResponseWriter, r *http.Request) {
					if r.URL.Path != "/de/"+tc.resource ||
						r.URL.Query().Get(tc.filter) != "neq:tcgp" {
						t.Errorf("unexpected request: %s", r.URL)
						http.Error(w, "missing Pocket exclusion", http.StatusBadRequest)
						return
					}
					_ = json.NewEncoder(w).Encode([]brief{{ID: tc.id}})
				}),
			)
			defer server.Close()

			c := New(httpclient.New(), server.URL, 0)
			ids, err := c.List(context.Background(), "de", tc.resource)
			if err != nil || len(ids) != 1 || ids[0] != tc.id {
				t.Fatalf("ids=%v err=%v", ids, err)
			}
		})
	}
}

func TestSetAndListValidation(t *testing.T) {
	server := httptest.NewServer(http.HandlerFunc(func(w http.ResponseWriter, r *http.Request) {
		switch r.URL.Path {
		case "/de/sets":
			_, _ = w.Write([]byte(`[{"id":"base1"}]`))
		case "/de/sets/base1":
			_, _ = w.Write([]byte(`{"id":"base1","cards":[{"id":"base1-1"}]}`))
		case "/de/sets/bad":
			_, _ = w.Write([]byte(`{"id":"bad"}`))
		default:
			http.NotFound(w, r)
		}
	}))
	defer server.Close()
	c := New(httpclient.New(), server.URL, 0)
	ctx := context.Background()
	ids, err := c.List(ctx, "de", "sets")
	if err != nil || len(ids) != 1 || ids[0] != "base1" {
		t.Fatalf("ids=%v err=%v", ids, err)
	}
	doc, err := c.Detail(ctx, "de", "sets", "base1")
	if err != nil || len(doc.CardIDs) != 1 || doc.CardIDs[0] != "base1-1" {
		t.Fatalf("doc=%+v err=%v", doc, err)
	}
	if _, err := c.Detail(ctx, "de", "sets", "bad"); err == nil {
		t.Fatal("accepted set without cards")
	}
	if _, err := c.Image(ctx, "https://example.com/image.webp"); err == nil {
		t.Fatal("accepted external host")
	}
}

func TestEnglishImageFallbackPreservesLocalizedData(t *testing.T) {
	server := httptest.NewServer(http.HandlerFunc(func(w http.ResponseWriter, r *http.Request) {
		switch r.URL.Path {
		case "/de/cards/basep-1":
			_, _ = w.Write(
				[]byte(`{"id":"basep-1","name":"Deutsch","pricing":{"cardmarket":{"trend":2}}}`),
			)
		case "/en/cards/basep-1":
			_, _ = w.Write(
				[]byte(
					`{"id":"basep-1","name":"English","image":"https://assets.tcgdex.net/en/base/basep/1","pricing":{"cardmarket":{"trend":4}}}`,
				),
			)
		default:
			http.NotFound(w, r)
		}
	}))
	defer server.Close()
	doc, err := New(
		httpclient.New(),
		server.URL,
		0,
	).Detail(context.Background(), "de", "cards", "basep-1")
	if err != nil {
		t.Fatal(err)
	}
	var fields map[string]json.RawMessage
	if err := json.Unmarshal(doc.Payload, &fields); err != nil {
		t.Fatal(err)
	}
	if string(fields["name"]) != `"Deutsch"` ||
		string(fields["image"]) != `"https://assets.tcgdex.net/en/base/basep/1"` ||
		string(fields["pricing"]) != `{"cardmarket":{"trend":2}}` {
		t.Fatalf("unexpected fallback data: %s", doc.Payload)
	}
}
