package identityhttp

import (
	"context"
	"errors"
	"io"
	"net/http"
	"time"

	"cardwise/backend/internal/api/middleware"
	identity "cardwise/backend/internal/identity/service"

	"github.com/danielgtaylor/huma/v2"
	"github.com/go-chi/chi/v5"
	"github.com/google/uuid"
	"go.uber.org/zap"
)

const (
	avatarTimeout       = 30 * time.Second
	avatarUploadTimeout = 30 * time.Second
)

type uploadAvatarInput struct {
	RawBody []byte `contentType:"image/jpeg"`
}

func registerAvatar(h huma.API, r chi.Router, svc *identity.Service, logger *zap.Logger) {
	huma.Register(h, middleware.RequireAuth(huma.Operation{
		OperationID:     "upload-avatar",
		Method:          http.MethodPut,
		Path:            "/v1/users/me/avatar",
		Summary:         "Upload or replace the profile picture",
		Description:     "Send the JPEG or PNG file as the request body, at most 2 MB.",
		Tags:            []string{"Users"},
		DefaultStatus:   200,
		MaxBodyBytes:    identity.MaxAvatarBytes + 1,
		BodyReadTimeout: avatarUploadTimeout,
		RequestBody: &huma.RequestBody{
			Required: true,
			Content: map[string]*huma.MediaType{
				"image/jpeg": {Schema: &huma.Schema{Type: "string", Format: "binary"}},
				"image/png":  {Schema: &huma.Schema{Type: "string", Format: "binary"}},
			},
		},
		Errors: []int{400, 401, 403, 404, 408, 413, 415, 500, 503, 504},
	}), func(ctx context.Context, in *uploadAvatarInput) (*getMeOutput, error) {
		userID, err := middleware.AuthenticatedUserID(ctx)
		if err != nil {
			return nil, err
		}
		ctx, cancel := context.WithTimeout(ctx, avatarTimeout)
		defer cancel()
		user, err := svc.SetAvatar(ctx, userID, in.RawBody)
		if err != nil {
			return nil, publicError(err, logger)
		}
		return meOutput(ctx, svc, user, logger)
	})

	huma.Register(h, middleware.RequireAuth(huma.Operation{
		OperationID:   "delete-avatar",
		Method:        http.MethodDelete,
		Path:          "/v1/users/me/avatar",
		Summary:       "Remove the profile picture",
		Tags:          []string{"Users"},
		DefaultStatus: http.StatusNoContent,
		Errors:        []int{401, 403, 404, 408, 500, 503, 504},
	}), func(ctx context.Context, in *emptyInput) (*struct{}, error) {
		userID, err := middleware.AuthenticatedUserID(ctx)
		if err != nil {
			return nil, err
		}
		ctx, cancel := context.WithTimeout(ctx, operationTimeout)
		defer cancel()
		if err := svc.DeleteAvatar(ctx, userID); err != nil {
			return nil, publicError(err, logger)
		}
		return nil, nil
	})

	r.Get("/v1/users/{id}/avatar/{file}", func(w http.ResponseWriter, r *http.Request) {
		id, err := uuid.Parse(chi.URLParam(r, "id"))
		if err != nil {
			http.NotFound(w, r)
			return
		}
		ctx, cancel := context.WithTimeout(r.Context(), avatarTimeout)
		defer cancel()
		body, contentType, err := svc.Avatar(ctx, id, chi.URLParam(r, "file"))
		switch {
		case errors.Is(err, identity.ErrNotFound):
			http.NotFound(w, r)
			return
		case errors.Is(err, identity.ErrStorageUnavailable):
			logger.Warn("avatar read failed", zap.Error(err))
			http.Error(w, "storage unavailable", http.StatusBadGateway)
			return
		case err != nil:
			logger.Error("avatar lookup failed", zap.Error(err))
			http.Error(w, "internal server error", http.StatusInternalServerError)
			return
		}
		defer func() {
			if err := body.Close(); err != nil {
				logger.Debug("avatar stream close failed", zap.Error(err))
			}
		}()
		w.Header().Set("Content-Type", contentType)
		w.Header().Set("X-Content-Type-Options", "nosniff")
		w.Header().Set("Cache-Control", "public, max-age=31536000, immutable")
		if _, err := io.Copy(w, body); err != nil {
			logger.Debug("avatar stream interrupted", zap.Error(err))
		}
	})
}
