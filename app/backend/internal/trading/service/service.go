package service

import (
	"context"
	"errors"
	"strings"
	"time"
	"unicode/utf8"

	"cardwise/backend/internal/shared/card"

	"github.com/google/uuid"
)

const (
	StatusPending   = "pending"
	StatusAccepted  = "accepted"
	StatusDeclined  = "declined"
	StatusCancelled = "cancelled"
	StatusCountered = "countered"

	SideGive = "give"
	SideGet  = "get"

	MaxQuantity      = 9999
	MaxItemsPerSide  = 50
	MaxMessageLength = 500
)

var (
	ErrInvalidID            = errors.New("invalid UUID")
	ErrSelfTrade            = errors.New("cannot send a trade offer to yourself")
	ErrNoItems              = errors.New("a trade offer needs at least one card")
	ErrTooManyItems         = errors.New("too many cards on one side")
	ErrInvalidQuantity      = errors.New("quantity must be 1-9999")
	ErrDuplicateItem        = errors.New("a card variant appears twice on the same side")
	ErrMessageTooLong       = errors.New("message must be at most 500 characters")
	ErrUserNotFound         = errors.New("user not found")
	ErrNotFriends           = errors.New("trade offers are only possible between friends")
	ErrSenderMissingCards   = errors.New("you do not own enough copies of the cards you give")
	ErrReceiverMissingCards = errors.New(
		"your friend does not own enough copies of the requested cards",
	)
	ErrOfferNotFound = errors.New("trade offer not found")
)

type ItemInput struct {
	VariantID uuid.UUID
	Quantity  int32
}

type CreateParams struct {
	ReceiverID uuid.UUID
	Give       []ItemInput
	Get        []ItemInput
	Message    string
}

type NewOffer struct {
	SenderID   uuid.UUID
	ReceiverID uuid.UUID
	Message    *string
	Give       []ItemInput
	Get        []ItemInput
}

type Participant struct {
	ID       uuid.UUID
	Username string
}

type Item struct {
	Variant  card.Variant
	Card     card.Card
	Quantity int32
}

type Offer struct {
	ID              uuid.UUID
	Sender          Participant
	Receiver        Participant
	Status          string
	Message         *string
	CounteredFromID *uuid.UUID
	Give            []Item
	Get             []Item
	CreatedAt       time.Time
	UpdatedAt       time.Time
}

type Repository interface {
	Participant(ctx context.Context, id uuid.UUID) (Participant, error)
	AreFriends(ctx context.Context, a, b uuid.UUID) (bool, error)
	OwnedQuantities(
		ctx context.Context,
		userID uuid.UUID,
		variantIDs []uuid.UUID,
	) (map[uuid.UUID]int32, error)
	CreateOffer(ctx context.Context, offer NewOffer) (uuid.UUID, error)
	Offer(ctx context.Context, id uuid.UUID) (Offer, error)
}

type Store interface {
	Repository() Repository
	WithinTx(ctx context.Context, fn func(Repository) error) error
}

type Service struct{ store Store }

func New(store Store) *Service { return &Service{store: store} }

func (s *Service) Create(ctx context.Context, senderID uuid.UUID, p CreateParams) (Offer, error) {
	if senderID == uuid.Nil || p.ReceiverID == uuid.Nil {
		return Offer{}, ErrInvalidID
	}
	if senderID == p.ReceiverID {
		return Offer{}, ErrSelfTrade
	}
	if err := validateItems(p.Give, p.Get); err != nil {
		return Offer{}, err
	}
	message, err := normalizeMessage(p.Message)
	if err != nil {
		return Offer{}, err
	}
	var id uuid.UUID
	err = s.store.WithinTx(ctx, func(r Repository) error {
		if _, err := r.Participant(ctx, p.ReceiverID); err != nil {
			return err
		}
		friends, err := r.AreFriends(ctx, senderID, p.ReceiverID)
		if err != nil {
			return err
		}
		if !friends {
			return ErrNotFriends
		}
		if err := requireOwned(ctx, r, senderID, p.Give, ErrSenderMissingCards); err != nil {
			return err
		}
		if err := requireOwned(ctx, r, p.ReceiverID, p.Get, ErrReceiverMissingCards); err != nil {
			return err
		}
		id, err = r.CreateOffer(ctx, NewOffer{
			SenderID:   senderID,
			ReceiverID: p.ReceiverID,
			Message:    message,
			Give:       p.Give,
			Get:        p.Get,
		})
		return err
	})
	if err != nil {
		return Offer{}, err
	}
	return s.store.Repository().Offer(ctx, id)
}

func validateItems(give, get []ItemInput) error {
	if len(give)+len(get) == 0 {
		return ErrNoItems
	}
	for _, side := range [][]ItemInput{give, get} {
		if len(side) > MaxItemsPerSide {
			return ErrTooManyItems
		}
		seen := make(map[uuid.UUID]bool, len(side))
		for _, item := range side {
			if item.VariantID == uuid.Nil {
				return ErrInvalidID
			}
			if item.Quantity < 1 || item.Quantity > MaxQuantity {
				return ErrInvalidQuantity
			}
			if seen[item.VariantID] {
				return ErrDuplicateItem
			}
			seen[item.VariantID] = true
		}
	}
	return nil
}

func normalizeMessage(raw string) (*string, error) {
	message := strings.TrimSpace(raw)
	if message == "" {
		return nil, nil
	}
	if utf8.RuneCountInString(message) > MaxMessageLength {
		return nil, ErrMessageTooLong
	}
	return &message, nil
}

func requireOwned(
	ctx context.Context,
	r Repository,
	userID uuid.UUID,
	items []ItemInput,
	missing error,
) error {
	if len(items) == 0 {
		return nil
	}
	ids := make([]uuid.UUID, 0, len(items))
	for _, item := range items {
		ids = append(ids, item.VariantID)
	}
	owned, err := r.OwnedQuantities(ctx, userID, ids)
	if err != nil {
		return err
	}
	for _, item := range items {
		if owned[item.VariantID] < item.Quantity {
			return missing
		}
	}
	return nil
}
