package middleware

import (
	"context"
	"net/http"
	"strings"

	"cardwise/backend/internal/token"

	"github.com/danielgtaylor/huma/v2"
	"github.com/google/uuid"
)

type contextKey struct{}

func UserID(ctx context.Context) (uuid.UUID, bool) {
	id, ok := ctx.Value(contextKey{}).(uuid.UUID)
	return id, ok && id != uuid.Nil
}

func Authenticate(verifier *token.Verifier, docsEnabled bool) func(http.Handler) http.Handler {
	return func(next http.Handler) http.Handler {
		return http.HandlerFunc(func(
			w http.ResponseWriter,
			r *http.Request,
		) {
			if strings.HasPrefix(r.URL.Path, "/v1/auth/") ||
				strings.HasPrefix(r.URL.Path, "/v1/users/me") {
				w.Header().Set("Cache-Control", "no-store")
			}
			if isDocumentationPath(r.URL.Path) {
				if !docsEnabled {
					http.NotFound(w, r)
					return
				}
				if r.Method == http.MethodGet || r.Method == http.MethodHead {
					next.ServeHTTP(w, r)
					return
				}
			}
			if isPublic(r) {
				next.ServeHTTP(w, r)
				return
			}

			parts := strings.Fields(
				r.Header.Get("Authorization"),
			)

			if len(parts) != 2 ||
				!strings.EqualFold(parts[0], "Bearer") {
				http.Error(
					w, "unauthorized", http.StatusUnauthorized,
				)
				return
			}

			userID, err := verifier.Verify(parts[1])
			if err != nil {
				http.Error(
					w, "unauthorized", http.StatusUnauthorized,
				)
				return
			}

			ctx := context.WithValue(
				r.Context(),
				contextKey{},
				userID,
			)

			next.ServeHTTP(w, r.WithContext(ctx))
		})
	}
}

// isDocumentationPath matches only Huma's documentation and schema routes.
func isDocumentationPath(path string) bool {
	switch path {
	case "/docs", "/schemas", "/openapi.json", "/openapi.yaml",
		"/openapi-3.0.json", "/openapi-3.0.yaml":
		return true
	}
	return strings.HasPrefix(path, "/docs/") || strings.HasPrefix(path, "/schemas/")
}

func isPublic(r *http.Request) bool {
	path := r.URL.Path

	if r.Method == http.MethodGet {
		switch path {
		case "/healthz":
			return true
		}

		// Allow public catalog set logos and card images.
		if strings.HasPrefix(path, "/v1/catalog/sets/") {
			parts := strings.Split(strings.TrimPrefix(path, "/v1/catalog/sets/"), "/")
			if len(parts) == 2 && parts[1] == "logo" {
				if _, err := uuid.Parse(parts[0]); err == nil {
					return true
				}
			}
		}

		if strings.HasPrefix(path, "/v1/users/") {
			parts := strings.Split(strings.TrimPrefix(path, "/v1/users/"), "/")
			if len(parts) == 3 && parts[1] == "avatar" && parts[2] != "" {
				if _, err := uuid.Parse(parts[0]); err == nil {
					return true
				}
			}
		}

		const prefix = "/v1/catalog/cards/"

		if strings.HasPrefix(path, prefix) {
			parts := strings.Split(strings.TrimPrefix(path, prefix), "/")

			if len(parts) == 3 &&
				parts[1] == "image" &&
				(parts[2] == "low" || parts[2] == "high") {
				if _, err := uuid.Parse(parts[0]); err == nil {
					return true
				}
			}
		}
	}

	if r.Method == http.MethodPost {
		switch path {
		case "/v1/auth/challenge",
			"/v1/auth/verify",
			"/v1/auth/refresh",
			"/v1/auth/logout":
			return true
		}
	}

	return false
}

func RequireAuth(op huma.Operation) huma.Operation {
	op.Security = []map[string][]string{{"BearerAuth": {}}}
	return op
}

func AuthenticatedUserID(ctx context.Context) (uuid.UUID, error) {
	id, ok := UserID(ctx)
	if !ok {
		return uuid.Nil, huma.Error401Unauthorized("unauthorized")
	}
	return id, nil
}
