package service

import "errors"

var (
	ErrNotFound               = errors.New("user not found")
	ErrInvalidEmail           = errors.New("invalid email")
	ErrInvalidUsername        = errors.New("invalid username")
	ErrInvalidID              = errors.New("invalid ID")
	ErrAccountDisabled        = errors.New("account disabled")
	ErrInvalidSession         = errors.New("invalid or expired session")
	ErrRateLimited            = errors.New("authentication rate limit exceeded")
	ErrMailUnavailable        = errors.New("email delivery unavailable")
	ErrUsernameAlreadyClaimed = errors.New("username already claimed")
	ErrInvalidDisplayName     = errors.New("invalid display name")
	ErrInvalidBio             = errors.New("invalid bio")
	ErrInvalidAvatar          = errors.New("avatar must be a JPEG or PNG image")
	ErrAvatarTooLarge         = errors.New("avatar is too large")
	ErrStorageUnavailable     = errors.New("storage unavailable")
)

var (
	ErrUsernameTaken      = errors.New("username already taken")
	ErrEmailTaken         = errors.New("email already taken")
	ErrInvalidChallenge   = errors.New("invalid or expired authentication challenge")
	ErrInvalidEmailChange = errors.New("invalid or expired email change request")
	ErrConflict           = errors.New("conflicting persistence operation")
)
