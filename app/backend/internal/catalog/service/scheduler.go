package service

import (
	"context"
	"errors"
	"time"

	"cardwise/backend/internal/catalog/schedule"

	"go.uber.org/zap"
)

// Run checks persisted completion on startup and after every scheduled slot.
// The same lock as manual sync protects the due check and the import.
func (s *Service) Run(
	ctx context.Context,
	locales []string,
	daily schedule.Daily,
	retry time.Duration,
) {
	for ctx.Err() == nil {
		due, next := daily.Window(time.Now())
		err := s.sync(ctx, locales, false, &due)
		if ctx.Err() != nil {
			return
		}
		delay := time.Until(next)
		if err != nil {
			if !errors.Is(err, ErrSyncRunning) {
				s.log.Error("catalog synchronization failed; retry scheduled", zap.Error(err))
			}
			delay = retry
		}
		// A long import can cross the next slot. Check again immediately in
		// that case rather than postponing the next run until tomorrow.
		if delay <= 0 {
			continue
		}
		timer := time.NewTimer(delay)
		select {
		case <-ctx.Done():
			timer.Stop()
			return
		case <-timer.C:
		}
	}
}
