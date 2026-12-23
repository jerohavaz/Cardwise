package cataloghttp

import (
	"time"

	"cardwise/backend/internal/catalog/service"

	"github.com/danielgtaylor/huma/v2"
	"github.com/go-chi/chi/v5"
	"go.uber.org/zap"
)

const operationTimeout = 5 * time.Second

func Register(h huma.API, r chi.Router, svc *service.Service, logger *zap.Logger) {
	registerCards(h, svc, logger)
	registerFilters(h, svc, logger)
	registerPrices(h, svc, logger)
	registerImages(r, svc, logger)
}
