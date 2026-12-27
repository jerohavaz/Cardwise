package store

import (
	"context"
	"encoding/json"
	"errors"
	"fmt"

	"cardwise/backend/internal/database"
	db "cardwise/backend/internal/database/generated"
	"cardwise/backend/internal/trading/service"

	"github.com/google/uuid"
	"github.com/jackc/pgx/v5"
	"github.com/jackc/pgx/v5/pgxpool"
)

type Store struct{ pool *pgxpool.Pool }

func New(pool *pgxpool.Pool) *Store { return &Store{pool: pool} }

func (s *Store) Repository() service.Repository { return &repository{q: db.New(s.pool)} }

func (s *Store) WithinTx(ctx context.Context, fn func(service.Repository) error) error {
	return database.WithinTx(ctx, s.pool, func(tx pgx.Tx) error {
		return fn(&repository{q: db.New(tx)})
	})
}

type repository struct{ q *db.Queries }

func (r *repository) Participant(ctx context.Context, id uuid.UUID) (service.Participant, error) {
	row, err := r.q.GetTradeParticipant(ctx, id)
	if errors.Is(err, pgx.ErrNoRows) {
		return service.Participant{}, service.ErrUserNotFound
	}
	if err != nil {
		return service.Participant{}, err
	}
	return service.Participant{ID: row.ID, Username: deref(row.Username)}, nil
}

func (r *repository) AreFriends(ctx context.Context, a, b uuid.UUID) (bool, error) {
	return r.q.TradePartnersAreFriends(ctx, db.TradePartnersAreFriendsParams{A: a, B: b})
}

func (r *repository) OwnedQuantities(
	ctx context.Context,
	userID uuid.UUID,
	variantIDs []uuid.UUID,
) (map[uuid.UUID]int32, error) {
	rows, err := r.q.GetOwnedQuantities(ctx, db.GetOwnedQuantitiesParams{
		UserID:     userID,
		VariantIds: variantIDs,
	})
	if err != nil {
		return nil, err
	}
	owned := make(map[uuid.UUID]int32, len(rows))
	for _, row := range rows {
		owned[row.VariantID] = row.Quantity
	}
	return owned, nil
}

func (r *repository) CreateOffer(ctx context.Context, offer service.NewOffer) (uuid.UUID, error) {
	id, err := r.q.InsertTradeOffer(ctx, db.InsertTradeOfferParams{
		SenderID:   offer.SenderID,
		ReceiverID: offer.ReceiverID,
		Message:    offer.Message,
	})
	if err != nil {
		return uuid.Nil, err
	}
	sides := []struct {
		name  string
		items []service.ItemInput
	}{
		{service.SideGive, offer.Give},
		{service.SideGet, offer.Get},
	}
	for _, side := range sides {
		for _, item := range side.items {
			if err := r.q.InsertTradeOfferItem(ctx, db.InsertTradeOfferItemParams{
				OfferID:   id,
				VariantID: item.VariantID,
				Side:      side.name,
				Quantity:  item.Quantity,
			}); err != nil {
				return uuid.Nil, err
			}
		}
	}
	return id, nil
}

func (r *repository) Offer(ctx context.Context, id uuid.UUID) (service.Offer, error) {
	row, err := r.q.GetTradeOffer(ctx, id)
	if errors.Is(err, pgx.ErrNoRows) {
		return service.Offer{}, service.ErrOfferNotFound
	}
	if err != nil {
		return service.Offer{}, err
	}
	offer := service.Offer{
		ID:     row.ID,
		Sender: service.Participant{ID: row.SenderID, Username: deref(row.SenderUsername)},
		Receiver: service.Participant{
			ID:       row.ReceiverID,
			Username: deref(row.ReceiverUsername),
		},
		Status:          row.Status,
		Message:         row.Message,
		CounteredFromID: row.CounteredFromID,
		Give:            []service.Item{},
		Get:             []service.Item{},
		CreatedAt:       row.CreatedAt,
		UpdatedAt:       row.UpdatedAt,
	}
	items, err := r.q.ListTradeOfferItems(ctx, id)
	if err != nil {
		return service.Offer{}, err
	}
	for _, itemRow := range items {
		item := service.Item{Quantity: itemRow.Quantity}
		if err := json.Unmarshal(itemRow.Variant, &item.Variant); err != nil {
			return service.Offer{}, fmt.Errorf("decode trade variant: %w", err)
		}
		if err := json.Unmarshal(itemRow.Card, &item.Card); err != nil {
			return service.Offer{}, fmt.Errorf("decode trade card: %w", err)
		}
		if itemRow.Side == service.SideGive {
			offer.Give = append(offer.Give, item)
		} else {
			offer.Get = append(offer.Get, item)
		}
	}
	return offer, nil
}

func deref(s *string) string {
	if s == nil {
		return ""
	}
	return *s
}
