package store

import (
	"context"
	"time"

	"cardwise/backend/internal/catalog/service"
	db "cardwise/backend/internal/database/generated"
)

// Session locks must use the same dedicated connection until unlocked.
func (s *Store) Lock(ctx context.Context) (func(), error) {
	conn, err := s.pool.Acquire(ctx)
	if err != nil {
		return nil, err
	}
	q := db.New(conn)
	locked, err := q.TryCatalogLock(ctx)
	if err != nil {
		// The server may have acquired the lock despite a canceled query.
		cleanup, cancel := context.WithTimeout(context.Background(), 5*time.Second)
		defer cancel()
		_ = conn.Hijack().Close(cleanup)
		return nil, err
	}
	if !locked {
		conn.Release()
		return nil, service.ErrSyncRunning
	}
	return func() {
		cleanup, cancel := context.WithTimeout(context.Background(), 5*time.Second)
		defer cancel()
		ok, err := q.ReleaseCatalogLock(cleanup)
		if err != nil || !ok {
			_ = conn.Hijack().Close(cleanup)
			return
		}
		conn.Release()
	}, nil
}
