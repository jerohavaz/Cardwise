package cataloghttp

import (
	"errors"

	"cardwise/backend/internal/api/response"
	"cardwise/backend/internal/catalog/service"

	"github.com/danielgtaylor/huma/v2"
	"go.uber.org/zap"
)

func publicError(err error, logger *zap.Logger) error {
	if errors.Is(err, service.ErrNotFound) {
		return huma.Error404NotFound("card not found")
	}
	return response.Error(err, logger)
}
