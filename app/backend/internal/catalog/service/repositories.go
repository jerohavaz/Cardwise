package service

import (
	"context"
	"encoding/json"
	"io"
	"time"

	"github.com/google/uuid"
)

// Repository is implemented by the catalog store. UpsertCard persists metadata
// and price snapshots atomically; Lock protects the entire synchronization.
type Repository interface {
	GetCard(context.Context, uuid.UUID) (Card, error)
	SearchCards(context.Context, SearchParams) ([]Card, error)
	GetFilters(context.Context, string) (Filters, error)
	GetSetLogo(context.Context, uuid.UUID) (string, error)
	PriceHistory(
		context.Context,
		uuid.UUID,
		*uuid.UUID,
		string,
		int32,
		int32,
	) ([]PriceSnapshot, error)
	UpsertSeries(context.Context, string, json.RawMessage) error
	UpsertSet(context.Context, string, json.RawMessage) error
	UpsertCard(context.Context, string, json.RawMessage) error
	BootstrapComplete(context.Context, string) (bool, error)
	SyncCompleteSince(context.Context, string, time.Time) (bool, error)
	StartSync(context.Context, string) error
	CompleteSync(context.Context, string) error
	PendingAssets(context.Context, string) ([]Asset, error)
	SaveAsset(context.Context, Asset, string) error
	CompleteImages(context.Context, string) error
	Lock(context.Context) (func(), error)
}

// Source supplies full upstream documents and validated card artwork.
type Source interface {
	List(context.Context, string, string) ([]string, error)
	Detail(context.Context, string, string, string) (Document, error)
	Image(context.Context, string) ([]byte, error)
}

type AssetStorage interface {
	Put(context.Context, string, string, []byte) error
	Get(context.Context, string) (io.ReadCloser, error)
}
