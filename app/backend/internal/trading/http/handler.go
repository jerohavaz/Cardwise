package tradinghttp

import (
	"context"
	"errors"
	"net/http"
	"time"

	"cardwise/backend/internal/api/middleware"
	"cardwise/backend/internal/api/response"
	"cardwise/backend/internal/shared/avatar"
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
	ID        string  `json:"id" format:"uuid" doc:"User UUID"`
	Username  string  `json:"username"`
	AvatarURL *string `json:"avatarUrl" nullable:"true" doc:"Relative URL of the profile picture; null if there is none"`
}

type TradeItem struct {
	Variant  card.PricelessVariant `json:"variant"`
	Quantity int32                 `json:"quantity" minimum:"1" maximum:"9999"`
	Card     card.PricelessCard    `json:"card"`
}

type TradeOffer struct {
	ID              string              `json:"id" format:"uuid" doc:"Trade offer UUID"`
	Status          string              `json:"status" enum:"pending,accepted,declined,cancelled,countered"`
	Direction       string              `json:"direction" enum:"incoming,outgoing" doc:"Seen from the authenticated user"`
	Sender          TradeUser           `json:"sender"`
	Receiver        TradeUser           `json:"receiver"`
	Message         *string             `json:"message" doc:"null if no message was added"`
	CounteredFromID *string             `json:"counteredFromId" format:"uuid" doc:"Offer this one answers; null if it is not a counter offer"`
	CounterOfferID  *string             `json:"counterOfferId" format:"uuid" doc:"Offer that answered this one; null if it was not countered"`
	History         []TradeHistoryEntry `json:"history" doc:"Earlier offers this one counters, oldest first"`
	Give            []TradeItem         `json:"give" doc:"Cards the sender gives"`
	Get             []TradeItem         `json:"get" doc:"Cards the receiver gives"`
	CreatedAt       time.Time           `json:"createdAt"`
	UpdatedAt       time.Time           `json:"updatedAt"`
}

type TradeHistoryEntry struct {
	ID        string    `json:"id" format:"uuid" doc:"Earlier trade offer UUID"`
	Status    string    `json:"status" enum:"pending,accepted,declined,cancelled,countered"`
	Direction string    `json:"direction" enum:"incoming,outgoing" doc:"Seen from the authenticated user"`
	CreatedAt time.Time `json:"createdAt"`
	UpdatedAt time.Time `json:"updatedAt"`
}

type TradeThumbnail struct {
	CardID   string  `json:"cardId" format:"uuid"`
	Name     string  `json:"name"`
	ImageLow *string `json:"imageLow"`
	Quantity int32   `json:"quantity" minimum:"1" maximum:"9999"`
}

type TradeOfferSummary struct {
	ID        string           `json:"id" format:"uuid" doc:"Trade offer UUID"`
	Status    string           `json:"status" enum:"pending,accepted,declined,cancelled,countered"`
	Direction string           `json:"direction" enum:"incoming,outgoing" doc:"Seen from the authenticated user"`
	User      TradeUser        `json:"user" doc:"The other user"`
	Give      []TradeThumbnail `json:"give" doc:"Cards the sender gives"`
	Get       []TradeThumbnail `json:"get" doc:"Cards the receiver gives"`
	CreatedAt time.Time        `json:"createdAt"`
	UpdatedAt time.Time        `json:"updatedAt"`
}

type listInput struct {
	Box    string `query:"box" required:"true" enum:"incoming,sent,done" doc:"incoming and sent: open offers; done: accepted, declined, cancelled or countered"`
	Limit  int32  `query:"limit" default:"20" minimum:"1" maximum:"50"`
	Offset int32  `query:"offset" default:"0" minimum:"0" maximum:"2147483647"`
}

type offerInput struct {
	ID string `path:"id" format:"uuid" doc:"Trade offer UUID"`
}

type counterInput struct {
	ID   string `path:"id" format:"uuid" doc:"Trade offer UUID to counter"`
	Body struct {
		Give    []TradeItemInput `json:"give,omitempty" maxItems:"50" doc:"Cards the counter offer's sender gives"`
		Get     []TradeItemInput `json:"get,omitempty" maxItems:"50" doc:"Cards the counter offer's sender wants"`
		Message string           `json:"message,omitempty" maxLength:"500" doc:"Optional note"`
	}
}

type (
	createOutput struct{ Body TradeOffer }
	offerOutput  struct{ Body TradeOffer }
	listOutput   struct{ Body []TradeOfferSummary }
	countsOutput struct{ Body trading.Counts }
)

func Register(h huma.API, svc *trading.Service, logger *zap.Logger) {
	registerAnswers(h, svc, logger)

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

	huma.Register(h, middleware.RequireAuth(huma.Operation{
		OperationID: "list-trade-offers",
		Method:      http.MethodGet,
		Path:        "/v1/trades",
		Summary:     "List the authenticated user's trade offers",
		Description: "incoming and sent are ordered by creation, newest first; done by last change.",
		Tags:        []string{"Trades"},
		Errors:      []int{400, 401, 422},
	}), func(ctx context.Context, in *listInput) (*listOutput, error) {
		userID, err := middleware.AuthenticatedUserID(ctx)
		if err != nil {
			return nil, err
		}
		ctx, cancel := context.WithTimeout(ctx, operationTimeout)
		defer cancel()
		offers, err := svc.List(ctx, userID, trading.ListParams{
			Box: in.Box, Limit: in.Limit, Offset: in.Offset,
		})
		if err != nil {
			return nil, publicError(err, logger)
		}
		result := make([]TradeOfferSummary, 0, len(offers))
		for _, o := range offers {
			result = append(result, TradeOfferSummary{
				ID:        o.ID.String(),
				Status:    o.Status,
				Direction: direction(o.SenderID, userID),
				User:      toUser(o.Other),
				Give:      toThumbnails(o.Give),
				Get:       toThumbnails(o.Get),
				CreatedAt: o.CreatedAt,
				UpdatedAt: o.UpdatedAt,
			})
		}
		return &listOutput{Body: result}, nil
	})

	huma.Register(h, middleware.RequireAuth(huma.Operation{
		OperationID: "get-trade-offer-counts",
		Method:      http.MethodGet,
		Path:        "/v1/trades/counts",
		Summary:     "Count the authenticated user's open trade offers",
		Tags:        []string{"Trades"},
		Errors:      []int{401},
	}), func(ctx context.Context, in *struct{}) (*countsOutput, error) {
		userID, err := middleware.AuthenticatedUserID(ctx)
		if err != nil {
			return nil, err
		}
		ctx, cancel := context.WithTimeout(ctx, operationTimeout)
		defer cancel()
		counts, err := svc.Counts(ctx, userID)
		if err != nil {
			return nil, publicError(err, logger)
		}
		return &countsOutput{Body: counts}, nil
	})

	huma.Register(h, middleware.RequireAuth(huma.Operation{
		OperationID: "get-trade-offer",
		Method:      http.MethodGet,
		Path:        "/v1/trades/{id}",
		Summary:     "Get a trade offer",
		Description: "Only the sender and the receiver can read an offer; others get 404.",
		Tags:        []string{"Trades"},
		Errors:      []int{400, 401, 404, 422},
	}), func(ctx context.Context, in *offerInput) (*offerOutput, error) {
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
		offer, err := svc.Get(ctx, userID, id)
		if err != nil {
			return nil, publicError(err, logger)
		}
		return &offerOutput{Body: toOffer(offer, userID)}, nil
	})
}

func registerAnswers(h huma.API, svc *trading.Service, logger *zap.Logger) {
	answers := []struct {
		id, verb, summary, description string
		run                            func(context.Context, uuid.UUID, uuid.UUID) (trading.Offer, error)
	}{
		{
			"accept-trade-offer", "accept", "Accept a pending trade offer",
			"Receiver only. Runs in one transaction: checks that both users are still friends " +
				"and still own enough copies, then moves the cards. Nothing changes if a check fails.",
			svc.Accept,
		},
		{
			"decline-trade-offer", "decline", "Decline a pending trade offer",
			"Receiver only. The offer stays in the history.",
			svc.Decline,
		},
		{
			"cancel-trade-offer", "cancel", "Cancel a pending trade offer",
			"Sender only. The offer stays in the history.",
			svc.Cancel,
		},
	}
	for _, a := range answers {
		huma.Register(h, middleware.RequireAuth(huma.Operation{
			OperationID: a.id,
			Method:      http.MethodPost,
			Path:        "/v1/trades/{id}/" + a.verb,
			Summary:     a.summary,
			Description: a.description,
			Tags:        []string{"Trades"},
			Errors:      []int{400, 401, 403, 404, 409, 422},
		}), func(ctx context.Context, in *offerInput) (*offerOutput, error) {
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
			offer, err := a.run(ctx, userID, id)
			if err != nil {
				return nil, publicError(err, logger)
			}
			return &offerOutput{Body: toOffer(offer, userID)}, nil
		})
	}

	huma.Register(h, middleware.RequireAuth(huma.Operation{
		OperationID:   "counter-trade-offer",
		Method:        http.MethodPost,
		Path:          "/v1/trades/{id}/counter",
		DefaultStatus: http.StatusCreated,
		Summary:       "Answer a pending trade offer with a counter offer",
		Description: "Receiver only. Marks the old offer as countered and creates a new pending " +
			"offer with switched roles. The same rules as for a new offer apply.",
		Tags:   []string{"Trades"},
		Errors: []int{400, 401, 403, 404, 409, 422},
	}), func(ctx context.Context, in *counterInput) (*createOutput, error) {
		userID, err := middleware.AuthenticatedUserID(ctx)
		if err != nil {
			return nil, err
		}
		id, err := parseID(in.ID)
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
		offer, err := svc.Counter(ctx, userID, id, trading.CreateParams{
			Give:    give,
			Get:     get,
			Message: in.Body.Message,
		})
		if err != nil {
			return nil, publicError(err, logger)
		}
		return &createOutput{Body: toOffer(offer, userID)}, nil
	})
}

func direction(senderID, viewerID uuid.UUID) string {
	if senderID == viewerID {
		return "outgoing"
	}
	return "incoming"
}

func toThumbnails(items []trading.Thumbnail) []TradeThumbnail {
	result := make([]TradeThumbnail, 0, len(items))
	for _, item := range items {
		output := card.CardOutput(item.Card)
		result = append(result, TradeThumbnail{
			CardID:   output.ID,
			Name:     output.Data.Name,
			ImageLow: output.ImageLow,
			Quantity: item.Quantity,
		})
	}
	return result
}

func toUser(p trading.Participant) TradeUser {
	return TradeUser{
		ID:        p.ID.String(),
		Username:  p.Username,
		AvatarURL: avatar.URL(p.ID, p.AvatarKey),
	}
}

func toOffer(o trading.Offer, viewerID uuid.UUID) TradeOffer {
	result := TradeOffer{
		ID:        o.ID.String(),
		Status:    o.Status,
		Direction: direction(o.Sender.ID, viewerID),
		Sender:    toUser(o.Sender),
		Receiver:  toUser(o.Receiver),
		Message:   o.Message,
		History:   []TradeHistoryEntry{},
		Give:      toItems(o.Give),
		Get:       toItems(o.Get),
		CreatedAt: o.CreatedAt,
		UpdatedAt: o.UpdatedAt,
	}
	if o.CounteredFromID != nil {
		id := o.CounteredFromID.String()
		result.CounteredFromID = &id
	}
	if o.CounterOfferID != nil {
		id := o.CounterOfferID.String()
		result.CounterOfferID = &id
	}
	for _, entry := range o.History {
		result.History = append(result.History, TradeHistoryEntry{
			ID:        entry.ID.String(),
			Status:    entry.Status,
			Direction: direction(entry.SenderID, viewerID),
			CreatedAt: entry.CreatedAt,
			UpdatedAt: entry.UpdatedAt,
		})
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
	case errors.Is(err, trading.ErrInvalidBox),
		errors.Is(err, trading.ErrSelfTrade),
		errors.Is(err, trading.ErrNoItems),
		errors.Is(err, trading.ErrTooManyItems),
		errors.Is(err, trading.ErrInvalidQuantity),
		errors.Is(err, trading.ErrDuplicateItem),
		errors.Is(err, trading.ErrMessageTooLong):
		return huma.Error400BadRequest(err.Error())
	case errors.Is(err, trading.ErrNotFriends),
		errors.Is(err, trading.ErrNotReceiver),
		errors.Is(err, trading.ErrNotSender):
		return huma.Error403Forbidden(err.Error())
	case errors.Is(err, trading.ErrUserNotFound), errors.Is(err, trading.ErrOfferNotFound):
		return huma.Error404NotFound(err.Error())
	case errors.Is(err, trading.ErrSenderMissingCards),
		errors.Is(err, trading.ErrReceiverMissingCards),
		errors.Is(err, trading.ErrNotPending),
		errors.Is(err, trading.ErrOfferedGone),
		errors.Is(err, trading.ErrRequestedGone),
		errors.Is(err, trading.ErrCardsMissing),
		errors.Is(err, trading.ErrQuantityLimit):
		return huma.Error409Conflict(err.Error())
	default:
		return response.Error(err, logger)
	}
}
