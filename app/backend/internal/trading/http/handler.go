package tradinghttp

import (
	"context"
	"errors"
	"net/http"
	"time"

	"cardwise/backend/internal/api/middleware"
	"cardwise/backend/internal/api/response"
	"cardwise/backend/internal/shared/card"
	trading "cardwise/backend/internal/trading/service"

	"github.com/danielgtaylor/huma/v2"
	"github.com/google/uuid"
	"go.uber.org/zap"
)

const operationTimeout = 5 * time.Second

type TradeItemInput struct {
	VariantID string `json:"variantId" format:"uuid" doc:"Catalog printing UUID"`
	Quantity  int32  `json:"quantity" minimum:"1" maximum:"9999"`
}

type createInput struct {
	Body struct {
		ReceiverID string           `json:"receiverId" format:"uuid" doc:"UUID of the friend who receives the offer"`
		Give       []TradeItemInput `json:"give,omitempty" maxItems:"50" doc:"Cards the sender gives"`
		Get        []TradeItemInput `json:"get,omitempty" maxItems:"50" doc:"Cards the sender wants from the receiver"`
		Message    string           `json:"message,omitempty" maxLength:"500" doc:"Optional note for the receiver"`
	}
}

type TradeUser struct {
	ID       string `json:"id" format:"uuid" doc:"User UUID"`
	Username string `json:"username"`
}

type TradeItem struct {
	Variant  card.PricelessVariant `json:"variant"`
	Quantity int32                 `json:"quantity" minimum:"1" maximum:"9999"`
	Card     card.PricelessCard    `json:"card"`
}

type TradeOffer struct {
	ID              string      `json:"id" format:"uuid" doc:"Trade offer UUID"`
	Status          string      `json:"status" enum:"pending,accepted,declined,cancelled,countered"`
	Direction       string      `json:"direction" enum:"incoming,outgoing" doc:"Seen from the authenticated user"`
	Sender          TradeUser   `json:"sender"`
	Receiver        TradeUser   `json:"receiver"`
	Message         *string     `json:"message" doc:"null if no message was added"`
	CounteredFromID *string     `json:"counteredFromId" format:"uuid" doc:"Offer this one answers; null if it is not a counter offer"`
	Give            []TradeItem `json:"give" doc:"Cards the sender gives"`
	Get             []TradeItem `json:"get" doc:"Cards the receiver gives"`
	CreatedAt       time.Time   `json:"createdAt"`
	UpdatedAt       time.Time   `json:"updatedAt"`
}

type createOutput struct{ Body TradeOffer }

func Register(h huma.API, svc *trading.Service, logger *zap.Logger) {
	huma.Register(h, middleware.RequireAuth(huma.Operation{
		OperationID:   "create-trade-offer",
		Method:        http.MethodPost,
		Path:          "/v1/trades",
		DefaultStatus: http.StatusCreated,
		Summary:       "Send a trade offer to a friend",
		Description: "Only possible between confirmed friends. Needs at least one card. " +
			"The sender must own the cards they give and the receiver the cards they should give. " +
			"Cards are not reserved and are checked again on accept.",
		Tags:   []string{"Trades"},
		Errors: []int{400, 401, 403, 404, 409, 422},
	}), func(ctx context.Context, in *createInput) (*createOutput, error) {
		userID, err := middleware.AuthenticatedUserID(ctx)
		if err != nil {
			return nil, err
		}
		receiverID, err := parseID(in.Body.ReceiverID)
		if err != nil {
			return nil, publicError(err, logger)
		}
		give, err := parseItems(in.Body.Give)
		if err != nil {
			return nil, publicError(err, logger)
		}
		get, err := parseItems(in.Body.Get)
		if err != nil {
			return nil, publicError(err, logger)
		}
		ctx, cancel := context.WithTimeout(ctx, operationTimeout)
		defer cancel()
		offer, err := svc.Create(ctx, userID, trading.CreateParams{
			ReceiverID: receiverID,
			Give:       give,
			Get:        get,
			Message:    in.Body.Message,
		})
		if err != nil {
			return nil, publicError(err, logger)
		}
		return &createOutput{Body: toOffer(offer, userID)}, nil
	})
}

func toOffer(o trading.Offer, viewerID uuid.UUID) TradeOffer {
	direction := "incoming"
	if o.Sender.ID == viewerID {
		direction = "outgoing"
	}
	result := TradeOffer{
		ID:        o.ID.String(),
		Status:    o.Status,
		Direction: direction,
		Sender:    TradeUser{ID: o.Sender.ID.String(), Username: o.Sender.Username},
		Receiver:  TradeUser{ID: o.Receiver.ID.String(), Username: o.Receiver.Username},
		Message:   o.Message,
		Give:      toItems(o.Give),
		Get:       toItems(o.Get),
		CreatedAt: o.CreatedAt,
		UpdatedAt: o.UpdatedAt,
	}
	if o.CounteredFromID != nil {
		id := o.CounteredFromID.String()
		result.CounteredFromID = &id
	}
	return result
}

func toItems(items []trading.Item) []TradeItem {
	result := make([]TradeItem, 0, len(items))
	for _, item := range items {
		result = append(result, TradeItem{
			Variant:  card.PricelessVariantOutput(item.Variant),
			Quantity: item.Quantity,
			Card:     card.PricelessCardOutput(item.Card),
		})
	}
	return result
}

func parseItems(items []TradeItemInput) ([]trading.ItemInput, error) {
	result := make([]trading.ItemInput, 0, len(items))
	for _, item := range items {
		id, err := parseID(item.VariantID)
		if err != nil {
			return nil, err
		}
		result = append(result, trading.ItemInput{VariantID: id, Quantity: item.Quantity})
	}
	return result, nil
}

func parseID(raw string) (uuid.UUID, error) {
	id, err := uuid.Parse(raw)
	if err != nil || len(raw) != 36 || id == uuid.Nil {
		return uuid.Nil, trading.ErrInvalidID
	}
	return id, nil
}

func publicError(err error, logger *zap.Logger) error {
	switch {
	case errors.Is(err, trading.ErrInvalidID):
		return huma.Error400BadRequest("invalid ID")
	case errors.Is(err, trading.ErrSelfTrade),
		errors.Is(err, trading.ErrNoItems),
		errors.Is(err, trading.ErrTooManyItems),
		errors.Is(err, trading.ErrInvalidQuantity),
		errors.Is(err, trading.ErrDuplicateItem),
		errors.Is(err, trading.ErrMessageTooLong):
		return huma.Error400BadRequest(err.Error())
	case errors.Is(err, trading.ErrNotFriends):
		return huma.Error403Forbidden(err.Error())
	case errors.Is(err, trading.ErrUserNotFound), errors.Is(err, trading.ErrOfferNotFound):
		return huma.Error404NotFound(err.Error())
	case errors.Is(err, trading.ErrSenderMissingCards),
		errors.Is(err, trading.ErrReceiverMissingCards):
		return huma.Error409Conflict(err.Error())
	default:
		return response.Error(err, logger)
	}
}
