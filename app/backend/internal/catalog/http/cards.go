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

type searchInput struct {
	Q        string `query:"q" maxLength:"120"`
	Locale   string `query:"locale" default:"de" maxLength:"20"`
	Limit    int32  `query:"limit" default:"30" minimum:"1" maximum:"100"`
	CardType string `query:"type" maxLength:"80"`
	Rarity   string `query:"rarity" maxLength:"120"`
	Sort     string `query:"sort" default:"name" enum:"name,newest,price_asc,price_desc"`
	Offset   int32  `query:"offset" default:"0" minimum:"0" maximum:"2147483647"`
}
type getInput struct {
	ID string `path:"id" format:"uuid"`
}
type CardResponse struct {
	ID        string              `json:"id" format:"uuid"`
	Locale    string              `json:"locale"`
	Data      service.CardData    `json:"data"`
	Prices    service.CardPricing `json:"pricing"`
	ImageLow  *string             `json:"imageLow"`
	ImageHigh *string             `json:"imageHigh"`
}
type (
	searchOutput struct{ Body []CardResponse }
	getOutput    struct{ Body CardResponse }
)

func CardOutput(c service.Card) CardResponse {
	result := CardResponse{ID: c.ID.String(), Locale: c.Locale, Data: c.Data, Prices: c.Prices}
	result.Data.Set = setOutput(result.Data.Set)
	if c.ImageLow != nil {
		v := "/v1/catalog/cards/" + result.ID + "/image/low"
		result.ImageLow = &v
	}
	if c.ImageHigh != nil {
		v := "/v1/catalog/cards/" + result.ID + "/image/high"
		result.ImageHigh = &v
	}
	return result
}

func setOutput(set service.CatalogSet) service.CatalogSet {
	if set.Logo != nil && *set.Logo != "" && set.UUID != "" {
		url := "/v1/catalog/sets/" + set.UUID + "/logo"
		set.Logo = &url
	} else {
		set.Logo = nil
	}
	return set
}

func registerCards(h huma.API, svc *service.Service, logger *zap.Logger) {
	huma.Register(h, middleware.RequireAuth(huma.Operation{
		OperationID: "search-catalog",
		Method:      http.MethodGet,
		Path:        "/v1/catalog/cards",
		Summary:     "Search cards by card name, set name, or card number",
		Tags:        []string{"Catalog"},
	}), func(ctx context.Context, in *searchInput) (*searchOutput, error) {
		ctx, cancel := context.WithTimeout(ctx, operationTimeout)
		defer cancel()
		cards, err := svc.SearchCards(ctx, service.SearchParams{
			Locale: in.Locale, Query: in.Q, CardType: in.CardType,
			Rarity: in.Rarity, Sort: in.Sort, Limit: in.Limit, Offset: in.Offset,
		})
		if err != nil {
			return nil, publicError(err, logger)
		}
		result := make([]CardResponse, 0, len(cards))
		for _, card := range cards {
			result = append(result, CardOutput(card))
		}
		return &searchOutput{Body: result}, nil
	})
	huma.Register(h, middleware.RequireAuth(huma.Operation{
		OperationID: "get-catalog-card",
		Method:      http.MethodGet,
		Path:        "/v1/catalog/cards/{id}",
		Summary:     "Get a card by UUID",
		Tags:        []string{"Catalog"},
	}), func(ctx context.Context, in *getInput) (*getOutput, error) {
		id, err := uuid.Parse(in.ID)
		if err != nil {
			return nil, huma.Error400BadRequest("invalid card UUID")
		}
		ctx, cancel := context.WithTimeout(ctx, operationTimeout)
		defer cancel()
		card, err := svc.GetCard(ctx, id)
		if err != nil {
			return nil, publicError(err, logger)
		}
		return &getOutput{Body: CardOutput(card)}, nil
	})
}
