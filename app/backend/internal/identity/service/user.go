package service

import (
	"context"
	"regexp"
	"strings"
	"unicode"
	"unicode/utf8"

	"github.com/google/uuid"
)

const (
	maxDisplayNameLength = 40
	maxBioLength         = 180
)

func (s *Service) GetMe(ctx context.Context, userID uuid.UUID) (User, error) {
	if userID == uuid.Nil {
		return User{}, ErrInvalidID
	}
	user, err := s.repos.Users.GetByID(ctx, userID)
	if err != nil {
		return User{}, err
	}
	if !user.IsActive {
		return User{}, ErrAccountDisabled
	}
	return user, nil
}

func (s *Service) ClaimUsername(
	ctx context.Context,
	userID uuid.UUID,
	username string,
) (User, error) {
	if userID == uuid.Nil {
		return User{}, ErrInvalidID
	}
	username = strings.TrimSpace(username)
	if !usernamePattern.MatchString(username) {
		return User{}, ErrInvalidUsername
	}
	var result User
	err := s.tx.WithinTx(ctx, func(r Repositories) error {
		user, err := r.Users.GetByIDForUpdate(ctx, userID)
		if err != nil {
			return err
		}
		if !user.IsActive {
			return ErrAccountDisabled
		}
		if user.Username != nil {
			if *user.Username != username {
				return ErrUsernameAlreadyClaimed
			}
			result = user // idempotent retry of the same claim
			return nil
		}
		result, err = r.Users.ClaimUsername(ctx, userID, username)
		return err
	})
	if err != nil {
		return User{}, err
	}
	return result, nil
}

func (s *Service) Stats(ctx context.Context, userID uuid.UUID) (UserStats, error) {
	if userID == uuid.Nil {
		return UserStats{}, ErrInvalidID
	}
	return s.repos.Users.Stats(ctx, userID)
}

func (s *Service) UpdateProfile(
	ctx context.Context,
	userID uuid.UUID,
	update ProfileUpdate,
) (User, error) {
	if userID == uuid.Nil {
		return User{}, ErrInvalidID
	}
	displayName, ok := normalizeProfileText(update.DisplayName, maxDisplayNameLength, false)
	if !ok {
		return User{}, ErrInvalidDisplayName
	}
	bio, ok := normalizeProfileText(update.Bio, maxBioLength, true)
	if !ok {
		return User{}, ErrInvalidBio
	}
	if displayName == nil && bio == nil {
		return s.GetMe(ctx, userID)
	}
	var result User
	err := s.tx.WithinTx(ctx, func(r Repositories) error {
		user, err := r.Users.GetByIDForUpdate(ctx, userID)
		if err != nil {
			return err
		}
		if !user.IsActive {
			return ErrAccountDisabled
		}
		result, err = r.Users.UpdateProfile(
			ctx,
			userID,
			ProfileUpdate{DisplayName: displayName, Bio: bio},
		)
		return err
	})
	if err != nil {
		return User{}, err
	}
	return result, nil
}

func normalizeProfileText(value *string, maxLength int, multiline bool) (*string, bool) {
	if value == nil {
		return nil, true
	}
	text := strings.TrimSpace(strings.ReplaceAll(*value, "\r\n", "\n"))
	if !utf8.ValidString(text) || utf8.RuneCountInString(text) > maxLength {
		return nil, false
	}
	for _, r := range text {
		if unicode.IsControl(r) && (!multiline || r != '\n') {
			return nil, false
		}
	}
	return &text, true
}

var usernamePattern = regexp.MustCompile(`^[a-zA-Z0-9_]{3,30}$`)
