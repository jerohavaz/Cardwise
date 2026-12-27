package integration

import (
	"net/http"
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
