package integration

import (
	"bytes"
	"image"
	"image/jpeg"
	"image/png"
	"net/http"
	"net/http/httptest"
	"strings"
	"testing"

	identity "cardwise/backend/internal/identity/service"
)

func (f *fixture) uploadAvatar(access string, data []byte, want int) *httptest.ResponseRecorder {
	f.t.Helper()
	req := httptest.NewRequest(http.MethodPut, "/v1/users/me/avatar", bytes.NewReader(data)).
		WithContext(f.ctx)
	req.Header.Set("Content-Type", "image/png")
	req.Header.Set("Authorization", "Bearer "+access)
	rec := httptest.NewRecorder()
	f.router.ServeHTTP(rec, req)
	if rec.Code != want {
		f.t.Fatalf("upload avatar: got %d, want %d", rec.Code, want)
	}
	return rec
}

func TestAvatarUpload(t *testing.T) {
	f := setup(t)
	alice := f.member("alice")
	var pngImage, jpegImage bytes.Buffer
	if err := png.Encode(&pngImage, image.NewRGBA(image.Rect(0, 0, 8, 8))); err != nil {
		t.Fatal(err)
	}
	if err := jpeg.Encode(&jpegImage, image.NewRGBA(image.Rect(0, 0, 8, 8)), nil); err != nil {
		t.Fatal(err)
	}

	f.uploadAvatar(alice.access, []byte("not an image"), http.StatusUnsupportedMediaType)
	f.uploadAvatar(
		alice.access,
		make([]byte, identity.MaxAvatarBytes+1),
		http.StatusRequestEntityTooLarge,
	)

	first := decode[struct {
		AvatarURL string `json:"avatar_url"`
	}](t, f.uploadAvatar(alice.access, pngImage.Bytes(), 200))
	f.http(http.MethodGet, first.AvatarURL, nil, "", 200)
	old := f.files.keys()

	f.uploadAvatar(alice.access, jpegImage.Bytes(), 200)
	if keys := f.files.keys(); len(keys) != 1 || keys[0] == old[0] {
		t.Fatalf("old avatar was not replaced: %v", keys)
	}
	f.http(http.MethodGet, first.AvatarURL, nil, "", 404)
}

func TestAvatarInFriendsAndTrades(t *testing.T) {
	f := setup(t)
	cards := seedCollectionCards(f)
	alice := f.member("alice")
	bob := f.member("bob")
	var picture bytes.Buffer
	if err := png.Encode(&picture, image.NewRGBA(image.Rect(0, 0, 8, 8))); err != nil {
		t.Fatal(err)
	}
	avatar := decode[struct {
		AvatarURL string `json:"avatar_url"`
	}](t, f.uploadAvatar(alice.access, picture.Bytes(), 200)).AvatarURL
	shows := func(path string) {
		t.Helper()
		body := f.http(http.MethodGet, path, nil, bob.access, 200).Body.String()
		if !strings.Contains(body, `"avatarUrl":"`+avatar+`"`) {
			t.Fatalf("%s has no avatar: %s", path, body)
		}
	}

	shows("/v1/users/search?q=alice")
	request := f.sendRequest(alice, bob.id, 201)
	shows("/v1/friends/requests")
	f.http(http.MethodPost, "/v1/friends/requests/"+request.ID+"/accept", nil, bob.access, 200)
	shows("/v1/friends")

	f.addToCollection(alice.access, map[string]any{"variantId": cards["Pikachu"]}, 201)
	offer := decode[struct {
		ID string `json:"id"`
	}](t, f.http(http.MethodPost, "/v1/trades", map[string]any{
		"receiverId": bob.id,
		"give":       []tradeItem{{cards["Pikachu"], 1}},
	}, alice.access, 201))
	shows("/v1/trades?box=incoming")
	shows("/v1/trades/" + offer.ID)
}
