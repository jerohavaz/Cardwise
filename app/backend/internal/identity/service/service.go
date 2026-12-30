package service

import (
	"context"
	"errors"
	"fmt"
	"time"

	"github.com/google/uuid"
	"go.uber.org/zap"
)

// Sender is the delivery contract implemented by SMTP and development mailers.
type Sender interface {
	SendSignInCode(ctx context.Context, recipient, code string, expiresInMinutes int) error
	SendEmailChangeAuthorizationCode(
		ctx context.Context,
		recipient, code string,
		expiresInMinutes int,
	) error
	SendNewEmailVerificationCode(
		ctx context.Context,
		recipient, code string,
		expiresInMinutes int,
	) error
	SendEmailChanged(ctx context.Context, previousEmail string) error
}

// TokenSigner is implemented by the existing token.Signer.
type TokenSigner interface {
	Issue(userID uuid.UUID) (string, error)
}

type Service struct {
	repos   Repositories
	tx      TransactionManager
	mailer  Sender
	signer  TokenSigner
	avatars AvatarStorage
	cfg     Config
	log     *zap.Logger
	now     func() time.Time
}

func New(
	repos Repositories,
	tx TransactionManager,
	sender Sender,
	signer TokenSigner,
	avatars AvatarStorage,
	cfg Config,
	logger *zap.Logger,
) (*Service, error) {
	if err := cfg.Validate(); err != nil {
		return nil, fmt.Errorf("invalid identity configuration: %w", err)
	}
	if repos.Users == nil ||
		repos.Sessions == nil ||
		repos.Challenges == nil ||
		repos.EmailChanges == nil ||
		tx == nil ||
		sender == nil ||
		signer == nil ||
		logger == nil {
		return nil, errors.New("identity service dependencies are required")
	}
	// Copy secret to avoid accidental mutation by the caller.
	cfg.OTPSecret = append([]byte(nil), cfg.OTPSecret...)
	return &Service{
		repos:   repos,
		tx:      tx,
		mailer:  sender,
		signer:  signer,
		avatars: avatars,
		cfg:     cfg,
		log:     logger.Named("identity.service"),
		now:     func() time.Time { return time.Now().UTC() },
	}, nil
}
