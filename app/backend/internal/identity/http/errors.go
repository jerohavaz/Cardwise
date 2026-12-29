package identityhttp

import (
	"errors"
	"net/http"

	"cardwise/backend/internal/api/response"
	identity "cardwise/backend/internal/identity/service"

	"github.com/danielgtaylor/huma/v2"
	"go.uber.org/zap"
)

func publicError(err error, logger *zap.Logger) error {
	switch {
	case errors.Is(err, identity.ErrInvalidEmail):
		return huma.Error400BadRequest("invalid email")
	case errors.Is(err, identity.ErrInvalidUsername):
		return huma.Error400BadRequest("invalid username")
	case errors.Is(err, identity.ErrInvalidDisplayName):
		return huma.Error400BadRequest("display name must have at most 40 characters on one line")
	case errors.Is(err, identity.ErrInvalidBio):
		return huma.Error400BadRequest("bio must have at most 180 characters")
	case errors.Is(err, identity.ErrInvalidAvatar):
		return huma.NewError(
			http.StatusUnsupportedMediaType,
			"avatar must be a JPEG or PNG image up to 4096x4096 pixels",
		)
	case errors.Is(err, identity.ErrAvatarTooLarge):
		return huma.NewError(http.StatusRequestEntityTooLarge, "avatar must be at most 2 MB")
	case errors.Is(err, identity.ErrStorageUnavailable):
		return huma.Error503ServiceUnavailable("storage unavailable")
	case errors.Is(err, identity.ErrInvalidID):
		return huma.Error400BadRequest("invalid ID")
	case errors.Is(err, identity.ErrInvalidChallenge), errors.Is(err, identity.ErrInvalidSession):
		return huma.Error401Unauthorized("invalid or expired authentication credentials")
	case errors.Is(err, identity.ErrAccountDisabled):
		return huma.Error403Forbidden("account disabled")
	case errors.Is(err, identity.ErrNotFound):
		return huma.Error404NotFound("resource not found")
	case errors.Is(err, identity.ErrUsernameTaken):
		return huma.Error409Conflict("username already taken")
	case errors.Is(err, identity.ErrEmailTaken):
		return huma.Error409Conflict("email already taken")
	case errors.Is(err, identity.ErrUsernameAlreadyClaimed):
		return huma.Error409Conflict("username already claimed")
	case errors.Is(err, identity.ErrInvalidEmailChange):
		return huma.Error409Conflict("invalid or expired email change request")
	case errors.Is(err, identity.ErrConflict):
		return huma.Error409Conflict("conflicting operation")
	case errors.Is(err, identity.ErrRateLimited):
		return huma.NewError(http.StatusTooManyRequests, "too many requests, try again later")
	case errors.Is(err, identity.ErrMailUnavailable):
		return huma.Error503ServiceUnavailable("email delivery unavailable")
	default:
		return response.Error(err, logger)
	}
}
