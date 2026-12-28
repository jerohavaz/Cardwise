package integration

import (
	"net/http"
	"net/http/httptest"
	"strings"
	"testing"
)

type tradeItem struct {
	VariantID string `json:"variantId"`
	Quantity  int    `json:"quantity"`
}

func (f *fixture) befriend(a, b member) {
	f.t.Helper()
	req := f.sendRequest(a, b.id, 201)
	f.http(http.MethodPost, "/v1/friends/requests/"+req.ID+"/accept", nil, b.access, 200)
}

func TestCreateTradeOffer(t *testing.T) {
	f := setup(t)
	cards := seedCollectionCards(f)
	alice := f.member("alice")
	bob := f.member("bob")
	carol := f.member("carol")
	f.befriend(alice, bob)
	f.addToCollection(
		alice.access,
		map[string]any{"variantId": cards["Pikachu"], "quantity": 2},
		201,
	)
	f.addToCollection(bob.access, map[string]any{"variantId": cards["Glurak-ex"]}, 201)
	offer := func(to member, give, get []tradeItem, want int) string {
		body := map[string]any{"receiverId": to.id, "give": give, "get": get}
		return f.http(http.MethodPost, "/v1/trades", body, alice.access, want).Body.String()
	}
	pikachu := []tradeItem{{cards["Pikachu"], 2}}
	glurak := []tradeItem{{cards["Glurak-ex"], 1}}

	body := offer(bob, pikachu, glurak, 201)
	if !strings.Contains(body, `"status":"pending"`) || strings.Contains(body, "pricing") {
		t.Fatalf("unexpected offer %s", body)
	}
	offer(bob, nil, nil, 400)
	offer(bob, []tradeItem{{cards["Pikachu"], 3}}, nil, 409)
	offer(bob, nil, []tradeItem{{cards["Bisasam"], 1}}, 409)
	offer(carol, pikachu, nil, 403)

	if n := f.count("SELECT quantity FROM inventory_entries WHERE user_id = $1", alice.id); n != 2 {
		t.Fatalf("cards were reserved, alice has %d", n)
	}
}

type tradeSummaryBody struct {
	ID   string `json:"id"`
	Give []struct {
		Name string `json:"name"`
	} `json:"give"`
}

func TestTradeOfferBoxesAndDetails(t *testing.T) {
	f := setup(t)
	cards := seedCollectionCards(f)
	alice := f.member("alice")
	bob := f.member("bob")
	carol := f.member("carol")
	f.befriend(alice, bob)
	f.addToCollection(alice.access, map[string]any{"variantId": cards["Pikachu"]}, 201)
	f.addToCollection(bob.access, map[string]any{"variantId": cards["Glurak-ex"]}, 201)
	create := func(from, to member, variant string) string {
		body := map[string]any{"receiverId": to.id, "give": []tradeItem{{variant, 1}}}
		rec := f.http(http.MethodPost, "/v1/trades", body, from.access, 201)
		return decode[struct {
			ID string `json:"id"`
		}](t, rec).ID
	}
	sent := create(alice, bob, cards["Pikachu"])
	incoming := create(bob, alice, cards["Glurak-ex"])
	done := create(alice, bob, cards["Pikachu"])
	f.exec("UPDATE trade_offers SET status = 'countered' WHERE id = $1", done)
	f.exec("UPDATE trade_offers SET countered_from_id = $1 WHERE id = $2", done, incoming)

	for box, want := range map[string]string{"sent": sent, "incoming": incoming, "done": done} {
		got := decode[[]tradeSummaryBody](
			t,
			f.http(http.MethodGet, "/v1/trades?box="+box, nil, alice.access, 200),
		)
		if len(got) != 1 || got[0].ID != want || len(got[0].Give) != 1 ||
			got[0].Give[0].Name == "" {
			t.Fatalf("unexpected %s box %+v", box, got)
		}
	}
	counts := decode[struct{ Incoming, Sent int }](
		t,
		f.http(http.MethodGet, "/v1/trades/counts", nil, alice.access, 200),
	)
	if counts.Incoming != 1 || counts.Sent != 1 {
		t.Fatalf("unexpected counts %+v", counts)
	}

	detail := decode[struct {
		History []struct {
			ID string `json:"id"`
		} `json:"history"`
	}](t, f.http(http.MethodGet, "/v1/trades/"+incoming, nil, alice.access, 200))
	if len(detail.History) != 1 || detail.History[0].ID != done {
		t.Fatalf("unexpected history %+v", detail.History)
	}
	f.http(http.MethodGet, "/v1/trades/"+incoming, nil, carol.access, 404)
	f.http(http.MethodGet, "/v1/trades?box=all", nil, alice.access, 422)
}

func TestAnswerTradeOffers(t *testing.T) {
	f := setup(t)
	cards := seedCollectionCards(f)
	alice := f.member("alice")
	bob := f.member("bob")
	f.befriend(alice, bob)
	f.addToCollection(
		alice.access,
		map[string]any{"variantId": cards["Pikachu"], "quantity": 2},
		201,
	)
	f.addToCollection(bob.access, map[string]any{"variantId": cards["Glurak-ex"]}, 201)
	owned := func(m member, card string) int {
		return f.count(
			"SELECT COALESCE(SUM(quantity), 0) FROM inventory_entries WHERE user_id = $1 AND variant_id = $2",
			m.id,
			cards[card],
		)
	}
	create := func(from, to member, give, get []tradeItem) string {
		body := map[string]any{"receiverId": to.id, "give": give, "get": get}
		return decode[struct {
			ID string `json:"id"`
		}](t, f.http(http.MethodPost, "/v1/trades", body, from.access, 201)).ID
	}
	path := func(id, verb string) string { return "/v1/trades/" + id + "/" + verb }

	id := create(
		alice,
		bob,
		[]tradeItem{{cards["Pikachu"], 2}},
		[]tradeItem{{cards["Glurak-ex"], 1}},
	)
	f.http(http.MethodPost, path(id, "accept"), nil, alice.access, 403)
	f.http(http.MethodPost, path(id, "cancel"), nil, bob.access, 403)
	f.exec("UPDATE inventory_entries SET quantity = 1 WHERE user_id = $1", alice.id)
	f.http(http.MethodPost, path(id, "accept"), nil, bob.access, 409)
	if owned(alice, "Pikachu") != 1 || owned(bob, "Glurak-ex") != 1 {
		t.Fatal("failed accept changed the collections")
	}
	f.exec("UPDATE inventory_entries SET quantity = 2 WHERE user_id = $1", alice.id)

	codes := make(chan int, 2)
	for range 2 {
		go func() {
			req := httptest.NewRequest(http.MethodPost, path(id, "accept"), nil).WithContext(f.ctx)
			req.Header.Set("Authorization", "Bearer "+bob.access)
			rec := httptest.NewRecorder()
			f.router.ServeHTTP(rec, req)
			codes <- rec.Code
		}()
	}
	if a, b := <-codes, <-codes; a+b != 200+409 {
		t.Fatalf("parallel accepts returned %d and %d", a, b)
	}
	if owned(alice, "Pikachu") != 0 || owned(alice, "Glurak-ex") != 1 ||
		owned(bob, "Pikachu") != 2 ||
		owned(bob, "Glurak-ex") != 0 {
		t.Fatal("cards not moved exactly once")
	}
	if n := f.count("SELECT count(*) FROM inventory_entries WHERE quantity < 1"); n != 0 {
		t.Fatal("negative quantity")
	}

	next := create(bob, alice, []tradeItem{{cards["Pikachu"], 1}}, nil)
	counter := decode[struct {
		Sender struct {
			ID string `json:"id"`
		} `json:"sender"`
		CounteredFromID string `json:"counteredFromId"`
	}](t, f.http(http.MethodPost, path(next, "counter"), map[string]any{
		"get": []tradeItem{{cards["Pikachu"], 2}},
	}, alice.access, 201))
	if counter.Sender.ID != alice.id.String() || counter.CounteredFromID != next {
		t.Fatalf("unexpected counter offer %+v", counter)
	}
	f.http(http.MethodPost, path(next, "decline"), nil, alice.access, 409)
}
