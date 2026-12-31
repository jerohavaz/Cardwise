package service

import (
	"context"
	"strings"
	"time"

	"github.com/google/uuid"
)

// RequestEmailChange starts a new operation. Restarting cancels the previous
// operation; the old codes cannot authorize any subsequent operation.
func (s *Service) RequestEmailChange(
	ctx context.Context,
	userID uuid.UUID,
	newEmail string,
) (EmailChangeChallenge, error) {
	newEmail, err := normalizeEmail(newEmail)
	if err != nil {
		return EmailChangeChallenge{}, err
	}
	initial, err := s.GetMe(ctx, userID)
	if err != nil {
		return EmailChangeChallenge{}, err
	}
	if strings.EqualFold(initial.Email, newEmail) {
		return EmailChangeChallenge{}, ErrInvalidEmailChange
	}
	var request EmailChangeRequest
	var challenge AuthChallenge
	var code string
	err = s.tx.WithinTx(ctx, func(r Repositories) error {
		if err := r.Challenges.LockEmails(ctx, initial.Email, newEmail); err != nil {
			return err
		}
		user, err := r.Users.GetByIDForUpdate(ctx, userID)
		if err != nil {
			return err
		}
		if !user.IsActive {
			return ErrAccountDisabled
		}
		if user.Email != initial.Email {
			return ErrInvalidEmailChange
		}
		now := s.now()
		if err := s.checkRequestLimit(
			ctx,
			r.Challenges,
			user.Email,
			PurposeAuthorizeEmailChange,
			now,
		); err != nil {
			return err
		}
		if err := r.EmailChanges.CancelPending(ctx, userID); err != nil {
			return err
		}
		request, err = r.EmailChanges.Create(
			ctx,
			EmailChangeRequest{
				UserID:       userID,
				CurrentEmail: user.Email,
				NewEmail:     newEmail,
				ExpiresAt:    now.Add(s.cfg.EmailChangeTTL),
			},
		)
		if err != nil {
			return err
		}
		challenge, code, err = s.createChallenge(
			ctx,
			r.Challenges,
			user.Email,
			PurposeAuthorizeEmailChange,
			&request.ID,
			now,
		)
		return err
	})
	if err != nil {
		return EmailChangeChallenge{}, err
	}
	if err := s.deliver(ctx, challenge, code); err != nil {
		return EmailChangeChallenge{}, err
	}
	return EmailChangeChallenge{
		EmailChangeRequestID: request.ID,
		Challenge:            s.challengeResponse(challenge),
	}, nil
}

// lockEmailChange establishes a consistent lock order: email advisory locks,
// user row, request row, and finally challenge row. The initial request is only
// used to identify the locks; all mutable state is re-read under lock.
func (s *Service) lockEmailChange(
	ctx context.Context,
	r Repositories,
	userID uuid.UUID,
	initial EmailChangeRequest,
) (EmailChangeRequest, error) {
	if err := r.Challenges.LockEmails(ctx, initial.CurrentEmail, initial.NewEmail); err != nil {
		return EmailChangeRequest{}, err
	}
	user, err := r.Users.GetByIDForUpdate(ctx, userID)
	if err != nil {
		return EmailChangeRequest{}, err
	}
	if !user.IsActive {
		return EmailChangeRequest{}, ErrAccountDisabled
	}
	request, err := r.EmailChanges.GetByIDForUpdate(ctx, initial.ID)
	if err != nil {
		return EmailChangeRequest{}, err
	}
	if request.UserID != userID ||
		request.CurrentEmail != initial.CurrentEmail ||
		request.NewEmail != initial.NewEmail ||
		request.CurrentEmail != user.Email ||
		request.CancelledAt != nil ||
		request.CompletedAt != nil ||
		!request.ExpiresAt.After(s.now()) {
		return EmailChangeRequest{}, ErrInvalidEmailChange
	}
	return request, nil
}

func (s *Service) initialEmailChange(
	ctx context.Context,
	userID, requestID, challengeID uuid.UUID,
	code string,
) (EmailChangeRequest, error) {
	if userID == uuid.Nil {
		return EmailChangeRequest{}, ErrInvalidID
	}
	if requestID == uuid.Nil || challengeID == uuid.Nil || !codePattern.MatchString(code) {
		return EmailChangeRequest{}, ErrInvalidChallenge
	}
	return s.ownEmailChange(ctx, userID, requestID)
}

func (s *Service) ownEmailChange(
	ctx context.Context,
	userID, requestID uuid.UUID,
) (EmailChangeRequest, error) {
	if userID == uuid.Nil || requestID == uuid.Nil {
		return EmailChangeRequest{}, ErrInvalidID
	}
	request, err := s.repos.EmailChanges.GetByID(ctx, requestID)
	if err != nil {
		return EmailChangeRequest{}, err
	}
	if request.UserID != userID {
		return EmailChangeRequest{}, ErrInvalidEmailChange
	}
	return request, nil
}

func (s *Service) boundChallenge(
	ctx context.Context,
	r ChallengeRepository,
	request EmailChangeRequest,
	challengeID uuid.UUID,
	purpose ChallengePurpose,
	email string,
) (AuthChallenge, error) {
	// Reject an unrelated challenge before taking its row lock; otherwise a
	// caller could acquire a row outside the email locks held by this operation.
	matches := func(c AuthChallenge) bool {
		return c.Purpose == purpose &&
			c.Email == email &&
			c.EmailChangeRequestID != nil &&
			*c.EmailChangeRequestID == request.ID
	}
	initial, err := r.GetByID(ctx, challengeID)
	if err != nil {
		return AuthChallenge{}, err
	}
	if !matches(initial) {
		return AuthChallenge{}, ErrInvalidChallenge
	}
	c, err := r.GetByIDForUpdate(ctx, challengeID)
	if err != nil {
		return AuthChallenge{}, err
	}
	if !matches(c) {
		return AuthChallenge{}, ErrInvalidChallenge
	}
	return c, nil
}

func (s *Service) AuthorizeEmailChange(
	ctx context.Context,
	userID, requestID, challengeID uuid.UUID,
	code string,
) (Challenge, error) {
	initial, err := s.initialEmailChange(ctx, userID, requestID, challengeID, code)
	if err != nil {
		return Challenge{}, err
	}
	var next AuthChallenge
	var nextCode string
	var rejected error
	err = s.tx.WithinTx(ctx, func(r Repositories) error {
		request, err := s.lockEmailChange(ctx, r, userID, initial)
		if err != nil {
			return err
		}
		if request.AuthorizedAt != nil {
			return ErrInvalidEmailChange
		}
		c, err := s.boundChallenge(
			ctx,
			r.Challenges,
			request,
			challengeID,
			PurposeAuthorizeEmailChange,
			request.CurrentEmail,
		)
		if err != nil {
			return err
		}
		now := s.now()
		rejected, err = s.verifyCode(ctx, r.Challenges, c, code, now)
		if err != nil || rejected != nil {
			return err
		}
		// Preserve the full lifetime advertised in the next email. Restart if the
		// parent operation is too close to expiry.
		if request.ExpiresAt.Before(now.Add(s.cfg.OTPTTL)) {
			return ErrInvalidEmailChange
		}
		if err := s.checkRequestLimit(
			ctx,
			r.Challenges,
			request.NewEmail,
			PurposeVerifyNewEmail,
			now,
		); err != nil {
			return err
		}
		if err := r.Challenges.Consume(ctx, c.ID, s.cfg.MaxAttempts); err != nil {
			return err
		}
		if err := r.EmailChanges.Authorize(ctx, request.ID, userID); err != nil {
			return err
		}
		next, nextCode, err = s.createChallenge(
			ctx,
			r.Challenges,
			request.NewEmail,
			PurposeVerifyNewEmail,
			&request.ID,
			now,
		)
		return err
	})
	if err != nil {
		return Challenge{}, err
	}
	if rejected != nil {
		return Challenge{}, rejected
	}
	if err := s.deliver(ctx, next, nextCode); err != nil {
		return Challenge{}, err
	}
	return s.challengeResponse(next), nil
}

func (s *Service) ResendEmailChangeCode(
	ctx context.Context,
	userID, requestID uuid.UUID,
) (Challenge, error) {
	initial, err := s.ownEmailChange(ctx, userID, requestID)
	if err != nil {
		return Challenge{}, err
	}
	var next AuthChallenge
	var code string
	err = s.tx.WithinTx(ctx, func(r Repositories) error {
		request, err := s.lockEmailChange(ctx, r, userID, initial)
		if err != nil {
			return err
		}
		now := s.now()
		if request.AuthorizedAt == nil || request.ExpiresAt.Before(now.Add(s.cfg.OTPTTL)) {
			return ErrInvalidEmailChange
		}
		if err := s.checkRequestLimit(
			ctx,
			r.Challenges,
			request.NewEmail,
			PurposeVerifyNewEmail,
			now,
		); err != nil {
			return err
		}
		if err := r.Challenges.InvalidatePendingEmailChange(
			ctx,
			request.ID,
			PurposeVerifyNewEmail,
		); err != nil {
			return err
		}
		next, code, err = s.createChallenge(
			ctx,
			r.Challenges,
			request.NewEmail,
			PurposeVerifyNewEmail,
			&request.ID,
			now,
		)
		return err
	})
	if err != nil {
		return Challenge{}, err
	}
	if err := s.deliver(ctx, next, code); err != nil {
		return Challenge{}, err
	}
	return s.challengeResponse(next), nil
}

func (s *Service) ConfirmEmailChange(
	ctx context.Context,
	userID, requestID, challengeID uuid.UUID,
	code string,
) error {
	initial, err := s.initialEmailChange(ctx, userID, requestID, challengeID, code)
	if err != nil {
		return err
	}
	var rejected error
	err = s.tx.WithinTx(ctx, func(r Repositories) error {
		request, err := s.lockEmailChange(ctx, r, userID, initial)
		if err != nil {
			return err
		}
		if request.AuthorizedAt == nil {
			return ErrInvalidEmailChange
		}
		c, err := s.boundChallenge(
			ctx,
			r.Challenges,
			request,
			challengeID,
			PurposeVerifyNewEmail,
			request.NewEmail,
		)
		if err != nil {
			return err
		}
		rejected, err = s.verifyCode(ctx, r.Challenges, c, code, s.now())
		if err != nil || rejected != nil {
			return err
		}
		if err := r.Challenges.Consume(ctx, c.ID, s.cfg.MaxAttempts); err != nil {
			return err
		}
		if _, err := r.Users.UpdateEmail(
			ctx,
			userID,
			request.CurrentEmail,
			request.NewEmail,
		); err != nil {
			return err
		}
		if err := r.EmailChanges.Complete(ctx, request.ID, userID); err != nil {
			return err
		}
		if err := r.Sessions.RevokeAllSessions(ctx, userID); err != nil {
			return err
		}
		// Existing sign-in codes must not carry over across a change of identity.
		if err := r.Challenges.InvalidatePendingSignIn(ctx, request.CurrentEmail); err != nil {
			return err
		}
		return r.Challenges.InvalidatePendingSignIn(ctx, request.NewEmail)
	})
	if err != nil {
		return err
	}
	if rejected != nil {
		return rejected
	}
	// Best-effort notification after commit. Delivery failure must not make the
	// already-completed account change appear to have failed.
	notifyCtx, cancel := context.WithTimeout(context.WithoutCancel(ctx), 10*time.Second)
	defer cancel()
	if err := s.mailer.SendEmailChanged(notifyCtx, initial.CurrentEmail); err != nil {
		s.log.Warn("email change security notification delivery failed")
	}
	return nil
}
