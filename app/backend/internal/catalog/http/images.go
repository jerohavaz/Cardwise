package cataloghttp

import (
	"context"
	"errors"
	"io"
	"net/http"
	"time"

	"cardwise/backend/internal/catalog/service"

	"github.com/go-chi/chi/v5"
	"github.com/google/uuid"
	"go.uber.org/zap"
)

func registerImages(r chi.Router, svc *service.Service, logger *zap.Logger) {
	r.Get("/v1/catalog/cards/{id}/image/{quality}", func(w http.ResponseWriter, r *http.Request) {
		serveAsset(w, r, func(ctx context.Context, id uuid.UUID) (io.ReadCloser, error) {
			return svc.Image(ctx, id, chi.URLParam(r, "quality"))
		}, logger)
	})
	r.Get("/v1/catalog/sets/{id}/logo", func(w http.ResponseWriter, r *http.Request) {
		serveAsset(w, r, svc.SetLogo, logger)
	})
}

func serveAsset(
	w http.ResponseWriter,
	r *http.Request,
	open func(context.Context, uuid.UUID) (io.ReadCloser, error),
	logger *zap.Logger,
) {
	id, err := uuid.Parse(chi.URLParam(r, "id"))
	if err != nil {
		http.Error(w, "invalid catalog UUID", http.StatusBadRequest)
		return
	}
	// Keep the context alive until streaming completes.
	ctx, cancel := context.WithTimeout(r.Context(), 45*time.Second)
	defer cancel()
	body, err := open(ctx, id)
	switch {
	case errors.Is(err, service.ErrNotFound):
		http.NotFound(w, r)
		return
	case errors.Is(err, service.ErrStorageUnavailable):
		logger.Warn("catalog image read failed", zap.Error(err))
		http.Error(w, "storage unavailable", http.StatusBadGateway)
		return
	case err != nil:
		logger.Error("catalog image lookup failed", zap.Error(err))
		http.Error(w, "internal server error", http.StatusInternalServerError)
		return
	}
	defer func() {
		if err := body.Close(); err != nil {
			logger.Debug("catalog image stream close failed", zap.Error(err))
		}
	}()
	w.Header().Set("Content-Type", "image/webp")
	w.Header().Set("X-Content-Type-Options", "nosniff")
	w.Header().Set("Cache-Control", "public, max-age=3600")
	if _, err := io.Copy(w, body); err != nil {
		logger.Debug("catalog image stream interrupted", zap.Error(err))
	}
}
