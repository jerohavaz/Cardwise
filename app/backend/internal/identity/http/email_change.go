package identityhttp

import (
	"context"
	"errors"
	"net/http"

	"cardwise/backend/internal/api/middleware"
	identity "cardwise/backend/internal/identity/service"

	"github.com/danielgtaylor/huma/v2"
	"github.com/google/uuid"
	"go.uber.org/zap"
)

type emailChangeInput struct {
	Body struct {
		NewEmail string `json:"new_email" format:"email" maxLength:"254"`
	}
}

type emailChangeOutput struct {
	Body struct {
		EmailChangeRequestID string `json:"email_change_request_id"`
		ChallengeID          string `json:"challenge_id"`
		ExpiresIn            int32  `json:"expires_in"`
		ResendAfter          int32  `json:"resend_after"`
	}
}

type emailChangeCodeInput struct {
	Body struct {
		EmailChangeRequestID string `json:"email_change_request_id" format:"uuid"`
		ChallengeID          string `json:"challenge_id" format:"uuid"`
		Code                 string `json:"code" pattern:"^[0-9]{6}$"`
	}
}

type emailChangeResendInput struct {
	Body struct {
		EmailChangeRequestID string `json:"email_change_request_id" format:"uuid"`
	}
}

func emailChangeCodeError(err error, logger *zap.Logger) error {
	if errors.Is(err, identity.ErrInvalidChallenge) {
		return huma.Error422UnprocessableEntity("invalid or expired code")
	}
	return publicError(err, logger)
}

func registerEmailChange(h huma.API, svc *identity.Service, logger *zap.Logger) {
	huma.Register(h, middleware.RequireAuth(huma.Operation{
		OperationID:   "request-email-change",
		Method:        http.MethodPost,
		Path:          "/v1/users/me/email-change",
		Summary:       "Request email address change",
		Tags:          []string{"Account Security"},
		DefaultStatus: 202,
		Errors:        []int{400, 401, 403, 404, 408, 409, 429, 500, 503, 504},
	}), func(ctx context.Context, in *emailChangeInput) (*emailChangeOutput, error) {
		userID, err := middleware.AuthenticatedUserID(ctx)
		if err != nil {
			return nil, err
		}
		ctx, cancel := context.WithTimeout(ctx, emailTimeout)
		defer cancel()
		result, err := svc.RequestEmailChange(ctx, userID, in.Body.NewEmail)
		if err != nil {
			return nil, publicError(err, logger)
		}
		out := &emailChangeOutput{}
		out.Body.EmailChangeRequestID = result.EmailChangeRequestID.String()
		out.Body.ChallengeID = result.ChallengeID.String()
		out.Body.ExpiresIn = result.ExpiresIn
		out.Body.ResendAfter = result.ResendAfter
		return out, nil
	})

	huma.Register(h, middleware.RequireAuth(huma.Operation{
		OperationID:   "authorize-email-change",
		Method:        http.MethodPost,
		Path:          "/v1/users/me/email-change/authorize",
		Summary:       "Verify current email and send new code",
		Tags:          []string{"Account Security"},
		DefaultStatus: 200,
		Errors:        []int{400, 401, 403, 404, 408, 409, 422, 429, 500, 503, 504},
	}), func(ctx context.Context, in *emailChangeCodeInput) (*challengeOutput, error) {
		userID, err := middleware.AuthenticatedUserID(ctx)
		if err != nil {
			return nil, err
		}
		ctx, cancel := context.WithTimeout(ctx, emailTimeout)
		defer cancel()
		requestID, err := parseChallengeID(in.Body.EmailChangeRequestID)
		if err != nil {
			return nil, emailChangeCodeError(err, logger)
		}
		challengeID, err := parseChallengeID(in.Body.ChallengeID)
		if err != nil {
			return nil, emailChangeCodeError(err, logger)
		}
		result, err := svc.AuthorizeEmailChange(ctx, userID, requestID, challengeID, in.Body.Code)
		if err != nil {
			return nil, emailChangeCodeError(err, logger)
		}
		return &challengeOutput{Body: challengeBody{
			ChallengeID: result.ChallengeID.String(),
			ExpiresIn:   result.ExpiresIn,
			ResendAfter: result.ResendAfter,
		}}, nil
	})

	huma.Register(h, middleware.RequireAuth(huma.Operation{
		OperationID:   "resend-email-change-code",
		Method:        http.MethodPost,
		Path:          "/v1/users/me/email-change/resend",
		Summary:       "Send a new code to the new email",
		Description:   "Only after the current email was verified. The previous code stops working.",
		Tags:          []string{"Account Security"},
		DefaultStatus: 200,
		Errors:        []int{400, 401, 403, 404, 408, 409, 422, 429, 500, 503, 504},
	}), func(ctx context.Context, in *emailChangeResendInput) (*challengeOutput, error) {
		userID, err := middleware.AuthenticatedUserID(ctx)
		if err != nil {
			return nil, err
		}
		ctx, cancel := context.WithTimeout(ctx, emailTimeout)
		defer cancel()
		requestID, err := uuid.Parse(in.Body.EmailChangeRequestID)
		if err != nil {
			return nil, publicError(identity.ErrInvalidID, logger)
		}
		result, err := svc.ResendEmailChangeCode(ctx, userID, requestID)
		if err != nil {
			return nil, publicError(err, logger)
		}
		return &challengeOutput{Body: challengeBody{
			ChallengeID: result.ChallengeID.String(),
			ExpiresIn:   result.ExpiresIn,
			ResendAfter: result.ResendAfter,
		}}, nil
	})

	huma.Register(h, middleware.RequireAuth(huma.Operation{
		OperationID:   "confirm-email-change",
		Method:        http.MethodPost,
		Path:          "/v1/users/me/email-change/confirm",
		Summary:       "Verify new email and complete change",
		Tags:          []string{"Account Security"},
		DefaultStatus: 204,
		Errors:        []int{400, 401, 403, 404, 408, 409, 422, 429, 500, 503, 504},
	}), func(ctx context.Context, in *emailChangeCodeInput) (*struct{}, error) {
		userID, err := middleware.AuthenticatedUserID(ctx)
		if err != nil {
			return nil, err
		}
		ctx, cancel := context.WithTimeout(ctx, emailTimeout)
		defer cancel()
		requestID, err := parseChallengeID(in.Body.EmailChangeRequestID)
		if err != nil {
			return nil, emailChangeCodeError(err, logger)
		}
		challengeID, err := parseChallengeID(in.Body.ChallengeID)
		if err != nil {
			return nil, emailChangeCodeError(err, logger)
		}
		err = svc.ConfirmEmailChange(ctx, userID, requestID, challengeID, in.Body.Code)
		if err != nil {
			return nil, emailChangeCodeError(err, logger)
		}
		return &struct{}{}, nil
	})
}
