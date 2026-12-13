// Package snapshot exports and restores a catalog-only, versioned archive.
package snapshot

import (
	"context"
	"fmt"
	"slices"

	"github.com/jackc/pgx/v5"
)

// Explicit column lists keep the archive independent of generated columns
// (notably catalog_card_prices.observed_on) and exclude all identity data.
type table struct {
	name, columns string
}

var tables = []table{
	{"catalog_series", "id, locale, tcgdex_id, name, fetched_at, created_at, updated_at"},
	{"catalog_sets", "id, locale, tcgdex_id, series_tcgdex_id, name, source_logo_url, " +
		"logo_object_key, logo_synced_at, release_date, fetched_at, created_at, updated_at"},
	{"catalog_cards", "id, locale, tcgdex_id, set_tcgdex_id, local_id, name, source_image_url, " +
		"image_low_object_key, image_high_object_key, image_synced_at, category, rarity, hp, " +
		"types, description, abilities, attacks, effect, cardmarket_reference, cardmarket_product_ids, source_updated_at, is_active, " +
		"fetched_at, created_at, updated_at"},
	{
		"catalog_card_variants",
		"id, card_id, source_key, tcgdex_variant_id, type, subtype, size, foil, stamps, cardmarket_product_id, is_active, fetched_at",
	},
	{
		"catalog_card_prices",
		"id, variant_id, cardmarket_product_id, source_price_key, price_source, resolution, trend, avg30, source_updated_at, fetched_at",
	},
	{"catalog_bootstrap_state", "locale, started_at, completed_at, last_sync_started_at, " +
		"last_sync_completed_at"},
}

func (t table) filename() string { return "data/" + t.name + ".csv" }

const emptySQL = `SELECT NOT (
    EXISTS (SELECT 1 FROM catalog_series)
    OR EXISTS (SELECT 1 FROM catalog_sets)
    OR EXISTS (SELECT 1 FROM catalog_cards)
    OR EXISTS (SELECT 1 FROM catalog_card_variants)
    OR EXISTS (SELECT 1 FROM catalog_card_prices)
    OR EXISTS (SELECT 1 FROM catalog_bootstrap_state)
)`

// completedLocales rejects incomplete imports and validates that all metadata
// locales have a successful bootstrap and actual card data.
func completedLocales(ctx context.Context, tx pgx.Tx) ([]string, error) {
	rows, err := tx.Query(ctx, `
        SELECT locale FROM catalog_bootstrap_state
        WHERE completed_at IS NOT NULL
          AND EXISTS (SELECT 1 FROM catalog_cards c WHERE c.locale = catalog_bootstrap_state.locale)
        ORDER BY locale
    `)
	if err != nil {
		return nil, err
	}
	locales, err := pgx.CollectRows(rows, pgx.RowTo[string])
	if err != nil {
		return nil, err
	}
	var incomplete bool
	err = tx.QueryRow(ctx, `
        SELECT EXISTS (
            SELECT locale FROM catalog_bootstrap_state
            UNION SELECT locale FROM catalog_series
            UNION SELECT locale FROM catalog_sets
            UNION SELECT locale FROM catalog_cards
            EXCEPT SELECT locale FROM catalog_bootstrap_state
                   WHERE completed_at IS NOT NULL
                     AND EXISTS (SELECT 1 FROM catalog_cards c
                                 WHERE c.locale = catalog_bootstrap_state.locale)
        )
    `).Scan(&incomplete)
	if err != nil {
		return nil, err
	}
	if incomplete || len(locales) == 0 {
		return nil, fmt.Errorf("snapshot requires a completed, non-empty catalog")
	}
	slices.Sort(locales)
	return locales, nil
}

func requireLocales(available, required []string) error {
	for _, locale := range required {
		if !slices.Contains(available, locale) {
			return fmt.Errorf("snapshot does not contain completed locale %q", locale)
		}
	}
	return nil
}

func assetKeys(ctx context.Context, tx pgx.Tx) ([]string, error) {
	rows, err := tx.Query(ctx, `
        SELECT logo_object_key AS key FROM catalog_sets WHERE logo_object_key IS NOT NULL
        UNION SELECT image_low_object_key FROM catalog_cards WHERE image_low_object_key IS NOT NULL
        UNION SELECT image_high_object_key FROM catalog_cards WHERE image_high_object_key IS NOT NULL
        ORDER BY key
    `)
	if err != nil {
		return nil, err
	}
	keys, err := pgx.CollectRows(rows, pgx.RowTo[string])
	if err != nil {
		return nil, err
	}
	for _, key := range keys {
		if !validAssetKey(key) {
			return nil, fmt.Errorf("invalid catalog asset key %q", key)
		}
	}
	slices.Sort(keys)
	return keys, nil
}
