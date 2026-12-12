package inventoryhttp

import (
	"context"
	"errors"
	"net/http"
	"time"

	"cardwise/backend/internal/api/middleware"
	"cardwise/backend/internal/api/response"
	cataloghttp "cardwise/backend/internal/catalog/http"
	inventory "cardwise/backend/internal/inventory/service"

	"github.com/danielgtaylor/huma/v2"
	"github.com/google/uuid"
	"go.uber.org/zap"
)

const operationTimeout = 5 * time.Second

type entryBody struct {
	ID        string                   `json:"id" format:"uuid" doc:"Collection entry UUID"`
	Variant   string                   `json:"variant" enum:"normal,reverse,holo,firstEdition,wPromo"`
	Quantity  int32                    `json:"quantity" minimum:"1" maximum:"9999"`
	AddedAt   time.Time                `json:"addedAt"`
	UpdatedAt time.Time                `json:"updatedAt"`
	Card      cataloghttp.CardResponse `json:"card" doc:"Catalog card, including the latest available price"`
}

type listInput struct {
	Q        string `query:"q" maxLength:"120" doc:"Card name, set name or card number"`
	Limit    int32  `query:"limit" default:"30" minimum:"1" maximum:"100"`
	CardType string `query:"type" maxLength:"80"`
	Rarity   string `query:"rarity" maxLength:"120"`
	Sort     string `query:"sort" default:"name" enum:"name,newest,price_asc,price_desc"`
	Offset   int32  `query:"offset" default:"0" minimum:"0" maximum:"2147483647"`
}

type addInput struct {
	Body struct {
		CardID   string `json:"cardId" format:"uuid" doc:"Catalog card UUID"`
		Variant  string `json:"variant,omitempty" default:"normal" enum:"normal,reverse,holo,firstEdition,wPromo"`
		Quantity int32  `json:"quantity,omitempty" default:"1" minimum:"1" maximum:"9999"`
	}
}

type entryInput struct {
	ID string `path:"id" format:"uuid" doc:"Collection entry UUID"`
}

type changeInput struct {
	ID   string `path:"id" format:"uuid" doc:"Collection entry UUID"`
	Body struct {
		Delta int32 `json:"delta" enum:"-1,1" doc:"+1 or -1; decreasing below 1 is rejected, use DELETE instead"`
	}
}

type (
	listOutput  struct{ Body []entryBody }
	entryOutput struct{ Body entryBody }
	addOutput   struct {
		Status int
		Body   entryBody
	}
)

func Register(h huma.API, svc *inventory.Service, logger *zap.Logger) {
	huma.Register(h, middleware.RequireAuth(huma.Operation{
		OperationID: "list-collection",
		Method:      http.MethodGet,
		Path:        "/v1/collection",
		Summary:     "List the cards in the user's collection",
		Tags:        []string{"Collection"},
	}), func(ctx context.Context, in *listInput) (*listOutput, error) {
		userID, err := middleware.AuthenticatedUserID(ctx)
		if err != nil {
			return nil, err
		}
		ctx, cancel := context.WithTimeout(ctx, operationTimeout)
		defer cancel()
		entries, err := svc.List(ctx, userID, inventory.ListParams{
			Query: in.Q, CardType: in.CardType, Rarity: in.Rarity,
			Sort: in.Sort, Limit: in.Limit, Offset: in.Offset,
		})
		if err != nil {
			return nil, publicError(err, logger)
		}
		result := make([]entryBody, 0, len(entries))
		for _, entry := range entries {
			result = append(result, toEntryBody(entry))
		}
		return &listOutput{Body: result}, nil
	})

	huma.Register(h, middleware.RequireAuth(huma.Operation{
		OperationID:   "add-collection-card",
		Method:        http.MethodPost,
		Path:          "/v1/collection",
		DefaultStatus: http.StatusCreated,
		Summary:       "Add a card to the user's collection",
		Description: "Creates an entry (201). If the user already owns the card in this " +
			"variant, the existing entry's quantity is increased instead (200).",
		Tags:   []string{"Collection"},
		Errors: []int{400, 401, 404, 409, 422},
	}), func(ctx context.Context, in *addInput) (*addOutput, error) {
		userID, err := middleware.AuthenticatedUserID(ctx)
		if err != nil {
			return nil, err
		}
		cardID, err := parseID(in.Body.CardID)
		if err != nil {
			return nil, publicError(err, logger)
		}
		ctx, cancel := context.WithTimeout(ctx, operationTimeout)
		defer cancel()
		entry, created, err := svc.Add(ctx, userID, cardID, in.Body.Variant, in.Body.Quantity)
		if err != nil {
			return nil, publicError(err, logger)
		}
		status := http.StatusOK
		if created {
			status = http.StatusCreated
		}
		return &addOutput{Status: status, Body: toEntryBody(entry)}, nil
	})

	huma.Register(h, middleware.RequireAuth(huma.Operation{
		OperationID: "change-collection-quantity",
		Method:      http.MethodPatch,
		Path:        "/v1/collection/{id}",
		Summary:     "Increase or decrease the quantity of a collection entry by one",
		Description: "Returns 409 if the quantity would drop below 1 or exceed 9999. " +
			"An entry is never removed here; use DELETE after the user confirmed.",
		Tags:   []string{"Collection"},
		Errors: []int{400, 401, 404, 409, 422},
	}), func(ctx context.Context, in *changeInput) (*entryOutput, error) {
		userID, err := middleware.AuthenticatedUserID(ctx)
		if err != nil {
			return nil, err
		}
		id, err := parseID(in.ID)
		if err != nil {
			return nil, publicError(err, logger)
		}
		ctx, cancel := context.WithTimeout(ctx, operationTimeout)
		defer cancel()
		entry, err := svc.ChangeQuantity(ctx, userID, id, in.Body.Delta)
		if err != nil {
			return nil, publicError(err, logger)
		}
		return &entryOutput{Body: toEntryBody(entry)}, nil
	})

	huma.Register(h, middleware.RequireAuth(huma.Operation{
		OperationID:   "delete-collection-entry",
		Method:        http.MethodDelete,
		Path:          "/v1/collection/{id}",
		DefaultStatus: http.StatusNoContent,
		Summary:       "Remove an entry from the user's collection",
		Tags:          []string{"Collection"},
		Errors:        []int{400, 401, 404},
	}), func(ctx context.Context, in *entryInput) (*struct{}, error) {
		userID, err := middleware.AuthenticatedUserID(ctx)
		if err != nil {
			return nil, err
		}
		id, err := parseID(in.ID)
		if err != nil {
			return nil, publicError(err, logger)
		}
		ctx, cancel := context.WithTimeout(ctx, operationTimeout)
		defer cancel()
		if err := svc.Delete(ctx, userID, id); err != nil {
			return nil, publicError(err, logger)
		}
		return &struct{}{}, nil
	})
}

func toEntryBody(e inventory.Entry) entryBody {
	return entryBody{
		ID:        e.ID.String(),
		Variant:   e.Variant,
		Quantity:  e.Quantity,
		AddedAt:   e.CreatedAt,
		UpdatedAt: e.UpdatedAt,
		Card:      cataloghttp.CardOutput(e.Card),
	}
}

func parseID(raw string) (uuid.UUID, error) {
	id, err := uuid.Parse(raw)
	if err != nil || len(raw) != 36 || id == uuid.Nil {
		return uuid.Nil, inventory.ErrInvalidID
	}
	return id, nil
}

func publicError(err error, logger *zap.Logger) error {
	switch {
	case errors.Is(err, inventory.ErrInvalidID):
		return huma.Error400BadRequest("invalid ID")
	case errors.Is(err, inventory.ErrInvalidVariant),
		errors.Is(err, inventory.ErrInvalidQuantity),
		errors.Is(err, inventory.ErrInvalidDelta):
		return huma.Error400BadRequest(err.Error())
	case errors.Is(err, inventory.ErrNotFound):
		return huma.Error404NotFound("collection entry not found")
	case errors.Is(err, inventory.ErrCardNotFound):
		return huma.Error404NotFound("card not found")
	case errors.Is(err, inventory.ErrQuantityLimit):
		return huma.Error409Conflict("quantity must stay between 1 and 9999")
	default:
		return response.Error(err, logger)
	}
}
