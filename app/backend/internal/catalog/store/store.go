package store

import (
	"encoding/json"

	"cardwise/backend/internal/catalog/service"
	db "cardwise/backend/internal/database/generated"

	"github.com/jackc/pgx/v5/pgxpool"
)

type Store struct {
	pool *pgxpool.Pool
	q    *db.Queries
}

func NewStore(pool *pgxpool.Pool) *Store { return &Store{pool: pool, q: db.New(pool)} }

// Decode a JSONB projection into a typed domain model, preserving empty slices.
func decodeRows[T any](rows [][]byte, err error) ([]T, error) {
	if err != nil {
		return nil, err
	}
	result := make([]T, 0, len(rows))
	for _, raw := range rows {
		var item T
		if err := json.Unmarshal(raw, &item); err != nil {
			return nil, err
		}
		result = append(result, item)
	}
	return result, nil
}

var _ service.Repository = (*Store)(nil)
