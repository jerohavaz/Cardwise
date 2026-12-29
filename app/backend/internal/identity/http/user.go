package identityhttp

import (
	"context"
	"net/http"

	"cardwise/backend/internal/api/middleware"
	identity "cardwise/backend/internal/identity/service"
	"cardwise/backend/internal/shared/avatar"

	"github.com/danielgtaylor/huma/v2"
	"go.uber.org/zap"
)

type getMeOutputBody struct {
	UserID             string  `json:"user_id"`
	Email              string  `json:"email"`
	Username           *string `json:"username" nullable:"true"`
	DisplayName        *string `json:"display_name" nullable:"true"`
	Bio                *string `json:"bio" nullable:"true"`
	AvatarURL          *string `json:"avatar_url" nullable:"true" doc:"Relative URL of the profile picture; null if there is none"`
	TotalCards         int64   `json:"total_cards" minimum:"0" doc:"Sum of owned quantities"`
	UniqueCards        int64   `json:"unique_cards" minimum:"0" doc:"Number of owned card variants"`
	FriendCount        int64   `json:"friend_count" minimum:"0"`
	OnboardingRequired bool    `json:"onboarding_required"`
}

type getMeOutput struct {
	Body getMeOutputBody
}

type updateMeInput struct {
	Body struct {
		DisplayName *string `json:"display_name,omitempty" doc:"Up to 40 characters after trimming; empty removes it, omitted or null keeps it"`
		Bio         *string `json:"bio,omitempty" doc:"Up to 180 characters after trimming; empty removes it, omitted or null keeps it"`
	}
}

type claimUsernameInput struct {
	Body struct {
		Username string `json:"username" pattern:"^[a-zA-Z0-9_]{3,30}$"`
	}
}

type claimUsernameOutput struct {
	Body struct {
		Username string `json:"username"`
	}
}

func registerUser(h huma.API, svc *identity.Service, logger *zap.Logger) {
	huma.Register(h, middleware.RequireAuth(huma.Operation{
		OperationID:   "get-me",
		Method:        http.MethodGet,
		Path:          "/v1/users/me",
		Summary:       "Get current user",
		Tags:          []string{"Users"},
		DefaultStatus: 200,
		Errors:        []int{401, 403, 404, 408, 500, 503, 504},
	}), func(ctx context.Context, in *emptyInput) (*getMeOutput, error) {
		userID, err := middleware.AuthenticatedUserID(ctx)
		if err != nil {
			return nil, err
		}
		ctx, cancel := context.WithTimeout(ctx, operationTimeout)
		defer cancel()
		result, err := svc.GetMe(ctx, userID)
		if err != nil {
			return nil, publicError(err, logger)
		}
		return meOutput(ctx, svc, result, logger)
	})

	huma.Register(h, middleware.RequireAuth(huma.Operation{
		OperationID:   "update-me",
		Method:        http.MethodPatch,
		Path:          "/v1/users/me",
		Summary:       "Update display name and bio",
		Tags:          []string{"Users"},
		DefaultStatus: 200,
		Errors:        []int{400, 401, 403, 404, 408, 422, 500, 503, 504},
	}), func(ctx context.Context, in *updateMeInput) (*getMeOutput, error) {
		userID, err := middleware.AuthenticatedUserID(ctx)
		if err != nil {
			return nil, err
		}
		ctx, cancel := context.WithTimeout(ctx, operationTimeout)
		defer cancel()
		result, err := svc.UpdateProfile(ctx, userID, identity.ProfileUpdate{
			DisplayName: in.Body.DisplayName,
			Bio:         in.Body.Bio,
		})
		if err != nil {
			return nil, publicError(err, logger)
		}
		return meOutput(ctx, svc, result, logger)
	})

	huma.Register(h, middleware.RequireAuth(huma.Operation{
		OperationID:   "claim-username",
		Method:        http.MethodPost,
		Path:          "/v1/users/me/username",
		Summary:       "Claim username",
		Tags:          []string{"Users"},
		DefaultStatus: 200,
		Errors:        []int{400, 401, 403, 404, 408, 409, 429, 500, 503, 504},
	}), func(ctx context.Context, in *claimUsernameInput) (*claimUsernameOutput, error) {
		userID, err := middleware.AuthenticatedUserID(ctx)
		if err != nil {
			return nil, err
		}
		ctx, cancel := context.WithTimeout(ctx, operationTimeout)
		defer cancel()
		result, err := svc.ClaimUsername(ctx, userID, in.Body.Username)
		if err != nil {
			return nil, publicError(err, logger)
		}
		out := &claimUsernameOutput{}
		if result.Username == nil {
			return nil, huma.NewError(http.StatusInternalServerError, "internal server error")
		}
		out.Body.Username = *result.Username
		return out, nil
	})
}

func meOutput(
	ctx context.Context,
	svc *identity.Service,
	user identity.User,
	logger *zap.Logger,
) (*getMeOutput, error) {
	stats, err := svc.Stats(ctx, user.ID)
	if err != nil {
		return nil, publicError(err, logger)
	}
	return &getMeOutput{Body: getMeOutputBody{
		UserID:             user.ID.String(),
		Email:              user.Email,
		Username:           user.Username,
		DisplayName:        user.DisplayName,
		Bio:                user.Bio,
		AvatarURL:          avatar.URL(user.ID, user.AvatarKey),
		TotalCards:         stats.TotalCards,
		UniqueCards:        stats.UniqueCards,
		FriendCount:        stats.Friends,
		OnboardingRequired: user.RequiresOnboarding(),
	}}, nil
}
