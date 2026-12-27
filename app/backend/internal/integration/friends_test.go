package integration

import (
	"net/http"
	"slices"
	"strings"
	"testing"
	"time"

	"github.com/google/uuid"
)

type member struct {
	id     uuid.UUID
	access string
}

type friendRequestBody struct {
	ID        string `json:"id"`
	Status    string `json:"status"`
	Direction string `json:"direction"`
	User      struct {
		ID string `json:"id"`
	} `json:"user"`
}

type searchResultBody struct {
	Username   string `json:"username"`
	Friendship string `json:"friendship"`
}

func (f *fixture) member(name string) member {
	f.t.Helper()
	u, r := f.signIn(strings.ToLower(name) + "@example.com")
	f.http(
		http.MethodPost,
		"/v1/users/me/username",
		map[string]string{"username": name},
		r.AccessToken,
		200,
	)
	return member{id: u.ID, access: r.AccessToken}
}

func (f *fixture) sendRequest(from member, to uuid.UUID, want int) friendRequestBody {
	f.t.Helper()
	rec := f.http(
		http.MethodPost,
		"/v1/friends/requests",
		map[string]string{"userId": to.String()},
		from.access,
		want,
	)
	if want >= 300 {
		return friendRequestBody{}
	}
	return decode[friendRequestBody](f.t, rec)
}

func TestUserSearch(t *testing.T) {
	f := setup(t)
	viewer := f.member("viewer_ali")
	f.member("ali")
	alice := f.member("Alice")
	f.member("kali")
	f.member("bob")
	inactive := f.member("alix")
	f.exec("UPDATE users SET is_active = FALSE WHERE id = $1", inactive.id)
	f.signIn("noname@example.com")
	f.sendRequest(viewer, alice.id, 201)

	results := decode[[]searchResultBody](
		t,
		f.http(http.MethodGet, "/v1/users/search?q=ALI", nil, viewer.access, 200),
	)
	var names []string
	for _, r := range results {
		names = append(names, r.Username)
	}
	if !slices.Equal(names, []string{"ali", "Alice", "kali"}) {
		t.Fatalf("unexpected search result %v", names)
	}
	if results[1].Friendship != "request_sent" || results[0].Friendship != "none" {
		t.Fatalf("unexpected friendship state %+v", results)
	}
	page := decode[[]searchResultBody](
		t,
		f.http(http.MethodGet, "/v1/users/search?q=ali&limit=1&offset=1", nil, viewer.access, 200),
	)
	if len(page) != 1 || page[0].Username != "Alice" {
		t.Fatalf("unexpected page %+v", page)
	}
	f.http(http.MethodGet, "/v1/users/search?q=a%20b", nil, viewer.access, 422)
	f.http(http.MethodGet, "/v1/users/search?q=ali", nil, "", 401)
}

func TestFriendRequestAccept(t *testing.T) {
	f := setup(t)
	alice := f.member("alice")
	bob := f.member("bob")
	carol := f.member("carol")

	req := f.sendRequest(alice, bob.id, 201)
	if req.Status != "pending" || req.Direction != "outgoing" || req.User.ID != bob.id.String() {
		t.Fatalf("unexpected request %+v", req)
	}
	f.sendRequest(alice, bob.id, 409)

	accept := "/v1/friends/requests/" + req.ID + "/accept"
	f.http(http.MethodPost, accept, nil, alice.access, 403)
	f.http(http.MethodPost, accept, nil, carol.access, 404)
	accepted := decode[friendRequestBody](t, f.http(http.MethodPost, accept, nil, bob.access, 200))
	if accepted.Status != "accepted" || accepted.Direction != "incoming" {
		t.Fatalf("unexpected accepted request %+v", accepted)
	}
	f.http(http.MethodPost, accept, nil, bob.access, 409)
	f.sendRequest(bob, alice.id, 409)
}

func TestFriendRequestDeclineAndCancel(t *testing.T) {
	f := setup(t)
	alice := f.member("alice")
	bob := f.member("bob")

	req := f.sendRequest(alice, bob.id, 201)
	f.http(http.MethodPost, "/v1/friends/requests/"+req.ID+"/decline", nil, alice.access, 403)
	f.http(http.MethodPost, "/v1/friends/requests/"+req.ID+"/decline", nil, bob.access, 204)

	req = f.sendRequest(alice, bob.id, 201)
	f.http(http.MethodDelete, "/v1/friends/requests/"+req.ID, nil, bob.access, 403)
	f.http(http.MethodDelete, "/v1/friends/requests/"+req.ID, nil, alice.access, 204)
	f.http(http.MethodPost, "/v1/friends/requests/"+req.ID+"/accept", nil, bob.access, 404)

	if n := f.count("SELECT count(*) FROM friendships"); n != 0 {
		t.Fatalf("got %d friendships, want none", n)
	}
}

func TestMutualFriendRequestAccepts(t *testing.T) {
	f := setup(t)
	alice := f.member("alice")
	bob := f.member("bob")

	req := f.sendRequest(alice, bob.id, 201)
	mutual := f.sendRequest(bob, alice.id, 200)
	if mutual.ID != req.ID || mutual.Status != "accepted" {
		t.Fatalf("unexpected mutual request %+v", mutual)
	}
}

func TestFriendRequestRules(t *testing.T) {
	f := setup(t)
	alice := f.member("alice")
	unnamed, auth := f.signIn("unnamed@example.com")

	f.sendRequest(alice, alice.id, 400)
	f.sendRequest(alice, uuid.New(), 404)
	f.sendRequest(alice, unnamed.ID, 404)
	f.sendRequest(member{access: auth.AccessToken}, alice.id, 403)
}

type friendBody struct {
	ID       string    `json:"id"`
	Username string    `json:"username"`
	Since    time.Time `json:"since"`
}

type friendRequestsBody struct {
	Incoming []friendRequestBody `json:"incoming"`
	Outgoing []friendRequestBody `json:"outgoing"`
}

func (f *fixture) friends(m member) []friendBody {
	f.t.Helper()
	return decode[[]friendBody](f.t, f.http(http.MethodGet, "/v1/friends", nil, m.access, 200))
}

func TestFriendListAndRemoval(t *testing.T) {
	f := setup(t)
	alice := f.member("alice")
	bob := f.member("bob")
	carol := f.member("carol")
	dave := f.member("dave")

	req := f.sendRequest(alice, bob.id, 201)
	f.http(http.MethodPost, "/v1/friends/requests/"+req.ID+"/accept", nil, bob.access, 200)
	incoming := f.sendRequest(carol, alice.id, 201)
	outgoing := f.sendRequest(alice, dave.id, 201)

	friends := f.friends(alice)
	if len(friends) != 1 || friends[0].ID != bob.id.String() || friends[0].Username != "bob" ||
		friends[0].Since.IsZero() {
		t.Fatalf("unexpected friends %+v", friends)
	}
	if got := f.friends(bob); len(got) != 1 || got[0].ID != alice.id.String() {
		t.Fatalf("unexpected friends %+v", got)
	}
	if got := f.friends(carol); len(got) != 0 {
		t.Fatalf("unexpected friends %+v", got)
	}

	requests := decode[friendRequestsBody](
		t,
		f.http(http.MethodGet, "/v1/friends/requests", nil, alice.access, 200),
	)
	if len(requests.Incoming) != 1 || requests.Incoming[0].ID != incoming.ID ||
		len(requests.Outgoing) != 1 || requests.Outgoing[0].ID != outgoing.ID {
		t.Fatalf("unexpected requests %+v", requests)
	}
	requests = decode[friendRequestsBody](
		t,
		f.http(http.MethodGet, "/v1/friends/requests", nil, bob.access, 200),
	)
	if len(requests.Incoming) != 0 || len(requests.Outgoing) != 0 {
		t.Fatalf("unexpected requests %+v", requests)
	}

	f.http(http.MethodDelete, "/v1/friends/"+carol.id.String(), nil, alice.access, 404)
	f.http(http.MethodDelete, "/v1/friends/"+bob.id.String(), nil, alice.access, 204)
	f.http(http.MethodDelete, "/v1/friends/"+bob.id.String(), nil, alice.access, 404)
	if len(f.friends(alice)) != 0 || len(f.friends(bob)) != 0 {
		t.Fatal("friendship not removed for both users")
	}
	f.sendRequest(bob, alice.id, 201)
	f.http(http.MethodGet, "/v1/friends", nil, "", 401)
}

type profileBody struct {
	TotalCards  int64  `json:"totalCards"`
	UniqueCards int64  `json:"uniqueCards"`
	Friendship  string `json:"friendship"`
}

func (f *fixture) profile(viewer member, id uuid.UUID) profileBody {
	f.t.Helper()
	return decode[profileBody](
		f.t,
		f.http(http.MethodGet, "/v1/users/"+id.String(), nil, viewer.access, 200),
	)
}

func TestCollectorProfileAndFriendCollection(t *testing.T) {
	f := setup(t)
	cards := seedCollectionCards(f)
	alice := f.member("alice")
	bob := f.member("bob")
	f.addToCollection(
		alice.access,
		map[string]any{"variantId": cards["Pikachu"], "quantity": 3},
		201,
	)
	f.addToCollection(alice.access, map[string]any{"variantId": cards["Glurak-ex"]}, 201)
	collection := "/v1/users/" + alice.id.String() + "/collection"

	got := f.profile(bob, alice.id)
	if got.TotalCards != 4 || got.UniqueCards != 2 || got.Friendship != "none" {
		t.Fatalf("unexpected profile %+v", got)
	}
	f.http(http.MethodGet, collection, nil, bob.access, 403)

	req := f.sendRequest(bob, alice.id, 201)
	if f.profile(bob, alice.id).Friendship != "request_sent" ||
		f.profile(alice, bob.id).Friendship != "request_received" {
		t.Fatal("unexpected pending friendship state")
	}
	f.http(http.MethodGet, collection, nil, bob.access, 403)

	f.http(http.MethodPost, "/v1/friends/requests/"+req.ID+"/accept", nil, alice.access, 200)
	if f.profile(bob, alice.id).Friendship != "friends" {
		t.Fatal("unexpected accepted friendship state")
	}
	rec := f.http(http.MethodGet, collection, nil, bob.access, 200)
	for _, field := range []string{"pricing", "referencePricing", "trend", "Value"} {
		if strings.Contains(rec.Body.String(), field) {
			t.Fatalf("friend collection contains %q", field)
		}
	}
	if entries := decode[[]collectionEntry](t, rec); len(entries) != 2 {
		t.Fatalf("got %d entries, want 2", len(entries))
	}
	filtered := decode[[]collectionEntry](
		t,
		f.http(http.MethodGet, collection+"?q=Pikachu&limit=1", nil, bob.access, 200),
	)
	if len(filtered) != 1 || filtered[0].Card.Data.Name != "Pikachu" || filtered[0].Quantity != 3 {
		t.Fatalf("unexpected filtered collection %+v", filtered)
	}
	f.http(http.MethodGet, collection+"?sort=price_desc", nil, bob.access, 422)

	missing := uuid.New().String()
	f.http(http.MethodGet, "/v1/users/"+missing, nil, bob.access, 404)
	f.http(http.MethodGet, "/v1/users/"+missing+"/collection", nil, bob.access, 404)

	f.http(http.MethodDelete, "/v1/friends/"+alice.id.String(), nil, bob.access, 204)
	f.http(http.MethodGet, collection, nil, bob.access, 403)
	f.http(http.MethodGet, collection, nil, "", 401)
}
