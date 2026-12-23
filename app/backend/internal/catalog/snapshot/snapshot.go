package snapshot

import (
	"archive/tar"
	"compress/gzip"
	"context"
	"crypto/sha256"
	"encoding/hex"
	"encoding/json"
	"errors"
	"fmt"
	"io"
	"slices"
	"strings"
	"time"

	"cardwise/backend/internal/catalog/service"
	"cardwise/backend/internal/catalog/store"
	"cardwise/backend/internal/database"

	"github.com/jackc/pgx/v5"
	"github.com/jackc/pgx/v5/pgxpool"
)

type Manager struct {
	pool   *pgxpool.Pool
	assets service.AssetStorage
	store  *store.Store
}

func New(pool *pgxpool.Pool, assets service.AssetStorage) *Manager {
	return &Manager{pool: pool, assets: assets, store: store.NewStore(pool)}
}

func (m *Manager) Empty(ctx context.Context) (bool, error) {
	var empty bool
	err := m.pool.QueryRow(ctx, emptySQL).Scan(&empty)
	return empty, err
}

func (m *Manager) Initialized(ctx context.Context, locales []string) (bool, error) {
	for _, locale := range locales {
		done, err := m.store.BootstrapComplete(ctx, locale)
		if err != nil || !done {
			return false, err
		}
	}
	return true, nil
}

// Export holds the catalog advisory lock while reading metadata and assets.
// The output is an archive stream; diagnostics belong on stderr.
func (m *Manager) Export(ctx context.Context, out io.Writer, locales []string) error {
	unlock, err := m.store.Lock(ctx)
	if err != nil {
		return err
	}
	defer unlock()

	tx, err := m.pool.BeginTx(ctx, pgx.TxOptions{
		IsoLevel: pgx.RepeatableRead, AccessMode: pgx.ReadOnly,
	})
	if err != nil {
		return err
	}
	defer func() {
		cleanup, cancel := context.WithTimeout(context.Background(), 5*time.Second)
		defer cancel()
		_ = tx.Rollback(cleanup)
	}()

	available, err := completedLocales(ctx, tx)
	if err != nil {
		return err
	}
	if err := requireLocales(available, locales); err != nil {
		return err
	}
	keys, err := assetKeys(ctx, tx)
	if err != nil {
		return err
	}
	gz := gzip.NewWriter(out)
	tw := tar.NewWriter(gz)
	meta, err := json.Marshal(manifest{
		Version: formatVersion, CreatedAt: time.Now().UTC(), Locales: available,
	})
	if err != nil {
		return err
	}
	if err := writeEntry(tw, "manifest.json", meta); err != nil {
		return err
	}
	for _, table := range tables {
		buf := &boundedBuffer{limit: maxTable}
		query := "COPY " + table.name + " (" + table.columns + ") TO STDOUT WITH (FORMAT csv)"
		if _, err := tx.Conn().PgConn().CopyTo(ctx, buf, query); err != nil {
			return fmt.Errorf("export %s: %w", table.name, err)
		}
		if err := writeEntry(tw, table.filename(), buf.Bytes()); err != nil {
			return err
		}
	}
	for _, key := range keys {
		if err := ctx.Err(); err != nil {
			return err
		}
		data, err := m.readAsset(ctx, key)
		if err != nil {
			return fmt.Errorf("export %s: %w", key, err)
		}
		if err := writeEntry(tw, key, data); err != nil {
			return err
		}
	}
	if err := tw.Close(); err != nil {
		return err
	}
	if err := gz.Close(); err != nil {
		return err
	}
	return tx.Commit(ctx)
}

func (m *Manager) readAsset(ctx context.Context, key string) ([]byte, error) {
	body, err := m.assets.Get(ctx, key)
	if err != nil {
		return nil, err
	}
	defer func() { _ = body.Close() }()
	data, err := readLimited(body, maxAsset)
	if err != nil {
		return nil, err
	}
	if !isWebP(data) {
		return nil, fmt.Errorf("invalid WebP asset")
	}
	return data, nil
}

// Import only accepts an empty catalog. The database transaction commits after
// the archive, all referenced objects and optional checksum have been verified.
// A retry can safely overwrite objects left by an interrupted import.
func (m *Manager) Import(
	ctx context.Context, in io.Reader, locales []string, checksum string,
) error {
	unlock, err := m.store.Lock(ctx)
	if err != nil {
		return err
	}
	defer unlock()

	return database.WithinTx(ctx, m.pool, func(tx pgx.Tx) error {
		var empty bool
		if err := tx.QueryRow(ctx, emptySQL).Scan(&empty); err != nil {
			return err
		}
		if !empty {
			return fmt.Errorf("snapshot import requires an empty catalog")
		}
		hash := sha256.New()
		limited := &io.LimitedReader{R: in, N: maxArchive + 1}
		stream := io.TeeReader(limited, hash)
		gz, err := gzip.NewReader(stream)
		if err != nil {
			return err
		}
		defer func() { _ = gz.Close() }()
		tr := tar.NewReader(gz)
		meta, err := readManifest(tr)
		if err != nil {
			return err
		}
		if err := requireLocales(meta.Locales, locales); err != nil {
			return err
		}
		for _, table := range tables {
			if _, err := nextEntry(tr, table.filename(), maxTable); err != nil {
				return err
			}
			query := "COPY " + table.name + " (" + table.columns + ") FROM STDIN WITH (FORMAT csv)"
			if _, err := tx.Conn().PgConn().CopyFrom(ctx, tr, query); err != nil {
				return fmt.Errorf("import %s: %w", table.name, err)
			}
		}
		available, err := completedLocales(ctx, tx)
		if err != nil {
			return err
		}
		if !slices.Equal(available, meta.Locales) {
			return fmt.Errorf("snapshot locale manifest does not match catalog data")
		}
		keys, err := assetKeys(ctx, tx)
		if err != nil {
			return err
		}
		for _, key := range keys {
			if err := ctx.Err(); err != nil {
				return err
			}
			if err := m.importAsset(ctx, tr, key); err != nil {
				return fmt.Errorf("import %s: %w", key, err)
			}
		}
		if h, err := tr.Next(); err == nil {
			return fmt.Errorf("unexpected snapshot entry %q", h.Name)
		} else if !errors.Is(err, io.EOF) {
			return fmt.Errorf("read archive end: %w", err)
		}
		// Verify the gzip CRC and reject data after the tar end marker.
		var extra [1]byte
		if n, err := io.ReadFull(gz, extra[:]); n != 0 {
			return fmt.Errorf("unexpected data after snapshot entries")
		} else if !errors.Is(err, io.EOF) {
			return fmt.Errorf("invalid snapshot trailer: %w", err)
		}
		if _, err := io.Copy(io.Discard, stream); err != nil {
			return err
		}
		if limited.N == 0 {
			return fmt.Errorf("snapshot exceeds maximum archive size")
		}
		if checksum != "" && !strings.EqualFold(checksum, hex.EncodeToString(hash.Sum(nil))) {
			return fmt.Errorf("snapshot SHA-256 mismatch")
		}
		return nil
	})
}

func (m *Manager) importAsset(ctx context.Context, r *tar.Reader, key string) error {
	if _, err := nextEntry(r, key, maxAsset); err != nil {
		return err
	}
	data, err := readLimited(r, maxAsset)
	if err != nil {
		return err
	}
	if !isWebP(data) {
		return fmt.Errorf("invalid WebP asset")
	}
	return m.assets.Put(ctx, key, "image/webp", data)
}
