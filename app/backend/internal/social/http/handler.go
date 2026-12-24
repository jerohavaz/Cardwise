package socialhttp

import (
	"context"
	"errors"
	"net/http"
	"time"

	"cardwise/backend/internal/api/middleware"
	"cardwise/backend/internal/api/response"
	social "cardwise/backend/internal/social/service"

	"github.com/danielgtaylor/huma/v2"
	"github.com/google/uuid"
	"go.uber.org/zap"
)

const operationTimeout = 5 * time.Second

type searchInput struct {
	Q      string `query:"q" required:"true" minLength:"1" maxLength:"30" pattern:"^[a-zA-Z0-9_]+$" doc:"Part of a username, case-insensitive"`
	Limit  int32  `query:"limit" default:"20" minimum:"1" maximum:"50"`
	Offset int32  `query:"offset" default:"0" minimum:"0" maximum:"2147483647"`
}

type sendInput struct {
	Body struct {
		UserID string `json:"userId" format:"uuid" doc:"UUID of the user who should receive the request"`
	}
}

type requestInput struct {
	ID string `path:"id" format:"uuid" doc:"Friend request UUID"`
}

type (
	searchOutput  struct{ Body []social.SearchResult }
	requestOutput struct{ Body social.FriendRequest }
	sendOutput    struct {
		Status int
		Body   social.FriendRequest
	}
)

func Register(h huma.API, svc *social.Service, logger *zap.Logger) {
	huma.Register(h, middleware.RequireAuth(huma.Operation{
		OperationID: "search-users",
		Method:      http.MethodGet,
		Path:        "/v1/users/search",
		Summary:     "Search other users by username",
		Description: "Case-insensitive substring search. Exact matches come first, then prefix matches. " +
			"The authenticated user and users without a username are never returned.",
		Tags:   []string{"Friends"},
		Errors: []int{400, 401, 422},
	}), func(ctx context.Context, in *searchInput) (*searchOutput, error) {
		userID, err := middleware.AuthenticatedUserID(ctx)
		if err != nil {
			return nil, err
		}
		ctx, cancel := context.WithTimeout(ctx, operationTimeout)
		defer cancel()
		results, err := svc.Search(ctx, userID, in.Q, in.Limit, in.Offset)
		if err != nil {
			return nil, publicError(err, logger)
		}
		return &searchOutput{Body: results}, nil
	})

	huma.Register(h, middleware.RequireAuth(huma.Operation{
		OperationID:   "send-friend-request",
		Method:        http.MethodPost,
		Path:          "/v1/friends/requests",
		DefaultStatus: http.StatusCreated,
		Summary:       "Send a friend request",
		Description: "Creates a pending request (201). If the other user already sent a pending " +
			"request to the authenticated user, that request is accepted instead (200).",
		Tags:   []string{"Friends"},
		Errors: []int{400, 401, 403, 404, 409, 422},
	}), func(ctx context.Context, in *sendInput) (*sendOutput, error) {
		userID, err := middleware.AuthenticatedUserID(ctx)
		if err != nil {
			return nil, err
		}
		receiverID, err := parseID(in.Body.UserID)
		if err != nil {
			return nil, publicError(err, logger)
		}
		ctx, cancel := context.WithTimeout(ctx, operationTimeout)
		defer cancel()
		request, created, err := svc.SendRequest(ctx, userID, receiverID)
		if err != nil {
			return nil, publicError(err, logger)
		}
		status := http.StatusOK
		if created {
			status = http.StatusCreated
		}
		return &sendOutput{Status: status, Body: request}, nil
	})

	huma.Register(h, middleware.RequireAuth(huma.Operation{
		OperationID: "accept-friend-request",
		Method:      http.MethodPost,
		Path:        "/v1/friends/requests/{id}/accept",
		Summary:     "Accept a pending friend request",
		Description: "Only the receiver can accept a request.",
		Tags:        []string{"Friends"},
		Errors:      []int{400, 401, 403, 404, 409, 422},
	}), func(ctx context.Context, in *requestInput) (*requestOutput, error) {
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
		request, err := svc.Accept(ctx, userID, id)
		if err != nil {
			return nil, publicError(err, logger)
		}
		return &requestOutput{Body: request}, nil
	})

	huma.Register(h, middleware.RequireAuth(huma.Operation{
		OperationID:   "decline-friend-request",
		Method:        http.MethodPost,
		Path:          "/v1/friends/requests/{id}/decline",
		DefaultStatus: http.StatusNoContent,
		Summary:       "Decline a pending friend request",
		Description:   "Only the receiver can decline a request. The request is removed.",
		Tags:          []string{"Friends"},
		Errors:        []int{400, 401, 403, 404, 409, 422},
	}), func(ctx context.Context, in *requestInput) (*struct{}, error) {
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
		if err := svc.Decline(ctx, userID, id); err != nil {
			return nil, publicError(err, logger)
		}
		return &struct{}{}, nil
	})

	huma.Register(h, middleware.RequireAuth(huma.Operation{
		OperationID:   "cancel-friend-request",
		Method:        http.MethodDelete,
		Path:          "/v1/friends/requests/{id}",
		DefaultStatus: http.StatusNoContent,
		Summary:       "Cancel a pending friend request",
		Description:   "Only the sender can cancel a request. The request is removed.",
		Tags:          []string{"Friends"},
		Errors:        []int{400, 401, 403, 404, 409, 422},
	}), func(ctx context.Context, in *requestInput) (*struct{}, error) {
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
		if err := svc.Cancel(ctx, userID, id); err != nil {
			return nil, publicError(err, logger)
		}
		return &struct{}{}, nil
	})
}

func parseID(raw string) (uuid.UUID, error) {
	id, err := uuid.Parse(raw)
	if err != nil || len(raw) != 36 || id == uuid.Nil {
		return uuid.Nil, social.ErrInvalidID
	}
	return id, nil
}

func publicError(err error, logger *zap.Logger) error {
	switch {
	case errors.Is(err, social.ErrInvalidID):
		return huma.Error400BadRequest("invalid ID")
	case errors.Is(err, social.ErrInvalidQuery), errors.Is(err, social.ErrSelfRequest):
		return huma.Error400BadRequest(err.Error())
	case errors.Is(err, social.ErrUsernameRequired),
		errors.Is(err, social.ErrNotReceiver),
		errors.Is(err, social.ErrNotSender):
		return huma.Error403Forbidden(err.Error())
	case errors.Is(err, social.ErrUserNotFound), errors.Is(err, social.ErrRequestNotFound):
		return huma.Error404NotFound(err.Error())
	case errors.Is(err, social.ErrRequestPending),
		errors.Is(err, social.ErrAlreadyFriends),
		errors.Is(err, social.ErrNotPending):
		return huma.Error409Conflict(err.Error())
	default:
		return response.Error(err, logger)
	}
}
