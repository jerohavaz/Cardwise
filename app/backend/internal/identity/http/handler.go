package identityhttp

import (
	"time"

	identity "cardwise/backend/internal/identity/service"

	"github.com/danielgtaylor/huma/v2"
	"github.com/go-chi/chi/v5"
	"github.com/google/uuid"
	"go.uber.org/zap"
)

const (
	operationTimeout = 5 * time.Second
	emailTimeout     = 25 * time.Second
)

func Register(h huma.API, r chi.Router, svc *identity.Service, logger *zap.Logger) {
	registerAuth(h, svc, logger)
	registerSession(h, svc, logger)
	registerUser(h, svc, logger)
	registerEmailChange(h, svc, logger)
	registerAvatar(h, r, svc, logger)
}

// Parse external identifiers once, before entering the domain layer.
func parseChallengeID(value string) (uuid.UUID, error) {
	id, err := uuid.Parse(value)
	if err != nil || len(value) != 36 || id == uuid.Nil {
		return uuid.Nil, identity.ErrInvalidChallenge
	}
	return id, nil
}
