package service

import (
	"context"
	"time"

	"github.com/google/uuid"
)

type UserRepository interface {
	GetByID(ctx context.Context, id uuid.UUID) (User, error)
	GetByEmail(ctx context.Context, email string) (User, error)
	GetByIDForUpdate(ctx context.Context, id uuid.UUID) (User, error)
	GetOrCreateVerified(ctx context.Context, email string) (User, error)
	ClaimUsername(ctx context.Context, userID uuid.UUID, username string) (User, error)
	UpdateEmail(ctx context.Context, userID uuid.UUID, currentEmail, newEmail string) (User, error)
	UpdateProfile(ctx context.Context, userID uuid.UUID, update ProfileUpdate) (User, error)
	Stats(ctx context.Context, userID uuid.UUID) (UserStats, error)
	SetAvatar(ctx context.Context, userID uuid.UUID, key *string) (User, error)
}

type SessionRepository interface {
	CreateSession(
		ctx context.Context,
		userID uuid.UUID,
		tokenHash string,
		expiresAt time.Time,
	) error
	RotateSession(
		ctx context.Context,
		oldTokenHash, newTokenHash string,
		expiresAt time.Time,
	) (uuid.UUID, error)
	RevokeSession(ctx context.Context, tokenHash string) error
	RevokeAllSessions(ctx context.Context, userID uuid.UUID) error
}

type ChallengeRepository interface {
	LockEmails(ctx context.Context, emails ...string) error
	Create(ctx context.Context, challenge AuthChallenge) (AuthChallenge, error)
	GetByID(ctx context.Context, id uuid.UUID) (AuthChallenge, error)
	GetByIDForUpdate(ctx context.Context, id uuid.UUID) (AuthChallenge, error)
	CountRecent(ctx context.Context, email string, since time.Time) (int64, error)
	CountRecentGlobalLocked(ctx context.Context, window time.Duration) (int64, error)
	CountRecentFailedAttempts(ctx context.Context, email string, since time.Time) (int64, error)
	LastRequestedAt(ctx context.Context, email string, purpose ChallengePurpose) (*time.Time, error)
	InvalidatePendingSignIn(ctx context.Context, email string) error
	InvalidatePendingEmailChange(
		ctx context.Context,
		requestID uuid.UUID,
		purpose ChallengePurpose,
	) error
	Invalidate(ctx context.Context, id uuid.UUID) error
	RecordFailure(ctx context.Context, id uuid.UUID, maxAttempts int) error
	Consume(ctx context.Context, id uuid.UUID, maxAttempts int) error
}

type EmailChangeRepository interface {
	Create(ctx context.Context, request EmailChangeRequest) (EmailChangeRequest, error)
	GetByID(ctx context.Context, id uuid.UUID) (EmailChangeRequest, error)
	GetByIDForUpdate(ctx context.Context, id uuid.UUID) (EmailChangeRequest, error)
	CancelPending(ctx context.Context, userID uuid.UUID) error
	Authorize(ctx context.Context, id, userID uuid.UUID) error
	Complete(ctx context.Context, id, userID uuid.UUID) error
}

// Repositories are transaction-scoped when passed to WithinTx.
// Do not retain them or start background work with them.
type Repositories struct {
	Users        UserRepository
	Sessions     SessionRepository
	Challenges   ChallengeRepository
	EmailChanges EmailChangeRepository
}

type TransactionManager interface {
	WithinTx(ctx context.Context, fn func(Repositories) error) error
}
