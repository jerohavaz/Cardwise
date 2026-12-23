package service

import (
	"context"
	"encoding/json"
	"errors"
	"fmt"
	"slices"
	"strings"
	"time"

	db "cardwise/backend/internal/database/generated"
	"cardwise/backend/internal/shared/card"

	"github.com/google/uuid"
	"github.com/jackc/pgx/v5"
)

const MaxQuantity = 9999

const (
	defaultSort  = "name"
	defaultLimit = 30
)

var sorts = []string{"name", "newest", "price_asc", "price_desc"}

var (
	ErrNotFound        = errors.New("collection entry not found")
	ErrVariantNotFound = errors.New("active card variant not found")
	ErrInvalidID       = errors.New("invalid UUID")
	ErrInvalidQuantity = errors.New("quantity must be 1-9999")
	ErrQuantityLimit   = errors.New("quantity must stay between 1 and 9999")
)

type Entry struct {
	ID        uuid.UUID
	Variant   card.Variant
	Quantity  int32
	CreatedAt time.Time
	UpdatedAt time.Time
	Card      card.Card
}

type Summary struct {
	TotalCards        int64      `json:"totalCards" minimum:"0" doc:"Sum of owned quantities"`
	UniqueCards       int64      `json:"uniqueCards" minimum:"0" doc:"Number of owned card variants"`
	TotalValueEur     float64    `json:"totalValueEur" minimum:"0" doc:"Sum of quantities times reliable Cardmarket trend prices in EUR; excludes unpriced cards, zero if none are priced"`
	CardsWithoutPrice int64      `json:"cardsWithoutPrice" minimum:"0" doc:"Sum of quantities without a reliable trend price"`
	PriceSource       string     `json:"priceSource" enum:"cardmarket" doc:"Market price provider used for valuation"`
	PriceUpdatedAt    *time.Time `json:"priceUpdatedAt" doc:"Latest known upstream update timestamp among counted prices; null if none is known"`
}

type ListParams struct {
	Query, CardType, Rarity, Variant, Sort string
	Limit, Offset                          int32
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
		Variant:    strings.ToLower(strings.TrimSpace(p.Variant)),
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

func (s *Service) Summary(ctx context.Context, userID uuid.UUID) (Summary, error) {
	var summary Summary
	if userID == uuid.Nil {
		return summary, ErrInvalidID
	}
	raw, err := s.q.GetInventorySummary(ctx, userID)
	if err != nil {
		return summary, err
	}
	err = json.Unmarshal(raw, &summary)
	return summary, err
}

func (s *Service) Filters(ctx context.Context, userID uuid.UUID) (card.Filters, error) {
	var filters card.Filters
	if userID == uuid.Nil {
		return filters, ErrInvalidID
	}
	raw, err := s.q.GetInventoryFilters(ctx, userID)
	if err != nil {
		return filters, err
	}
	err = json.Unmarshal(raw, &filters)
	return filters, err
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
	userID, variantID uuid.UUID,
	quantity int32,
) (entry Entry, created bool, err error) {
	if userID == uuid.Nil || variantID == uuid.Nil {
		return Entry{}, false, ErrInvalidID
	}
	if quantity == 0 {
		quantity = 1
	}
	if quantity < 1 || quantity > MaxQuantity {
		return Entry{}, false, ErrInvalidQuantity
	}
	row, err := s.q.AddInventoryEntry(ctx, db.AddInventoryEntryParams{
		UserID:    userID,
		VariantID: variantID,
		Quantity:  quantity,
	})
	if errors.Is(err, pgx.ErrNoRows) {
		active, err := s.q.ActiveCatalogVariantExists(ctx, variantID)
		if err != nil {
			return Entry{}, false, err
		}
		if !active {
			return Entry{}, false, ErrVariantNotFound
		}
		return Entry{}, false, ErrQuantityLimit
	}
	if err != nil {
		return Entry{}, false, err
	}
	entry, err = s.Get(ctx, userID, row.ID)
	return entry, row.Created, err
}

func (s *Service) SetQuantity(
	ctx context.Context,
	userID, id uuid.UUID,
	quantity int32,
) (Entry, error) {
	if userID == uuid.Nil || id == uuid.Nil {
		return Entry{}, ErrInvalidID
	}
	if quantity < 1 || quantity > MaxQuantity {
		return Entry{}, ErrInvalidQuantity
	}
	_, err := s.q.SetInventoryQuantity(ctx, db.SetInventoryQuantityParams{
		ID: id, UserID: userID, Quantity: quantity,
	})
	if errors.Is(err, pgx.ErrNoRows) {
		return Entry{}, ErrNotFound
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
	variant []byte,
	quantity int32,
	createdAt, updatedAt time.Time,
	rawCard []byte,
) (Entry, error) {
	entry := Entry{
		ID:        id,
		Quantity:  quantity,
		CreatedAt: createdAt,
		UpdatedAt: updatedAt,
	}
	if err := json.Unmarshal(variant, &entry.Variant); err != nil {
		return Entry{}, fmt.Errorf("decode owned variant: %w", err)
	}
	if err := json.Unmarshal(rawCard, &entry.Card); err != nil {
		return Entry{}, fmt.Errorf("decode catalog card: %w", err)
	}
	return entry, nil
}
