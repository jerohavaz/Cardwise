package service

import (
	"context"
	"encoding/json"
	"errors"
	"fmt"
	"slices"
	"strings"
	"time"

	catalog "cardwise/backend/internal/catalog/service"
	db "cardwise/backend/internal/database/generated"

	"github.com/google/uuid"
	"github.com/jackc/pgx/v5"
)

const MaxQuantity = 9999

const (
	defaultVariant = "normal"
	defaultSort    = "name"
	defaultLimit   = 30
)

var Variants = []string{"normal", "reverse", "holo", "firstEdition", "wPromo"}

var sorts = []string{"name", "newest", "price_asc", "price_desc"}

var (
	ErrNotFound        = errors.New("collection entry not found")
	ErrCardNotFound    = errors.New("card not found")
	ErrInvalidID       = errors.New("invalid UUID")
	ErrInvalidVariant  = errors.New("invalid card variant")
	ErrInvalidQuantity = errors.New("quantity must be 1-9999")
	ErrInvalidDelta    = errors.New("delta must be -1 or 1")
	ErrQuantityLimit   = errors.New("quantity must stay between 1 and 9999")
)

type Entry struct {
	ID        uuid.UUID
	Variant   string
	Quantity  int32
	CreatedAt time.Time
	UpdatedAt time.Time
	Card      catalog.Card
}

type ListParams struct {
	Query, CardType, Rarity, Sort string
	Limit, Offset                 int32
}

type Service struct{ q *db.Queries }

func New(q *db.Queries) *Service { return &Service{q: q} }

func (s *Service) List(ctx context.Context, userID uuid.UUID, p ListParams) ([]Entry, error) {
	if userID == uuid.Nil {
		return nil, ErrInvalidID
	}
	if !slices.Contains(sorts, p.Sort) {
		p.Sort = defaultSort
	}
	if p.Limit <= 0 {
		p.Limit = defaultLimit
	}
	rows, err := s.q.ListInventoryEntries(ctx, db.ListInventoryEntriesParams{
		UserID:     userID,
		Search:     strings.TrimSpace(p.Query),
		CardType:   p.CardType,
		Rarity:     p.Rarity,
		Sort:       p.Sort,
		PageLimit:  p.Limit,
		PageOffset: max(p.Offset, 0),
	})
	if err != nil {
		return nil, err
	}
	entries := make([]Entry, 0, len(rows))
	for _, row := range rows {
		entry, err := newEntry(
			row.ID, row.Variant, row.Quantity, row.CreatedAt, row.UpdatedAt, row.Card,
		)
		if err != nil {
			return nil, err
		}
		entries = append(entries, entry)
	}
	return entries, nil
}

func (s *Service) Get(ctx context.Context, userID, id uuid.UUID) (Entry, error) {
	if userID == uuid.Nil || id == uuid.Nil {
		return Entry{}, ErrInvalidID
	}
	row, err := s.q.GetInventoryEntry(ctx, db.GetInventoryEntryParams{ID: id, UserID: userID})
	if errors.Is(err, pgx.ErrNoRows) {
		return Entry{}, ErrNotFound
	}
	if err != nil {
		return Entry{}, err
	}
	return newEntry(row.ID, row.Variant, row.Quantity, row.CreatedAt, row.UpdatedAt, row.Card)
}

func (s *Service) Add(
	ctx context.Context,
	userID, cardID uuid.UUID,
	variant string,
	quantity int32,
) (entry Entry, created bool, err error) {
	if userID == uuid.Nil || cardID == uuid.Nil {
		return Entry{}, false, ErrInvalidID
	}
	if variant == "" {
		variant = defaultVariant
	}
	if quantity == 0 {
		quantity = 1
	}
	if !slices.Contains(Variants, variant) {
		return Entry{}, false, ErrInvalidVariant
	}
	if quantity < 1 || quantity > MaxQuantity {
		return Entry{}, false, ErrInvalidQuantity
	}
	row, err := s.q.AddInventoryEntry(ctx, db.AddInventoryEntryParams{
		UserID:   userID,
		CardID:   cardID,
		Variant:  variant,
		Quantity: quantity,
	})
	if errors.Is(err, pgx.ErrNoRows) {
		active, err := s.q.ActiveCatalogCardExists(ctx, cardID)
		if err != nil {
			return Entry{}, false, err
		}
		if !active {
			return Entry{}, false, ErrCardNotFound
		}
		return Entry{}, false, ErrQuantityLimit
	}
	if err != nil {
		return Entry{}, false, err
	}
	entry, err = s.Get(ctx, userID, row.ID)
	return entry, row.Created, err
}

func (s *Service) ChangeQuantity(
	ctx context.Context,
	userID, id uuid.UUID,
	delta int32,
) (Entry, error) {
	if userID == uuid.Nil || id == uuid.Nil {
		return Entry{}, ErrInvalidID
	}
	if delta != -1 && delta != 1 {
		return Entry{}, ErrInvalidDelta
	}
	_, err := s.q.ChangeInventoryQuantity(ctx, db.ChangeInventoryQuantityParams{
		ID: id, UserID: userID, Delta: delta,
	})
	if errors.Is(err, pgx.ErrNoRows) {
		exists, err := s.q.InventoryEntryExists(ctx, db.InventoryEntryExistsParams{
			ID: id, UserID: userID,
		})
		if err != nil {
			return Entry{}, err
		}
		if !exists {
			return Entry{}, ErrNotFound
		}
		return Entry{}, ErrQuantityLimit
	}
	if err != nil {
		return Entry{}, err
	}
	return s.Get(ctx, userID, id)
}

func (s *Service) Delete(ctx context.Context, userID, id uuid.UUID) error {
	if userID == uuid.Nil || id == uuid.Nil {
		return ErrInvalidID
	}
	n, err := s.q.DeleteInventoryEntry(ctx, db.DeleteInventoryEntryParams{ID: id, UserID: userID})
	if err != nil {
		return err
	}
	if n == 0 {
		return ErrNotFound
	}
	return nil
}

func newEntry(
	id uuid.UUID,
	variant string,
	quantity int32,
	createdAt, updatedAt time.Time,
	card []byte,
) (Entry, error) {
	entry := Entry{
		ID:        id,
		Variant:   variant,
		Quantity:  quantity,
		CreatedAt: createdAt,
		UpdatedAt: updatedAt,
	}
	if err := json.Unmarshal(card, &entry.Card); err != nil {
		return Entry{}, fmt.Errorf("decode catalog card: %w", err)
	}
	return entry, nil
}
