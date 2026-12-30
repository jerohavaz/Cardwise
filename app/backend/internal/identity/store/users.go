package store

import (
	"context"
	"errors"

	db "cardwise/backend/internal/database/generated"
	"cardwise/backend/internal/identity/service"

	"github.com/google/uuid"
	"github.com/jackc/pgx/v5"
)

type UserRepository struct{ adapter }

func user(u db.User, err error) (service.User, error) {
	if errors.Is(err, pgx.ErrNoRows) {
		return service.User{}, service.ErrNotFound
	}
	if err != nil {
		return service.User{}, err
	}
	return service.User{
		ID:              u.ID,
		Email:           u.Email,
		Username:        u.Username,
		DisplayName:     u.DisplayName,
		Bio:             u.Bio,
		AvatarKey:       u.AvatarObjectKey,
		IsActive:        u.IsActive,
		EmailVerifiedAt: u.EmailVerifiedAt,
		CreatedAt:       u.CreatedAt,
		UpdatedAt:       u.UpdatedAt,
	}, nil
}

func (r *UserRepository) GetByID(ctx context.Context, id uuid.UUID) (service.User, error) {
	return user(r.q.GetUserByID(ctx, id))
}

func (r *UserRepository) GetByEmail(ctx context.Context, email string) (service.User, error) {
	return user(r.q.GetUserByEmail(ctx, email))
}

func (r *UserRepository) GetByIDForUpdate(ctx context.Context, id uuid.UUID) (service.User, error) {
	if err := r.requireTx(); err != nil {
		return service.User{}, err
	}
	return user(r.q.LockUserByID(ctx, id))
}

// Caller must hold the normalized email's advisory lock and have verified the OTP.
func (r *UserRepository) GetOrCreateVerified(
	ctx context.Context,
	email string,
) (service.User, error) {
	if err := r.requireTx(); err != nil {
		return service.User{}, err
	}
	if err := r.q.InsertVerifiedUser(ctx, email); err != nil {
		return service.User{}, err
	}
	return user(r.q.LockUserByEmail(ctx, email))
}

func (r *UserRepository) ClaimUsername(
	ctx context.Context,
	userID uuid.UUID,
	username string,
) (service.User, error) {
	u, err := r.q.ClaimUsername(ctx, db.ClaimUsernameParams{ID: userID, Username: &username})
	if uniqueViolation(err) == "users_username_unique_idx" {
		return service.User{}, service.ErrUsernameTaken
	}
	return user(u, err)
}

func (r *UserRepository) UpdateEmail(
	ctx context.Context,
	userID uuid.UUID,
	currentEmail, newEmail string,
) (service.User, error) {
	if err := r.requireTx(); err != nil {
		return service.User{}, err
	}
	u, err := r.q.UpdateUserEmail(
		ctx,
		db.UpdateUserEmailParams{ID: userID, CurrentEmail: currentEmail, NewEmail: newEmail},
	)
	if uniqueViolation(err) == "users_email_unique_idx" {
		return service.User{}, service.ErrEmailTaken
	}
	return user(u, err)
}

func (r *UserRepository) UpdateProfile(
	ctx context.Context,
	userID uuid.UUID,
	update service.ProfileUpdate,
) (service.User, error) {
	if err := r.requireTx(); err != nil {
		return service.User{}, err
	}
	return user(r.q.UpdateUserProfile(ctx, db.UpdateUserProfileParams{
		ID:             userID,
		SetDisplayName: update.DisplayName != nil,
		DisplayName:    emptyToNil(update.DisplayName),
		SetBio:         update.Bio != nil,
		Bio:            emptyToNil(update.Bio),
	}))
}

func (r *UserRepository) Stats(ctx context.Context, userID uuid.UUID) (service.UserStats, error) {
	row, err := r.q.GetUserStats(ctx, userID)
	if err != nil {
		return service.UserStats{}, err
	}
	return service.UserStats{
		TotalCards:  row.TotalCards,
		UniqueCards: row.UniqueCards,
		Friends:     row.Friends,
	}, nil
}

func (r *UserRepository) SetAvatar(
	ctx context.Context,
	userID uuid.UUID,
	key *string,
) (service.User, error) {
	if err := r.requireTx(); err != nil {
		return service.User{}, err
	}
	return user(r.q.SetUserAvatar(ctx, db.SetUserAvatarParams{ID: userID, AvatarObjectKey: key}))
}

func emptyToNil(value *string) *string {
	if value == nil || *value == "" {
		return nil
	}
	return value
}

var _ service.UserRepository = (*UserRepository)(nil)
