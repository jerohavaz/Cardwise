package integration

import (
	"context"
	"encoding/json"
	"errors"
	"net/url"
	"testing"
	"time"

	"cardwise/backend/internal/catalog/service"
	"cardwise/backend/internal/catalog/store"
	db "cardwise/backend/internal/database/generated"

	"github.com/jackc/pgx/v5/pgconn"
)

func TestCatalogPersistence(t *testing.T) {
	pool := integrationPool(t)
	ctx, cancel := context.WithTimeout(context.Background(), 15*time.Second)
	defer cancel()
	s := store.NewStore(pool)
	if err := s.UpsertSeries(
		ctx,
		"de",
		json.RawMessage(`{"id":"swsh","name":"Sword & Shield"}`),
	); err != nil {
		t.Fatal(err)
	}
	if err := s.UpsertSet(
		ctx,
		"de",
		json.RawMessage(
			`{"id":"swsh3","name":"Darkness Ablaze","logo":"https://assets.tcgdex.net/de/swsh/swsh3/logo","serie":{"id":"swsh"},"cardCount":{"total":201},"releaseDate":"2020-08-14","boosters":null}`,
		),
	); err != nil {
		t.Fatal(err)
	}
	first := json.RawMessage(
		`{"id":"swsh3-136","localId":"136","name":"Furret","category":"Pokemon","set":{"id":"swsh3"},"variants":{"normal":true,"extra":true},"variants_detailed":[{"variantId":"generated","type":"normal"}],"types":["Colorless"],"illustrator":"drop","attacks":[{"name":"Hit","damage":"10+","cost":["Colorless"]}],"image":"https://assets.tcgdex.net/de/swsh/swsh3/136","pricing":{"cardmarket":{"updated":"2026-01-01T00:00:00Z","unit":"EUR","idProduct":101,"trend":1.25,"avg30":1.1,"avg":1.2}}}`,
	)
	second := json.RawMessage(
		`{"id":"swsh3-136","localId":"136","name":"Furret","category":"Pokemon","set":{"id":"swsh3"},"variants":{"normal":true,"extra":true},"variants_detailed":[{"variantId":"generated","type":"normal"}],"types":["Colorless"],"illustrator":"drop","attacks":[{"name":"Hit","damage":"10+","cost":["Colorless"]}],"image":"https://assets.tcgdex.net/de/swsh/swsh3/136","pricing":{"cardmarket":{"updated":"2026-01-02T00:00:00Z","unit":"EUR","idProduct":101,"trend":1.75,"avg30":1.4}}}`,
	)
	for _, p := range []json.RawMessage{first, first, second} {
		if err := s.UpsertCard(ctx, "de", p); err != nil {
			t.Fatal(err)
		}
	}
	cards, err := s.SearchCards(
		ctx,
		service.SearchParams{
			Locale:   "de",
			Query:    "FUR",
			CardType: "Colorless",
			Sort:     "price_desc",
			Limit:    10,
		},
	)
	if err != nil || len(cards) != 1 {
		t.Fatalf("cards=%v err=%v", cards, err)
	}
	id := cards[0].ID
	q := db.New(pool)
	prices, err := q.GetCatalogCardPriceHistory(ctx, db.GetCatalogCardPriceHistoryParams{
		CardID: id, Provider: "cardmarket", PageLimit: 10,
	})
	if err != nil || len(prices) != 1 {
		t.Fatalf("prices=%v err=%v", prices, err)
	}
	got, err := s.GetCard(ctx, id)
	if err != nil || got.Data.Name != "Furret" {
		t.Fatalf("card=%v err=%v", got, err)
	}
	// Inspect the persisted projection directly: typed decoding alone would
	// silently ignore unexpected database fields.
	raw, err := q.GetCatalogCard(ctx, id)
	if err != nil {
		t.Fatal(err)
	}
	var projection struct {
		Data map[string]json.RawMessage `json:"data"`
	}
	if err := json.Unmarshal(raw, &projection); err != nil {
		t.Fatal(err)
	}
	if _, exists := projection.Data["illustrator"]; exists {
		t.Fatal("unused illustrator persisted")
	}
	if _, exists := projection.Data["variants"]; exists {
		t.Fatal("upstream variant flags persisted")
	}
	var attacks []map[string]json.RawMessage
	if err := json.Unmarshal(projection.Data["attacks"], &attacks); err != nil {
		t.Fatal(err)
	}
	if len(attacks) != 1 {
		t.Fatalf("unexpected attacks: %v", attacks)
	}
	if _, exists := attacks[0]["cost"]; exists || string(attacks[0]["damage"]) != `"10+"` {
		t.Fatalf("unexpected attack: %v", attacks[0])
	}
	if len(got.Variants) != 1 || got.Variants[0].Pricing == nil {
		t.Fatalf("missing price: %+v", got.Variants)
	}
	price := got.Variants[0].Pricing.Cardmarket
	if price == nil || price.Trend == nil || *price.Trend != 1.75 || price.Avg30 == nil ||
		*price.Avg30 != 1.4 ||
		price.Resolution != "mapped" {
		t.Fatalf("unexpected latest pricing: %v", price)
	}
	filters, err := s.GetFilters(ctx, "de")
	if err != nil || len(filters.Types) != 1 || filters.Types[0] != "Colorless" ||
		len(filters.Variants) != 1 ||
		filters.Variants[0] != "normal" {
		t.Fatalf("filters=%v err=%v", filters, err)
	}
	// Verify two priced variants plus missing-price tracking.
	multiple := json.RawMessage(
		`{"id":"swsh3-136","localId":"136","name":"Furret","category":"Pokemon","set":{"id":"swsh3"},"variants_detailed":[{"type":"Normal","variantId":"normal-1","thirdParty":{"cardmarket":1},"pricing":{"cardmarket":{"idProduct":1,"trend":1.25,"avg30":1.1}}},{"type":"Reverse","variantId":"reverse-1","thirdParty":{"cardmarket":1},"pricing":{"cardmarket":{"idProduct":1,"trend-holo":3,"avg30-holo":2.5}}},{"type":"Holo","variantId":"holo-1","thirdParty":{"cardmarket":2}}]}`,
	)
	if err := s.UpsertCard(ctx, "de", multiple); err != nil {
		t.Fatal(err)
	}
	got, err = s.GetCard(ctx, id)
	if err != nil || len(got.Variants) != 3 {
		t.Fatalf("variants=%v err=%v", got.Variants, err)
	}
	for _, v := range got.Variants {
		switch v.Type {
		case "reverse":
			if v.Pricing == nil || v.Pricing.Cardmarket.Trend == nil ||
				*v.Pricing.Cardmarket.Trend != 3 {
				t.Fatalf("incorrect reverse price: %+v", v)
			}
		case "holo":
			if v.Pricing != nil {
				t.Fatalf("unexpected holo price: %+v", v)
			}
		}
	}
	filtered, err := s.SearchCards(ctx, service.SearchParams{
		Locale: "de", Variant: "reverse", Sort: "price_desc", Limit: 10,
	})
	if err != nil || len(filtered) != 1 || filtered[0].ID != id {
		t.Fatalf("variant search = %v, %v", filtered, err)
	}
	filters, err = s.GetFilters(ctx, "de")
	if err != nil || len(filters.Variants) != 3 {
		t.Fatalf("variant filters = %v, %v", filters, err)
	}
	for _, v := range got.Variants {
		if v.Type == "reverse" {
			prices, err := s.PriceHistory(ctx, id, &v.ID, "cardmarket", 10, 0)
			if err != nil || len(prices) != 1 || prices[0].VariantID != v.ID {
				t.Fatalf("variant history = %v, %v", prices, err)
			}
		}
	}
	assets, err := s.PendingAssets(ctx, "de")
	if err != nil || len(assets) != 3 {
		t.Fatalf("assets=%v err=%v", assets, err)
	}
	for _, asset := range assets {
		if err := s.SaveAsset(ctx, asset, "catalog/"+asset.Kind+".webp"); err != nil {
			t.Fatal(err)
		}
	}
	if err := s.CompleteImages(ctx, "de"); err != nil {
		t.Fatal(err)
	}
	assets, err = s.PendingAssets(ctx, "de")
	if err != nil || len(assets) != 0 {
		t.Fatalf("assets=%v err=%v", assets, err)
	}
	if err := s.StartSync(ctx, "de"); err != nil {
		t.Fatal(err)
	}
	if done, err := s.BootstrapComplete(ctx, "de"); err != nil || done {
		t.Fatalf("done=%v err=%v", done, err)
	}
	if err := s.CompleteSync(ctx, "de"); err != nil {
		t.Fatal(err)
	}
	if done, err := s.BootstrapComplete(ctx, "de"); err != nil || !done {
		t.Fatalf("done=%v err=%v", done, err)
	}
	if done, err := s.SyncCompleteSince(
		ctx,
		"de",
		time.Now().Add(-time.Hour),
	); err != nil ||
		!done {
		t.Fatalf("recent successful sync: done=%v err=%v", done, err)
	}
	if done, err := s.SyncCompleteSince(ctx, "de", time.Now().Add(time.Hour)); err != nil || done {
		t.Fatalf("future slot unexpectedly completed: done=%v err=%v", done, err)
	}
	var started, completed, initial time.Time
	if err := pool.QueryRow(ctx, `
		SELECT last_sync_started_at, last_sync_completed_at, completed_at
		FROM catalog_bootstrap_state WHERE locale = 'de'
	`).Scan(&started, &completed, &initial); err != nil || completed.Before(started) {
		t.Fatalf("invalid sync timestamps: started=%v completed=%v err=%v", started, completed, err)
	}
	// Starting a refresh must not make an unfinished attempt look successful.
	if err := s.StartSync(ctx, "de"); err != nil {
		t.Fatal(err)
	}
	var previous time.Time
	if err := pool.QueryRow(ctx, `
		SELECT last_sync_completed_at FROM catalog_bootstrap_state WHERE locale = 'de'
	`).Scan(&previous); err != nil || !previous.Equal(completed) {
		t.Fatalf("start changed the last successful sync: %v, %v", previous, err)
	}
	if err := s.CompleteSync(ctx, "de"); err != nil {
		t.Fatal(err)
	}
	var initialAfter, latest time.Time
	if err := pool.QueryRow(ctx, `
		SELECT completed_at, last_sync_completed_at
		FROM catalog_bootstrap_state WHERE locale = 'de'
	`).Scan(&initialAfter, &latest); err != nil || !initialAfter.Equal(initial) || latest.Before(completed) {
		t.Fatalf("unexpected timestamps: initial=%v latest=%v err=%v", initialAfter, latest, err)
	}
}

func TestCatalogHTTP(t *testing.T) {
	f := setup(t)
	s := store.NewStore(f.pool)
	if err := s.UpsertSeries(
		f.ctx,
		"de",
		json.RawMessage(`{"id":"base","name":"Base"}`),
	); err != nil {
		t.Fatal(err)
	}
	if err := s.UpsertSet(
		f.ctx,
		"de",
		json.RawMessage(`{"id":"base1","name":"Base Set","serie":{"id":"base"}}`),
	); err != nil {
		t.Fatal(err)
	}
	if err := s.UpsertCard(
		f.ctx,
		"de",
		json.RawMessage(
			`{"id":"base1-58","localId":"58","name":"Pikachu","category":"Pokemon","set":{"id":"base1"},"variants_detailed":[{"variantId":"generated","type":"normal"}]}`,
		),
	); err != nil {
		t.Fatal(err)
	}
	for _, payload := range []json.RawMessage{
		json.RawMessage(`{"id":"sv03.5","name":"151","serie":{"id":"base"}}`),
		json.RawMessage(`{"id":"sv10","name":"Wachsendes Chaos","serie":{"id":"base"}}`),
		json.RawMessage(`{"id":"base2","name":"Jungle","serie":{"id":"base"}}`),
	} {
		if err := s.UpsertSet(f.ctx, "de", payload); err != nil {
			t.Fatal(err)
		}
	}
	for _, payload := range []json.RawMessage{
		json.RawMessage(`{"id":"sv03.5-025","localId":"025","name":"Pikachu","category":"Pokemon","set":{"id":"sv03.5"}}`),
		json.RawMessage(`{"id":"sv10-001","localId":"001","name":"Algitt","category":"Pokemon","set":{"id":"sv10"}}`),
		json.RawMessage(`{"id":"base1-60","localId":"60","name":"Flegmon","category":"Pokemon","set":{"id":"base1"}}`),
		json.RawMessage(`{"id":"base2-160","localId":"160","name":"Flegmon","category":"Pokemon","set":{"id":"base2"}}`),
	} {
		if err := s.UpsertCard(f.ctx, "de", payload); err != nil {
			t.Fatal(err)
		}
	}
	f.http("GET", "/v1/catalog/cards?q=pikachu", nil, "", 401)
	_, auth := f.signIn(testEmail)
	cards := decode[[]service.Card](
		t,
		f.http("GET", "/v1/catalog/cards?q=pikachu", nil, auth.AccessToken, 200),
	)
	if len(cards) != 2 || cards[0].Data.Name != "Pikachu" || cards[1].Data.Name != "Pikachu" {
		t.Fatalf("unexpected search results: %v", cards)
	}
	for _, tc := range []struct {
		query string
		setID string
	}{
		{query: "Wachsendes Chaos", setID: "sv10"},
		{query: "Algitt Wachsendes Chaos", setID: "sv10"},
		{query: "Wachsendes Chaos Algitt", setID: "sv10"},
		{query: "  ALGITT  wachsendes chaos ", setID: "sv10"},
		{query: "Pikachu 151", setID: "sv03.5"},
		{query: "58", setID: "base1"},
		{query: "Flegmon 60", setID: "base1"},
		{query: "60 FLEGMON", setID: "base1"},
		{query: "60/102", setID: "base1"},
		{query: "Flegmon 60/102", setID: "base1"},
		{query: "Flegmon 6"},
		{query: "Flegmon 60/abc"},
		{query: "Flegmon 60/102 extra"},
		{query: "102"},
		{query: "base1-58", setID: "base1"},
		{query: "Algitt 151"},
	} {
		path := "/v1/catalog/cards?q=" + url.QueryEscape(tc.query)
		results := decode[[]service.Card](t, f.http("GET", path, nil, auth.AccessToken, 200))
		if tc.setID == "" {
			if len(results) != 0 {
				t.Errorf("search %q: expected no matches, got %v", tc.query, results)
			}
			continue
		}
		if len(results) != 1 || results[0].Data.Set.ID != tc.setID {
			t.Errorf(
				"search %q: expected one match from set %s, got %v",
				tc.query,
				tc.setID,
				results,
			)
		}
	}
	path := "/v1/catalog/cards/" + cards[0].ID.String()
	f.http("GET", path, nil, auth.AccessToken, 200)
	f.http("GET", path+"/prices", nil, auth.AccessToken, 200)
	f.http("GET", "/v1/catalog/filters?locale=de", nil, "", 401)
	filters := decode[map[string]json.RawMessage](
		t,
		f.http("GET", "/v1/catalog/filters?locale=de", nil, auth.AccessToken, 200),
	)
	if _, exists := filters["sets"]; exists {
		t.Fatalf("unexpected set filter options: %v", filters)
	}
	set := cards[0].Data.Set
	f.http("GET", "/v1/catalog/sets/"+set.UUID+"/logo", nil, "", 404)
	f.http("GET", path+"/image/low", nil, "", 404)
}

func TestCatalogMarketplaceConflicts(t *testing.T) {
	pool := integrationPool(t)
	ctx, cancel := context.WithTimeout(context.Background(), 15*time.Second)
	defer cancel()
	s := store.NewStore(pool)
	for _, locale := range []string{"de", "en"} {
		if err := s.UpsertSeries(
			ctx,
			locale,
			json.RawMessage(`{"id":"xy","name":"XY"}`),
		); err != nil {
			t.Fatal(err)
		}
		if err := s.UpsertSet(
			ctx,
			locale,
			json.RawMessage(`{"id":"xyp","name":"Promos","serie":{"id":"xy"}}`),
		); err != nil {
			t.Fatal(err)
		}
	}

	mew := json.RawMessage(`{"id":"xyp-XY192","localId":"XY192","name":"Mew","category":"Pokemon",
		"set":{"id":"xyp"},"variants_detailed":[{"variantId":"generated","type":"normal"}],
		"pricing":{"cardmarket":{"idProduct":554275,"trend":5550}}}`)
	for _, locale := range []string{"de", "en"} {
		if err := s.UpsertCard(ctx, locale, mew); err != nil {
			t.Fatal(err)
		}
	}
	cards, err := s.SearchCards(ctx, service.SearchParams{Locale: "de", Limit: 10})
	if err != nil || len(cards) != 1 || cards[0].ReferencePricing == nil ||
		len(cards[0].Variants) != 1 || cards[0].Variants[0].Pricing == nil {
		t.Fatalf("same logical card across locales must not conflict: %v %v", cards, err)
	}
	id := cards[0].ID
	mewtwo := json.RawMessage(
		`{"id":"xyp-XY101","localId":"XY101","name":"Mewtwo","category":"Pokemon",
		"set":{"id":"xyp"},"variants_detailed":[{"variantId":"generated","type":"normal"}],
		"pricing":{"cardmarket":{"idProduct":554275,"trend":5550}}}`,
	)
	if err := s.UpsertCard(ctx, "de", mewtwo); err != nil {
		t.Fatal(err)
	}
	got, err := s.GetCard(ctx, id)
	if err != nil || got.ReferencePricing != nil || len(got.Variants) != 1 ||
		got.Variants[0].Pricing != nil {
		t.Fatalf("conflicting prices must be hidden: %+v %v", got, err)
	}
	history, err := s.PriceHistory(ctx, id, nil, "cardmarket", 10, 0)
	if err != nil || len(history) != 1 || history[0].Pricing.Trend != nil ||
		history[0].Pricing.Resolution != "unavailable" {
		t.Fatalf("conflicting history must be hidden: %+v %v", history, err)
	}
}

func TestGeneratedVariantKeysRemainStableOnRefresh(t *testing.T) {
	pool := integrationPool(t)
	ctx, cancel := context.WithTimeout(context.Background(), 15*time.Second)
	defer cancel()
	s := store.NewStore(pool)
	if err := s.UpsertSeries(
		ctx,
		"de",
		json.RawMessage(`{"id":"swsh","name":"Sword & Shield"}`),
	); err != nil {
		t.Fatal(err)
	}
	if err := s.UpsertSet(
		ctx,
		"de",
		json.RawMessage(`{"id":"swsh1","name":"Sword & Shield","serie":{"id":"swsh"}}`),
	); err != nil {
		t.Fatal(err)
	}
	payload := json.RawMessage(`{"id":"swsh1-2","localId":"2","name":"Roselia","category":"Pokemon",
		"set":{"id":"swsh1"},"variants_detailed":[
			{"variantId":"generated","type":"normal","size":"Standard"},
			{"variantId":"generated","type":"reverse","size":"Standard"}
		],"pricing":{"cardmarket":{"idProduct":436189,"trend":0.07,"trend-holo":0.24}}}`)
	var before []string
	for i := 0; i < 2; i++ {
		if err := s.UpsertCard(ctx, "de", payload); err != nil {
			t.Fatal(err)
		}
		cards, err := s.SearchCards(ctx, service.SearchParams{Locale: "de", Limit: 10})
		if err != nil || len(cards) != 1 || len(cards[0].Variants) != 2 {
			t.Fatalf("generated variants must stay separate: %v %v", cards, err)
		}
		for _, v := range cards[0].Variants {
			if v.Pricing == nil || v.Pricing.Cardmarket == nil ||
				v.Pricing.Cardmarket.Source == nil ||
				*v.Pricing.Cardmarket.Source != "card" {
				t.Fatalf("missing fallback price: %+v", v)
			}
		}
		ids := []string{cards[0].Variants[0].ID.String(), cards[0].Variants[1].ID.String()}
		if i == 0 {
			before = ids
		} else if before[0] != ids[0] || before[1] != ids[1] {
			t.Fatalf("variant UUIDs changed: %v -> %v", before, ids)
		}
	}

	// A temporary flag-only response must not retire the existing printings.
	if err := s.UpsertCard(ctx, "de", json.RawMessage(`{
		"id":"swsh1-2","localId":"2","name":"Roselia","category":"Pokemon",
		"set":{"id":"swsh1"},"variants":{"normal":true}
	}`)); err != nil {
		t.Fatal(err)
	}
	cards, err := s.SearchCards(ctx, service.SearchParams{Locale: "de", Limit: 10})
	if err != nil || len(cards) != 1 || len(cards[0].Variants) != 2 ||
		cards[0].Variants[0].ID.String() != before[0] || cards[0].Variants[1].ID.String() != before[1] {
		t.Fatalf("flag-only refresh changed existing printings: %v %v", cards, err)
	}

	// A new flag-only card remains searchable, but cannot create an owned printing.
	if err := s.UpsertCard(ctx, "de", json.RawMessage(`{
		"id":"swsh1-3","localId":"3","name":"Card without printings","category":"Pokemon",
		"set":{"id":"swsh1"},"variants":{"normal":true}
	}`)); err != nil {
		t.Fatal(err)
	}
	newCards, err := s.SearchCards(
		ctx,
		service.SearchParams{Locale: "de", Query: "swsh1-3", Limit: 10},
	)
	if err != nil || len(newCards) != 1 || len(newCards[0].Variants) != 0 {
		t.Fatalf("flags must not create variants: %v %v", newCards, err)
	}

	// The catalog schema rejects unsupported printing identities.
	_, err = pool.Exec(
		ctx,
		"UPDATE catalog_card_variants SET source_key = 'legacy:normal' WHERE id = $1::uuid",
		before[0],
	)
	var constraintErr *pgconn.PgError
	if !errors.As(err, &constraintErr) || constraintErr.Code != "23514" {
		t.Fatalf("expected source-key check constraint violation, got %v", err)
	}
}
