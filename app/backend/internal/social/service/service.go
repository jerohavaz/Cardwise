package service

import (
	"context"
	"errors"
	"strings"
	"time"

	"cardwise/backend/internal/database"
	db "cardwise/backend/internal/database/generated"
	inventory "cardwise/backend/internal/inventory/service"
	"cardwise/backend/internal/shared/avatar"

	"github.com/google/uuid"
	"github.com/jackc/pgx/v5"
	"github.com/jackc/pgx/v5/pgxpool"
)

const (
	StatusPending  = "pending"
	StatusAccepted = "accepted"

	DirectionIncoming = "incoming"
	DirectionOutgoing = "outgoing"

	FriendshipNone            = "none"
	FriendshipRequestSent     = "request_sent"
	FriendshipRequestReceived = "request_received"
	FriendshipFriends         = "friends"

	defaultSearchLimit = 20
	maxSearchLimit     = 50
)

var (
	ErrInvalidID        = errors.New("invalid UUID")
	ErrInvalidQuery     = errors.New("invalid search query")
	ErrSelfRequest      = errors.New("cannot send a friend request to yourself")
	ErrUsernameRequired = errors.New("a username is required for friend requests")
	ErrUserNotFound     = errors.New("user not found")
	ErrRequestNotFound  = errors.New("friend request not found")
	ErrNotReceiver      = errors.New("only the receiver can answer this friend request")
	ErrNotSender        = errors.New("only the sender can cancel this friend request")
	ErrRequestPending   = errors.New("a friend request is already pending")
	ErrAlreadyFriends   = errors.New("already friends")
	ErrNotPending       = errors.New("friend request is no longer pending")
	ErrFriendNotFound   = errors.New("friend not found")
	ErrNotFriends       = errors.New("only friends can view this collection")
)

type UserSummary struct {
	ID        string  `json:"id" format:"uuid" doc:"User UUID"`
	Username  string  `json:"username"`
	AvatarURL *string `json:"avatarUrl" nullable:"true" doc:"Relative URL of the profile picture; null if there is none"`
}

type SearchResult struct {
	ID         string  `json:"id" format:"uuid" doc:"User UUID"`
	Username   string  `json:"username"`
	AvatarURL  *string `json:"avatarUrl" nullable:"true" doc:"Relative URL of the profile picture; null if there is none"`
	Friendship string  `json:"friendship" enum:"none,request_sent,request_received,friends"`
	RequestID  *string `json:"requestId" format:"uuid" doc:"Pending or accepted friend request UUID; null if there is none"`
}

type FriendRequest struct {
	ID         string      `json:"id" format:"uuid" doc:"Friend request UUID"`
	Status     string      `json:"status" enum:"pending,accepted"`
	Direction  string      `json:"direction" enum:"incoming,outgoing" doc:"Seen from the authenticated user"`
	User       UserSummary `json:"user" doc:"The other user"`
	CreatedAt  time.Time   `json:"createdAt"`
	AcceptedAt *time.Time  `json:"acceptedAt" doc:"null while the request is pending"`
}

type Friend struct {
	ID        string    `json:"id" format:"uuid" doc:"User UUID"`
	Username  string    `json:"username"`
	AvatarURL *string   `json:"avatarUrl" nullable:"true" doc:"Relative URL of the profile picture; null if there is none"`
	Since     time.Time `json:"since" doc:"When the friend request was accepted"`
}

type FriendRequests struct {
	Incoming []FriendRequest `json:"incoming" doc:"Pending requests sent to the authenticated user, newest first"`
	Outgoing []FriendRequest `json:"outgoing" doc:"Pending requests sent by the authenticated user, newest first"`
}

type Profile struct {
	ID          string  `json:"id" format:"uuid" doc:"User UUID"`
	Username    string  `json:"username"`
	DisplayName *string `json:"displayName" nullable:"true"`
	Bio         *string `json:"bio" nullable:"true"`
	AvatarURL   *string `json:"avatarUrl" nullable:"true" doc:"Relative URL of the profile picture; null if there is none"`
	TotalCards  int64   `json:"totalCards" minimum:"0" doc:"Sum of owned quantities"`
	UniqueCards int64   `json:"uniqueCards" minimum:"0" doc:"Number of owned card variants"`
	Friendship  string  `json:"friendship" enum:"none,request_sent,request_received,friends"`
	RequestID   *string `json:"requestId" format:"uuid" doc:"Pending or accepted friend request UUID; null if there is none"`
}

type Service struct {
	pool      *pgxpool.Pool
	q         *db.Queries
	inventory *inventory.Service
}

func New(pool *pgxpool.Pool, inventory *inventory.Service) *Service {
	return &Service{pool: pool, q: db.New(pool), inventory: inventory}
}

func (s *Service) Search(
	ctx context.Context,
	viewerID uuid.UUID,
	query string,
	limit, offset int32,
) ([]SearchResult, error) {
	if viewerID == uuid.Nil {
		return nil, ErrInvalidID
	}
	query = strings.TrimSpace(query)
	if query == "" {
		return nil, ErrInvalidQuery
	}
	if limit <= 0 {
		limit = defaultSearchLimit
	}
	limit = min(limit, maxSearchLimit)
	offset = max(offset, 0)
	rows, err := s.q.SearchUsers(ctx, db.SearchUsersParams{
		ViewerID:   viewerID,
		Query:      query,
		PageLimit:  limit,
		PageOffset: offset,
	})
	if err != nil {
		return nil, err
	}
	results := make([]SearchResult, 0, len(rows))
	for _, row := range rows {
		result := SearchResult{
			ID:         row.ID.String(),
			Username:   deref(row.Username),
			AvatarURL:  avatar.URL(row.ID, row.AvatarObjectKey),
			Friendship: friendship(viewerID, row.FriendshipSenderID, row.FriendshipStatus),
		}
		if row.FriendshipID != nil {
			id := row.FriendshipID.String()
			result.RequestID = &id
		}
		results = append(results, result)
	}
	return results, nil
}

func (s *Service) SendRequest(
	ctx context.Context,
	senderID, receiverID uuid.UUID,
) (FriendRequest, bool, error) {
	if senderID == uuid.Nil || receiverID == uuid.Nil {
		return FriendRequest{}, false, ErrInvalidID
	}
	if senderID == receiverID {
		return FriendRequest{}, false, ErrSelfRequest
	}
	var result FriendRequest
	created := false
	err := database.WithinTx(ctx, s.pool, func(tx pgx.Tx) error {
		q := s.q.WithTx(tx)
		sender, err := q.GetSocialUser(ctx, senderID)
		if err != nil && !errors.Is(err, pgx.ErrNoRows) {
			return err
		}
		if err != nil || !visible(sender) {
			return ErrUsernameRequired
		}
		receiver, err := q.GetSocialUser(ctx, receiverID)
		if err != nil && !errors.Is(err, pgx.ErrNoRows) {
			return err
		}
		if err != nil || !visible(receiver) {
			return ErrUserNotFound
		}
		if err := q.LockFriendshipPair(
			ctx,
			db.LockFriendshipPairParams{A: senderID, B: receiverID},
		); err != nil {
			return err
		}
		existing, err := q.LockFriendshipByPair(
			ctx,
			db.LockFriendshipByPairParams{A: senderID, B: receiverID},
		)
		switch {
		case errors.Is(err, pgx.ErrNoRows):
			row, err := q.InsertFriendRequest(ctx, db.InsertFriendRequestParams{
				SenderID:   senderID,
				ReceiverID: receiverID,
			})
			if err != nil {
				return err
			}
			result, created = toRequest(row, senderID, receiver), true
			return nil
		case err != nil:
			return err
		case existing.Status == StatusAccepted:
			return ErrAlreadyFriends
		case existing.SenderID == senderID:
			return ErrRequestPending
		}
		row, err := q.AcceptFriendRequest(ctx, existing.ID)
		if err != nil {
			return err
		}
		result = toRequest(row, senderID, receiver)
		return nil
	})
	if err != nil {
		return FriendRequest{}, false, err
	}
	return result, created, nil
}

func (s *Service) Accept(ctx context.Context, userID, requestID uuid.UUID) (FriendRequest, error) {
	var result FriendRequest
	err := database.WithinTx(ctx, s.pool, func(tx pgx.Tx) error {
		q := s.q.WithTx(tx)
		row, err := lockPending(ctx, q, userID, requestID)
		if err != nil {
			return err
		}
		if row.ReceiverID != userID {
			return ErrNotReceiver
		}
		row, err = q.AcceptFriendRequest(ctx, row.ID)
		if err != nil {
			return err
		}
		sender, err := q.GetSocialUser(ctx, row.SenderID)
		if err != nil {
			return err
		}
		result = toRequest(row, userID, sender)
		return nil
	})
	return result, err
}

func (s *Service) Decline(ctx context.Context, userID, requestID uuid.UUID) error {
	return database.WithinTx(ctx, s.pool, func(tx pgx.Tx) error {
		q := s.q.WithTx(tx)
		row, err := lockPending(ctx, q, userID, requestID)
		if err != nil {
			return err
		}
		if row.ReceiverID != userID {
			return ErrNotReceiver
		}
		return q.DeleteFriendship(ctx, row.ID)
	})
}

func (s *Service) Cancel(ctx context.Context, userID, requestID uuid.UUID) error {
	return database.WithinTx(ctx, s.pool, func(tx pgx.Tx) error {
		q := s.q.WithTx(tx)
		row, err := lockPending(ctx, q, userID, requestID)
		if err != nil {
			return err
		}
		if row.SenderID != userID {
			return ErrNotSender
		}
		return q.DeleteFriendship(ctx, row.ID)
	})
}

func (s *Service) Friends(ctx context.Context, userID uuid.UUID) ([]Friend, error) {
	if userID == uuid.Nil {
		return nil, ErrInvalidID
	}
	rows, err := s.q.ListFriends(ctx, userID)
	if err != nil {
		return nil, err
	}
	friends := make([]Friend, 0, len(rows))
	for _, row := range rows {
		friends = append(friends, Friend{
			ID:        row.ID.String(),
			Username:  deref(row.Username),
			AvatarURL: avatar.URL(row.ID, row.AvatarObjectKey),
			Since:     row.Since,
		})
	}
	return friends, nil
}

func (s *Service) Requests(ctx context.Context, userID uuid.UUID) (FriendRequests, error) {
	if userID == uuid.Nil {
		return FriendRequests{}, ErrInvalidID
	}
	rows, err := s.q.ListPendingFriendRequests(ctx, userID)
	if err != nil {
		return FriendRequests{}, err
	}
	result := FriendRequests{Incoming: []FriendRequest{}, Outgoing: []FriendRequest{}}
	for _, row := range rows {
		otherID := row.Friendship.SenderID
		if otherID == userID {
			otherID = row.Friendship.ReceiverID
		}
		request := toRequest(
			row.Friendship,
			userID,
			db.GetSocialUserRow{
				ID:              otherID,
				Username:        row.OtherUsername,
				AvatarObjectKey: row.OtherAvatarObjectKey,
			},
		)
		if request.Direction == DirectionIncoming {
			result.Incoming = append(result.Incoming, request)
		} else {
			result.Outgoing = append(result.Outgoing, request)
		}
	}
	return result, nil
}

func (s *Service) RemoveFriend(ctx context.Context, userID, friendID uuid.UUID) error {
	if userID == uuid.Nil || friendID == uuid.Nil {
		return ErrInvalidID
	}
	removed, err := s.q.DeleteFriendshipBetween(ctx, db.DeleteFriendshipBetweenParams{
		A: userID,
		B: friendID,
	})
	if err != nil {
		return err
	}
	if removed == 0 {
		return ErrFriendNotFound
	}
	return nil
}

func (s *Service) Profile(ctx context.Context, viewerID, userID uuid.UUID) (Profile, error) {
	if viewerID == uuid.Nil || userID == uuid.Nil {
		return Profile{}, ErrInvalidID
	}
	row, err := s.q.GetProfile(ctx, db.GetProfileParams{ViewerID: viewerID, UserID: userID})
	if errors.Is(err, pgx.ErrNoRows) {
		return Profile{}, ErrUserNotFound
	}
	if err != nil {
		return Profile{}, err
	}
	profile := Profile{
		ID:          row.ID.String(),
		Username:    deref(row.Username),
		DisplayName: row.DisplayName,
		Bio:         row.Bio,
		AvatarURL:   avatar.URL(row.ID, row.AvatarObjectKey),
		TotalCards:  row.TotalCards,
		UniqueCards: row.UniqueCards,
		Friendship:  friendship(viewerID, row.FriendshipSenderID, row.FriendshipStatus),
	}
	if row.FriendshipID != nil {
		id := row.FriendshipID.String()
		profile.RequestID = &id
	}
	return profile, nil
}

func (s *Service) FriendCollection(
	ctx context.Context,
	viewerID, ownerID uuid.UUID,
	params inventory.ListParams,
) ([]inventory.Entry, error) {
	if viewerID == uuid.Nil || ownerID == uuid.Nil {
		return nil, ErrInvalidID
	}
	if _, err := s.q.GetSocialUser(ctx, ownerID); errors.Is(err, pgx.ErrNoRows) {
		return nil, ErrUserNotFound
	} else if err != nil {
		return nil, err
	}
	friends, err := s.q.AreFriends(ctx, db.AreFriendsParams{A: viewerID, B: ownerID})
	if err != nil {
		return nil, err
	}
	if !friends {
		return nil, ErrNotFriends
	}
	return s.inventory.List(ctx, ownerID, params)
}

func lockPending(
	ctx context.Context,
	q *db.Queries,
	userID, requestID uuid.UUID,
) (db.Friendship, error) {
	if userID == uuid.Nil || requestID == uuid.Nil {
		return db.Friendship{}, ErrInvalidID
	}
	row, err := q.LockFriendshipByID(ctx, requestID)
	if errors.Is(err, pgx.ErrNoRows) {
		return db.Friendship{}, ErrRequestNotFound
	}
	if err != nil {
		return db.Friendship{}, err
	}
	if row.SenderID != userID && row.ReceiverID != userID {
		return db.Friendship{}, ErrRequestNotFound
	}
	if row.Status != StatusPending {
		return db.Friendship{}, ErrNotPending
	}
	return row, nil
}

func toRequest(row db.Friendship, viewerID uuid.UUID, other db.GetSocialUserRow) FriendRequest {
	direction := DirectionIncoming
	if row.SenderID == viewerID {
		direction = DirectionOutgoing
	}
	return FriendRequest{
		ID:        row.ID.String(),
		Status:    row.Status,
		Direction: direction,
		User: UserSummary{
			ID:        other.ID.String(),
			Username:  deref(other.Username),
			AvatarURL: avatar.URL(other.ID, other.AvatarObjectKey),
		},
		CreatedAt:  row.CreatedAt,
		AcceptedAt: row.AcceptedAt,
	}
}

func friendship(viewerID uuid.UUID, senderID *uuid.UUID, status *string) string {
	switch {
	case status == nil || senderID == nil:
		return FriendshipNone
	case *status == StatusAccepted:
		return FriendshipFriends
	case *senderID == viewerID:
		return FriendshipRequestSent
	default:
		return FriendshipRequestReceived
	}
}

func visible(u db.GetSocialUserRow) bool {
	return u.IsActive && u.Username != nil
}

func deref(s *string) string {
	if s == nil {
		return ""
	}
	return *s
}
