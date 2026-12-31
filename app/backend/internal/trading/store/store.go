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
		SenderID:        offer.SenderID,
		ReceiverID:      offer.ReceiverID,
		Message:         offer.Message,
		CounteredFromID: offer.CounteredFromID,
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
		ID: row.ID,
		Sender: service.Participant{
			ID:        row.SenderID,
			Username:  deref(row.SenderUsername),
			AvatarKey: row.SenderAvatarObjectKey,
		},
		Receiver: service.Participant{
			ID:        row.ReceiverID,
			Username:  deref(row.ReceiverUsername),
			AvatarKey: row.ReceiverAvatarObjectKey,
		},
		Status:          row.Status,
		Message:         row.Message,
		CounteredFromID: row.CounteredFromID,
		CounterOfferID:  row.CounterOfferID,
		History:         []service.HistoryEntry{},
		Give:            []service.Item{},
		Get:             []service.Item{},
		CreatedAt:       row.CreatedAt,
		UpdatedAt:       row.UpdatedAt,
	}
	history, err := r.q.ListTradeOfferHistory(ctx, id)
	if err != nil {
		return service.Offer{}, err
	}
	for _, entry := range history {
		offer.History = append(offer.History, service.HistoryEntry{
			ID:        entry.ID,
			SenderID:  entry.SenderID,
			Status:    entry.Status,
			CreatedAt: entry.CreatedAt,
			UpdatedAt: entry.UpdatedAt,
		})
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

func (r *repository) ListOffers(
	ctx context.Context,
	userID uuid.UUID,
	p service.ListParams,
) ([]service.OfferSummary, error) {
	rows, err := r.q.ListTradeOffers(ctx, db.ListTradeOffersParams{
		UserID:     userID,
		Box:        p.Box,
		PageLimit:  p.Limit,
		PageOffset: p.Offset,
	})
	if err != nil {
		return nil, err
	}
	offers := make([]service.OfferSummary, 0, len(rows))
	index := make(map[uuid.UUID]int, len(rows))
	ids := make([]uuid.UUID, 0, len(rows))
	for _, row := range rows {
		index[row.ID] = len(offers)
		ids = append(ids, row.ID)
		offers = append(offers, service.OfferSummary{
			ID:       row.ID,
			SenderID: row.SenderID,
			Other: service.Participant{
				ID:        row.OtherID,
				Username:  deref(row.OtherUsername),
				AvatarKey: row.OtherAvatarObjectKey,
			},
			Status:    row.Status,
			Give:      []service.Thumbnail{},
			Get:       []service.Thumbnail{},
			CreatedAt: row.CreatedAt,
			UpdatedAt: row.UpdatedAt,
		})
	}
	if len(ids) == 0 {
		return offers, nil
	}
	thumbnails, err := r.q.ListTradeOfferThumbnails(ctx, ids)
	if err != nil {
		return nil, err
	}
	for _, row := range thumbnails {
		thumbnail := service.Thumbnail{Quantity: row.Quantity}
		if err := json.Unmarshal(row.Card, &thumbnail.Card); err != nil {
			return nil, fmt.Errorf("decode trade card: %w", err)
		}
		offer := &offers[index[row.OfferID]]
		if row.Side == service.SideGive {
			offer.Give = append(offer.Give, thumbnail)
		} else {
			offer.Get = append(offer.Get, thumbnail)
		}
	}
	return offers, nil
}

func (r *repository) CountOpen(ctx context.Context, userID uuid.UUID) (service.Counts, error) {
	row, err := r.q.CountOpenTradeOffers(ctx, userID)
	if err != nil {
		return service.Counts{}, err
	}
	return service.Counts{Incoming: row.Incoming, Sent: row.Sent}, nil
}

func (r *repository) LockOffer(ctx context.Context, id uuid.UUID) (service.OfferHead, error) {
	row, err := r.q.LockTradeOffer(ctx, id)
	if errors.Is(err, pgx.ErrNoRows) {
		return service.OfferHead{}, service.ErrOfferNotFound
	}
	if err != nil {
		return service.OfferHead{}, err
	}
	return service.OfferHead{
		ID:         row.ID,
		SenderID:   row.SenderID,
		ReceiverID: row.ReceiverID,
		Status:     row.Status,
	}, nil
}

func (r *repository) SetStatus(ctx context.Context, id uuid.UUID, status string) error {
	return r.q.SetTradeOfferStatus(ctx, db.SetTradeOfferStatusParams{ID: id, Status: status})
}

func (r *repository) OfferItems(ctx context.Context, id uuid.UUID) ([]service.OfferItem, error) {
	rows, err := r.q.ListTradeOfferItemKeys(ctx, id)
	if err != nil {
		return nil, err
	}
	items := make([]service.OfferItem, 0, len(rows))
	for _, row := range rows {
		items = append(items, service.OfferItem{
			Side:      row.Side,
			VariantID: row.VariantID,
			Quantity:  row.Quantity,
		})
	}
	return items, nil
}

func (r *repository) LockInventory(ctx context.Context, keys []service.InventoryKey) error {
	userIDs := make([]uuid.UUID, 0, len(keys))
	variantIDs := make([]uuid.UUID, 0, len(keys))
	for _, key := range keys {
		userIDs = append(userIDs, key.UserID)
		variantIDs = append(variantIDs, key.VariantID)
	}
	return r.q.LockInventoryEntries(ctx, db.LockInventoryEntriesParams{
		UserIds:    userIDs,
		VariantIds: variantIDs,
	})
}

func (r *repository) TakeCards(
	ctx context.Context,
	userID, variantID uuid.UUID,
	quantity int32,
) error {
	decreased, err := r.q.DecreaseInventoryQuantity(ctx, db.DecreaseInventoryQuantityParams{
		UserID: userID, VariantID: variantID, Quantity: quantity,
	})
	if err != nil || decreased > 0 {
		return err
	}
	deleted, err := r.q.DeleteInventoryQuantity(ctx, db.DeleteInventoryQuantityParams{
		UserID: userID, VariantID: variantID, Quantity: quantity,
	})
	if err != nil {
		return err
	}
	if deleted == 0 {
		return service.ErrCardsMissing
	}
	return nil
}

func (r *repository) AddCards(
	ctx context.Context,
	userID, variantID uuid.UUID,
	quantity int32,
) error {
	added, err := r.q.IncreaseInventoryQuantity(ctx, db.IncreaseInventoryQuantityParams{
		UserID: userID, VariantID: variantID, Quantity: quantity,
	})
	if err != nil {
		return err
	}
	if added == 0 {
		return service.ErrQuantityLimit
	}
	return nil
}

func deref(s *string) string {
	if s == nil {
		return ""
	}
	return *s
}
