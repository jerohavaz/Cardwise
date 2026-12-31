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

	BoxIncoming = "incoming"
	BoxSent     = "sent"
	BoxDone     = "done"

	defaultListLimit = 20
	maxListLimit     = 50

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
	ErrInvalidBox    = errors.New("box must be incoming, sent or done")
	ErrNotReceiver   = errors.New("only the receiver can answer this trade offer")
	ErrNotSender     = errors.New("only the sender can cancel this trade offer")
	ErrNotPending    = errors.New("trade offer is no longer pending")
	ErrOfferedGone   = errors.New("the sender no longer owns enough copies of the offered cards")
	ErrRequestedGone = errors.New("you no longer own enough copies of the requested cards")
	ErrCardsMissing  = errors.New("not enough copies to move")
	ErrQuantityLimit = errors.New("a collection entry would exceed 9999 copies")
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
	SenderID        uuid.UUID
	ReceiverID      uuid.UUID
	Message         *string
	CounteredFromID *uuid.UUID
	Give            []ItemInput
	Get             []ItemInput
}

type OfferHead struct {
	ID         uuid.UUID
	SenderID   uuid.UUID
	ReceiverID uuid.UUID
	Status     string
}

type OfferItem struct {
	Side      string
	VariantID uuid.UUID
	Quantity  int32
}

type InventoryKey struct {
	UserID    uuid.UUID
	VariantID uuid.UUID
}

type Participant struct {
	ID        uuid.UUID
	Username  string
	AvatarKey *string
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
	CounterOfferID  *uuid.UUID
	History         []HistoryEntry
	Give            []Item
	Get             []Item
	CreatedAt       time.Time
	UpdatedAt       time.Time
}

type HistoryEntry struct {
	ID        uuid.UUID
	SenderID  uuid.UUID
	Status    string
	CreatedAt time.Time
	UpdatedAt time.Time
}

type Thumbnail struct {
	Card     card.Card
	Quantity int32
}

type OfferSummary struct {
	ID        uuid.UUID
	SenderID  uuid.UUID
	Other     Participant
	Status    string
	Give      []Thumbnail
	Get       []Thumbnail
	CreatedAt time.Time
	UpdatedAt time.Time
}

type ListParams struct {
	Box           string
	Limit, Offset int32
}

type Counts struct {
	Incoming int64 `json:"incoming" minimum:"0" doc:"Open offers waiting for the authenticated user"`
	Sent     int64 `json:"sent" minimum:"0" doc:"Open offers sent by the authenticated user"`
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
	ListOffers(ctx context.Context, userID uuid.UUID, p ListParams) ([]OfferSummary, error)
	CountOpen(ctx context.Context, userID uuid.UUID) (Counts, error)
	LockOffer(ctx context.Context, id uuid.UUID) (OfferHead, error)
	SetStatus(ctx context.Context, id uuid.UUID, status string) error
	OfferItems(ctx context.Context, id uuid.UUID) ([]OfferItem, error)
	LockInventory(ctx context.Context, keys []InventoryKey) error
	TakeCards(ctx context.Context, userID, variantID uuid.UUID, quantity int32) error
	AddCards(ctx context.Context, userID, variantID uuid.UUID, quantity int32) error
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
	var offer Offer
	err = s.store.WithinTx(ctx, func(r Repository) error {
		id, err := createOffer(ctx, r, NewOffer{
			SenderID:   senderID,
			ReceiverID: p.ReceiverID,
			Message:    message,
			Give:       p.Give,
			Get:        p.Get,
		})
		if err != nil {
			return err
		}
		offer, err = r.Offer(ctx, id)
		return err
	})
	if err != nil {
		return Offer{}, err
	}
	return offer, nil
}

func (s *Service) Accept(ctx context.Context, userID, id uuid.UUID) (Offer, error) {
	var offer Offer
	err := s.store.WithinTx(ctx, func(r Repository) error {
		head, err := lockPending(ctx, r, userID, id)
		if err != nil {
			return err
		}
		if head.ReceiverID != userID {
			return ErrNotReceiver
		}
		friends, err := r.AreFriends(ctx, head.SenderID, head.ReceiverID)
		if err != nil {
			return err
		}
		if !friends {
			return ErrNotFriends
		}
		items, err := r.OfferItems(ctx, id)
		if err != nil {
			return err
		}
		if err := moveCards(ctx, r, head, items); err != nil {
			return err
		}
		if err := r.SetStatus(ctx, id, StatusAccepted); err != nil {
			return err
		}
		offer, err = r.Offer(ctx, id)
		return err
	})
	if err != nil {
		return Offer{}, err
	}
	return offer, nil
}

func (s *Service) Decline(ctx context.Context, userID, id uuid.UUID) (Offer, error) {
	return s.close(ctx, userID, id, StatusDeclined)
}

func (s *Service) Cancel(ctx context.Context, userID, id uuid.UUID) (Offer, error) {
	return s.close(ctx, userID, id, StatusCancelled)
}

func (s *Service) Counter(
	ctx context.Context,
	userID, id uuid.UUID,
	p CreateParams,
) (Offer, error) {
	if err := validateItems(p.Give, p.Get); err != nil {
		return Offer{}, err
	}
	message, err := normalizeMessage(p.Message)
	if err != nil {
		return Offer{}, err
	}
	var offer Offer
	err = s.store.WithinTx(ctx, func(r Repository) error {
		head, err := lockPending(ctx, r, userID, id)
		if err != nil {
			return err
		}
		if head.ReceiverID != userID {
			return ErrNotReceiver
		}
		if err := r.SetStatus(ctx, id, StatusCountered); err != nil {
			return err
		}
		counterID, err := createOffer(ctx, r, NewOffer{
			SenderID:        head.ReceiverID,
			ReceiverID:      head.SenderID,
			Message:         message,
			CounteredFromID: &head.ID,
			Give:            p.Give,
			Get:             p.Get,
		})
		if err != nil {
			return err
		}
		offer, err = r.Offer(ctx, counterID)
		return err
	})
	if err != nil {
		return Offer{}, err
	}
	return offer, nil
}

func (s *Service) close(ctx context.Context, userID, id uuid.UUID, status string) (Offer, error) {
	var offer Offer
	err := s.store.WithinTx(ctx, func(r Repository) error {
		head, err := lockPending(ctx, r, userID, id)
		if err != nil {
			return err
		}
		if status == StatusCancelled && head.SenderID != userID {
			return ErrNotSender
		}
		if status == StatusDeclined && head.ReceiverID != userID {
			return ErrNotReceiver
		}
		if err := r.SetStatus(ctx, id, status); err != nil {
			return err
		}
		offer, err = r.Offer(ctx, id)
		return err
	})
	if err != nil {
		return Offer{}, err
	}
	return offer, nil
}

func createOffer(ctx context.Context, r Repository, offer NewOffer) (uuid.UUID, error) {
	if _, err := r.Participant(ctx, offer.ReceiverID); err != nil {
		return uuid.Nil, err
	}
	friends, err := r.AreFriends(ctx, offer.SenderID, offer.ReceiverID)
	if err != nil {
		return uuid.Nil, err
	}
	if !friends {
		return uuid.Nil, ErrNotFriends
	}
	if err := requireOwned(ctx, r, offer.SenderID, offer.Give, ErrSenderMissingCards); err != nil {
		return uuid.Nil, err
	}
	if err := requireOwned(
		ctx,
		r,
		offer.ReceiverID,
		offer.Get,
		ErrReceiverMissingCards,
	); err != nil {
		return uuid.Nil, err
	}
	return r.CreateOffer(ctx, offer)
}

func lockPending(ctx context.Context, r Repository, userID, id uuid.UUID) (OfferHead, error) {
	if userID == uuid.Nil || id == uuid.Nil {
		return OfferHead{}, ErrInvalidID
	}
	head, err := r.LockOffer(ctx, id)
	if err != nil {
		return OfferHead{}, err
	}
	if head.SenderID != userID && head.ReceiverID != userID {
		return OfferHead{}, ErrOfferNotFound
	}
	if head.Status != StatusPending {
		return OfferHead{}, ErrNotPending
	}
	return head, nil
}

func moveCards(ctx context.Context, r Repository, head OfferHead, items []OfferItem) error {
	type move struct {
		from, to uuid.UUID
		item     ItemInput
	}
	moves := make([]move, 0, len(items))
	keys := make([]InventoryKey, 0, 2*len(items))
	var offered, requested []ItemInput
	for _, item := range items {
		m := move{from: head.SenderID, to: head.ReceiverID}
		if item.Side == SideGet {
			m = move{from: head.ReceiverID, to: head.SenderID}
		}
		m.item = ItemInput{VariantID: item.VariantID, Quantity: item.Quantity}
		if item.Side == SideGet {
			requested = append(requested, m.item)
		} else {
			offered = append(offered, m.item)
		}
		moves = append(moves, m)
		keys = append(keys,
			InventoryKey{UserID: m.from, VariantID: item.VariantID},
			InventoryKey{UserID: m.to, VariantID: item.VariantID},
		)
	}
	if err := r.LockInventory(ctx, keys); err != nil {
		return err
	}
	if err := requireOwned(ctx, r, head.SenderID, offered, ErrOfferedGone); err != nil {
		return err
	}
	if err := requireOwned(ctx, r, head.ReceiverID, requested, ErrRequestedGone); err != nil {
		return err
	}
	for _, m := range moves {
		if err := r.TakeCards(ctx, m.from, m.item.VariantID, m.item.Quantity); err != nil {
			return err
		}
	}
	for _, m := range moves {
		if err := r.AddCards(ctx, m.to, m.item.VariantID, m.item.Quantity); err != nil {
			return err
		}
	}
	return nil
}

func (s *Service) Get(ctx context.Context, viewerID, id uuid.UUID) (Offer, error) {
	if viewerID == uuid.Nil || id == uuid.Nil {
		return Offer{}, ErrInvalidID
	}
	offer, err := s.store.Repository().Offer(ctx, id)
	if err != nil {
		return Offer{}, err
	}
	if offer.Sender.ID != viewerID && offer.Receiver.ID != viewerID {
		return Offer{}, ErrOfferNotFound
	}
	return offer, nil
}

func (s *Service) List(
	ctx context.Context,
	userID uuid.UUID,
	p ListParams,
) ([]OfferSummary, error) {
	if userID == uuid.Nil {
		return nil, ErrInvalidID
	}
	if p.Box != BoxIncoming && p.Box != BoxSent && p.Box != BoxDone {
		return nil, ErrInvalidBox
	}
	if p.Limit <= 0 {
		p.Limit = defaultListLimit
	}
	p.Limit = min(p.Limit, maxListLimit)
	p.Offset = max(p.Offset, 0)
	return s.store.Repository().ListOffers(ctx, userID, p)
}

func (s *Service) Counts(ctx context.Context, userID uuid.UUID) (Counts, error) {
	if userID == uuid.Nil {
		return Counts{}, ErrInvalidID
	}
	return s.store.Repository().CountOpen(ctx, userID)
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
