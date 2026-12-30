package integration

import (
	"bytes"
	"image"
	"image/jpeg"
	"image/png"
	"net/http"
	"net/http/httptest"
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
