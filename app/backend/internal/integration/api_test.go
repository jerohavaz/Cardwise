package integration

import (
	"encoding/json"
	"net/http"
	"net/http/httptest"
	"testing"

	identity "cardwise/backend/internal/identity/service"
)

func TestAuthenticationHTTP(t *testing.T) {
	f := setup(t)
	f.http(http.MethodGet, "/v1/users/me", nil, "", 401)
	f.http(http.MethodGet, "/v1/users/me", nil, "invalid", 401)
	f.http(http.MethodGet, "/healthz", nil, "", 200)
	for _, path := range []string{"/docs", "/openapi.json", "/openapi.yaml"} {
		f.http(http.MethodGet, path, nil, "", 200)
	}
	spec := decode[struct {
		Paths map[string]json.RawMessage `json:"paths"`
	}](t, f.http(http.MethodGet, "/openapi.json", nil, "", 200))
	for _, path := range []string{
		"/v1/auth/challenge",
		"/v1/auth/verify",
		"/v1/auth/refresh",
		"/v1/auth/logout",
		"/v1/auth/logout-all",
		"/v1/users/me",
		"/v1/users/me/username",
		"/v1/users/me/email-change",
		"/v1/users/me/email-change/authorize",
		"/v1/users/me/email-change/confirm",
	} {
		if _, ok := spec.Paths[path]; !ok {
			t.Errorf("missing path %s", path)
		}
	}
	for _, path := range []string{
		"/v1/auth/login",
		"/v1/auth/register",
		"/v1/examples",
		"/v1/examples/{id}",
	} {
		if _, ok := spec.Paths[path]; ok {
			t.Errorf("obsolete route %s", path)
		}
	}
	u, r := f.signIn(testEmail)
	other, _ := f.signIn("other@example.com")
	for _, access := range []string{"", r.AccessToken} {
		req := httptest.NewRequest(http.MethodGet, "/v1/users/me", nil)
		req.Header.Set("X-User-Id", other.ID.String())
		if access != "" {
			req.Header.Set("Authorization", "Bearer "+access)
		}
		rec := httptest.NewRecorder()
		f.router.ServeHTTP(rec, req)
		if access == "" {
			if rec.Code != 401 {
				t.Fatal("forged identity accepted")
			}
			continue
		}
		if rec.Code != 200 || decode[struct {
			ID string `json:"user_id"`
		}](t, rec).ID != u.ID.String() {
			t.Fatal("client header overrode verified identity")
		}
	}
	for _, path := range []string{
		"/v1/auth/logout-all",
		"/v1/users/me/username",
		"/v1/users/me/email-change",
		"/v1/users/me/email-change/authorize",
		"/v1/users/me/email-change/confirm",
	} {
		f.http(http.MethodPost, path, nil, "", 401)
	}
}

func TestExampleRoutesRemoved(t *testing.T) {
	f := setup(t)
	_, r := f.signIn(testEmail)
	before := f.count("SELECT count(*) FROM examples")

	f.http(
		http.MethodPost,
		"/v1/examples",
		map[string]string{"name": "Pikachu"},
		r.AccessToken,
		404,
	)
	f.http(
		http.MethodGet,
		"/v1/examples/123e4567-e89b-12d3-a456-426614174000",
		nil,
		r.AccessToken,
		404,
	)

	if after := f.count("SELECT count(*) FROM examples"); after != before {
		t.Fatal("removed example route modified the database")
	}
}

type userResponse struct {
	Email      string  `json:"email"`
	Username   *string `json:"username"`
	Onboarding bool    `json:"onboarding_required"`
}

func TestUserHTTP(t *testing.T) {
	f := setup(t)
	_, r := f.signIn(testEmail)
	u := decode[userResponse](t, f.http(http.MethodGet, "/v1/users/me", nil, r.AccessToken, 200))
	if u.Username != nil || !u.Onboarding || u.Email != testEmail {
		t.Fatal("incorrect initial profile")
	}
	f.http(
		http.MethodPost,
		"/v1/users/me/username",
		map[string]string{"username": "integration_user"},
		r.AccessToken,
		200,
	)
	f.http(
		http.MethodPost,
		"/v1/users/me/username",
		map[string]string{"username": "another"},
		r.AccessToken,
		409,
	)
	u = decode[userResponse](t, f.http(http.MethodGet, "/v1/users/me", nil, r.AccessToken, 200))
	if u.Onboarding || u.Username == nil || *u.Username != "integration_user" {
		t.Fatal("onboarding not updated")
	}
	other, _ := f.signIn("other@example.com")
	_, err := f.svc.ClaimUsername(f.ctx, other.ID, "INTEGRATION_USER")
	requireError(t, err, identity.ErrUsernameTaken)
}
