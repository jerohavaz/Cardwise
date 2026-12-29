package integration

import (
	"net/http"
	"strings"
	"testing"
)

type meBody struct {
	DisplayName *string `json:"display_name"`
	Bio         *string `json:"bio"`
	TotalCards  int64   `json:"total_cards"`
	UniqueCards int64   `json:"unique_cards"`
	FriendCount int64   `json:"friend_count"`
}

func TestUpdateProfile(t *testing.T) {
	f := setup(t)
	alice := f.member("alice")
	bob := f.member("bob")
	patch := func(body map[string]any, want int) meBody {
		rec := f.http(http.MethodPatch, "/v1/users/me", body, alice.access, want)
		if want != http.StatusOK {
			return meBody{}
		}
		return decode[meBody](t, rec)
	}

	me := patch(map[string]any{"display_name": "  Alice  ", "bio": "Sammlerin"}, 200)
	if me.DisplayName == nil || *me.DisplayName != "Alice" || me.Bio == nil {
		t.Fatalf("unexpected profile %+v", me)
	}
	me = patch(map[string]any{"bio": " "}, 200)
	if me.Bio != nil || me.DisplayName == nil {
		t.Fatalf("bio was not removed %+v", me)
	}
	patch(map[string]any{"display_name": strings.Repeat("ä", 41)}, 400)
	patch(map[string]any{"bio": strings.Repeat("ö", 181)}, 400)
	patch(map[string]any{"display_name": "a\nb"}, 400)

	profile := f.http(http.MethodGet, "/v1/users/"+alice.id.String(), nil, bob.access, 200)
	if !strings.Contains(profile.Body.String(), `"displayName":"Alice"`) {
		t.Fatalf("unexpected profile %s", profile.Body.String())
	}
}

func TestProfileStats(t *testing.T) {
	f := setup(t)
	cards := seedCollectionCards(f)
	alice := f.member("alice")
	bob := f.member("bob")
	carol := f.member("carol")
	f.addToCollection(
		alice.access,
		map[string]any{"variantId": cards["Pikachu"], "quantity": 3},
		201,
	)
	f.addToCollection(alice.access, map[string]any{"variantId": cards["Glurak-ex"]}, 201)
	f.befriend(alice, bob)
	f.sendRequest(alice, carol.id, 201)

	me := decode[meBody](t, f.http(http.MethodGet, "/v1/users/me", nil, alice.access, 200))
	if me.TotalCards != 4 || me.UniqueCards != 2 || me.FriendCount != 1 {
		t.Fatalf("unexpected stats %+v", me)
	}
}
