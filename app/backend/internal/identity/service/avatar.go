package service

import (
	"bytes"
	"context"
	"errors"
	"fmt"
	"image"
	_ "image/jpeg"
	_ "image/png"
	"io"
	"strings"
	"time"

	"cardwise/backend/internal/storage"

	"github.com/google/uuid"
	"go.uber.org/zap"
)

const (
	MaxAvatarBytes   = 2 << 20
	maxAvatarSide    = 4096
	avatarPrefix     = "avatars/"
	avatarCleanupTTL = 10 * time.Second
)

type AvatarStorage interface {
	Put(ctx context.Context, key, contentType string, data []byte) error
	Get(ctx context.Context, key string) (io.ReadCloser, error)
	Delete(ctx context.Context, key string) error
}

var avatarFormats = map[string]struct{ contentType, extension string }{
	"jpeg": {"image/jpeg", ".jpg"},
	"png":  {"image/png", ".png"},
}

func (s *Service) SetAvatar(ctx context.Context, userID uuid.UUID, data []byte) (User, error) {
	if userID == uuid.Nil {
		return User{}, ErrInvalidID
	}
	if len(data) > MaxAvatarBytes {
		return User{}, ErrAvatarTooLarge
	}
	config, name, err := image.DecodeConfig(bytes.NewReader(data))
	format, ok := avatarFormats[name]
	if err != nil || !ok ||
		config.Width < 1 || config.Height < 1 ||
		config.Width > maxAvatarSide || config.Height > maxAvatarSide {
		return User{}, ErrInvalidAvatar
	}
	if s.avatars == nil {
		return User{}, ErrStorageUnavailable
	}
	key := avatarPrefix + userID.String() + "/" + uuid.NewString() + format.extension
	if err := s.avatars.Put(ctx, key, format.contentType, data); err != nil {
		return User{}, fmt.Errorf("%w: %w", ErrStorageUnavailable, err)
	}
	var result User
	var previous *string
	err = s.tx.WithinTx(ctx, func(r Repositories) error {
		user, err := r.Users.GetByIDForUpdate(ctx, userID)
		if err != nil {
			return err
		}
		if !user.IsActive {
			return ErrAccountDisabled
		}
		previous = user.AvatarKey
		result, err = r.Users.SetAvatar(ctx, userID, &key)
		return err
	})
	if err != nil {
		s.removeAvatar(ctx, key)
		return User{}, err
	}
	if previous != nil {
		s.removeAvatar(ctx, *previous)
	}
	return result, nil
}

func (s *Service) DeleteAvatar(ctx context.Context, userID uuid.UUID) error {
	if userID == uuid.Nil {
		return ErrInvalidID
	}
	var previous *string
	err := s.tx.WithinTx(ctx, func(r Repositories) error {
		user, err := r.Users.GetByIDForUpdate(ctx, userID)
		if err != nil {
			return err
		}
		if !user.IsActive {
			return ErrAccountDisabled
		}
		previous = user.AvatarKey
		if previous == nil {
			return nil
		}
		_, err = r.Users.SetAvatar(ctx, userID, nil)
		return err
	})
	if err != nil {
		return err
	}
	if previous != nil {
		s.removeAvatar(ctx, *previous)
	}
	return nil
}

func (s *Service) Avatar(
	ctx context.Context,
	userID uuid.UUID,
	file string,
) (io.ReadCloser, string, error) {
	if userID == uuid.Nil || s.avatars == nil {
		return nil, "", ErrNotFound
	}
	user, err := s.repos.Users.GetByID(ctx, userID)
	if err != nil {
		return nil, "", err
	}
	if !user.IsActive || user.AvatarKey == nil ||
		*user.AvatarKey != avatarPrefix+userID.String()+"/"+file {
		return nil, "", ErrNotFound
	}
	body, err := s.avatars.Get(ctx, *user.AvatarKey)
	if errors.Is(err, storage.ErrNotFound) {
		return nil, "", ErrNotFound
	}
	if err != nil {
		return nil, "", fmt.Errorf("%w: %w", ErrStorageUnavailable, err)
	}
	contentType := "image/png"
	if strings.HasSuffix(file, ".jpg") {
		contentType = "image/jpeg"
	}
	return body, contentType, nil
}

func (s *Service) removeAvatar(ctx context.Context, key string) {
	ctx, cancel := context.WithTimeout(context.WithoutCancel(ctx), avatarCleanupTTL)
	defer cancel()
	if err := s.avatars.Delete(ctx, key); err != nil {
		s.log.Warn("avatar cleanup failed", zap.String("key", key), zap.Error(err))
	}
}
