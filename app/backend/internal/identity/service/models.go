package service

import (
	"time"

	"github.com/google/uuid"
)

type AuthTokens struct {
	AccessToken  string
	RefreshToken string
}

type AuthResult struct {
	AuthTokens
	OnboardingRequired bool
}

type Challenge struct {
	ChallengeID uuid.UUID
	ExpiresIn   int32 // seconds
	ResendAfter int32 // seconds
}

type EmailChangeChallenge struct {
	EmailChangeRequestID uuid.UUID
	Challenge
}

type User struct {
	ID              uuid.UUID
	Email           string
	Username        *string
	DisplayName     *string
	Bio             *string
	AvatarKey       *string
	IsActive        bool
	EmailVerifiedAt time.Time
	CreatedAt       time.Time
	UpdatedAt       time.Time
}

func (u User) RequiresOnboarding() bool { return u.Username == nil }

type UserStats struct {
	TotalCards  int64
	UniqueCards int64
	Friends     int64
}

type ProfileUpdate struct {
	DisplayName *string
	Bio         *string
}

type ChallengePurpose string

const (
	PurposeSignIn               ChallengePurpose = "sign_in"
	PurposeAuthorizeEmailChange ChallengePurpose = "authorize_email_change"
	PurposeVerifyNewEmail       ChallengePurpose = "verify_new_email"
)

type AuthChallenge struct {
	ID                   uuid.UUID
	Email                string
	Purpose              ChallengePurpose
	EmailChangeRequestID *uuid.UUID
	CodeMAC              []byte
	FailedAttempts       int
	ExpiresAt            time.Time
	ConsumedAt           *time.Time
	InvalidatedAt        *time.Time
	CreatedAt            time.Time
}

type EmailChangeRequest struct {
	ID           uuid.UUID
	UserID       uuid.UUID
	CurrentEmail string
	NewEmail     string
	AuthorizedAt *time.Time
	CompletedAt  *time.Time
	CancelledAt  *time.Time
	ExpiresAt    time.Time
	CreatedAt    time.Time
}
