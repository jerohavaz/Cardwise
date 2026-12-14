package cataloghttp

import (
	"context"
	"net/http"

	"cardwise/backend/internal/api/middleware"
	"cardwise/backend/internal/catalog/service"

	"github.com/danielgtaylor/huma/v2"
	"github.com/google/uuid"
	"go.uber.org/zap"
)

type priceHistoryInput struct {
	ID        string `path:"id" format:"uuid"`
	VariantID string `query:"variantId" format:"uuid"`
	Provider  string `query:"provider" default:"cardmarket" enum:"cardmarket"`
	Limit     int32  `query:"limit" default:"100" minimum:"1" maximum:"365"`
	Offset    int32  `query:"offset" default:"0" minimum:"0" maximum:"2147483647"`
}
type priceHistoryOutput struct{ Body []service.PriceSnapshot }

func registerPrices(h huma.API, svc *service.Service, logger *zap.Logger) {
	huma.Register(h, middleware.RequireAuth(huma.Operation{
		OperationID: "get-catalog-price-history",
		Method:      http.MethodGet,
		Path:        "/v1/catalog/cards/{id}/prices",
		Summary:     "Get stored marketplace price history",
		Tags:        []string{"Catalog"},
	}), func(ctx context.Context, in *priceHistoryInput) (*priceHistoryOutput, error) {
		id, err := uuid.Parse(in.ID)
		if err != nil {
			return nil, huma.Error400BadRequest("invalid card UUID")
		}
		ctx, cancel := context.WithTimeout(ctx, operationTimeout)
		defer cancel()
		var variantID *uuid.UUID
		if in.VariantID != "" {
			parsed, err := uuid.Parse(in.VariantID)
			if err != nil {
				return nil, huma.Error400BadRequest("invalid variant UUID")
			}
			variantID = &parsed
		}
		prices, err := svc.PriceHistory(ctx, id, variantID, in.Provider, in.Limit, in.Offset)
		if err != nil {
			return nil, publicError(err, logger)
		}
		return &priceHistoryOutput{Body: prices}, nil
	})
}
