package api

import (
	"net/http"

	mw "cardwise/backend/internal/api/middleware"
	cataloghttp "cardwise/backend/internal/catalog/http"
	catalogservice "cardwise/backend/internal/catalog/service"
	identityhttp "cardwise/backend/internal/identity/http"
	identityservice "cardwise/backend/internal/identity/service"
	inventoryhttp "cardwise/backend/internal/inventory/http"
	inventoryservice "cardwise/backend/internal/inventory/service"
	socialhttp "cardwise/backend/internal/social/http"
	socialservice "cardwise/backend/internal/social/service"
	"cardwise/backend/internal/token"
	tradinghttp "cardwise/backend/internal/trading/http"
	tradingservice "cardwise/backend/internal/trading/service"

	"github.com/danielgtaylor/huma/v2"
	"github.com/danielgtaylor/huma/v2/adapters/humachi"
	"github.com/go-chi/chi/v5"
	"go.uber.org/zap"
)

func Router(
	identityService *identityservice.Service,
	verifier *token.Verifier,
	logger *zap.Logger,
	catalogService *catalogservice.Service,
	inventoryService *inventoryservice.Service,
	socialService *socialservice.Service,
	tradingService *tradingservice.Service,
	docsEnabled bool,
) http.Handler {
	r := chi.NewRouter()

	r.Use(mw.RequestLogger(logger))
	r.Use(mw.Recover(logger))

	// Protect all routes except the explicit public allowlist.
	r.Use(mw.Authenticate(verifier, docsEnabled))

	r.Get("/healthz", health)

	cfg := huma.DefaultConfig("Cardwise API", "0.1.0")
	cfg.Info.Description = "Cardwise authenticated REST API"
	if !docsEnabled {
		cfg.DocsPath = ""
		cfg.OpenAPIPath = ""
		cfg.SchemasPath = ""
	}

	cfg.Components.SecuritySchemes = map[string]*huma.SecurityScheme{
		"BearerAuth": {
			Type:         "http",
			Scheme:       "bearer",
			BearerFormat: "JWT",
			Description:  "Enter your access token obtained from /v1/auth/verify",
		},
	}

	h := humachi.New(r, cfg)

	identityhttp.Register(h, r, identityService, logger)
	cataloghttp.Register(h, r, catalogService, logger)
	inventoryhttp.Register(h, inventoryService, logger)
	socialhttp.Register(h, socialService, logger)
	tradinghttp.Register(h, tradingService, logger)

	return r
}
