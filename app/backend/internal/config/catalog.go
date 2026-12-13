package config

import (
	"encoding/hex"
	"fmt"
	"net/url"
	"strconv"
	"strings"
	"time"

	"cardwise/backend/internal/catalog/schedule"
)

type CatalogConfig struct {
	Locales           []string
	SyncEnabled       bool
	Daily             schedule.Daily
	RetryInterval     time.Duration
	RequestsPerSecond int
	FilerURL          string
	SnapshotURL       string
	SnapshotSHA256    string
}

func LoadCatalog() (CatalogConfig, error) {
	// Preserve the old explicit "disabled" setting when no new override is set.
	enabled, err := BoolEnv("CATALOG_SYNC_ENABLED", Env("CATALOG_SYNC_INTERVAL", "") != "0s")
	if err != nil {
		return CatalogConfig{}, err
	}
	daily, err := schedule.Parse(
		Env("CATALOG_SYNC_TIME", "04:00"),
		Env("CATALOG_SYNC_TIMEZONE", "UTC"),
	)
	if err != nil {
		return CatalogConfig{}, fmt.Errorf("catalog schedule: %w", err)
	}
	retry, err := DurationEnv("CATALOG_SYNC_RETRY_INTERVAL", 15*time.Minute)
	if err != nil {
		return CatalogConfig{}, err
	}
	rate, err := strconv.Atoi(Env("CATALOG_REQUESTS_PER_SECOND", "5"))
	if err != nil || rate < 1 || rate > 1000 {
		return CatalogConfig{}, fmt.Errorf("CATALOG_REQUESTS_PER_SECOND must be 1-50")
	}
	var locales []string
	seen := map[string]bool{}
	for _, locale := range strings.Split(Env("CATALOG_LOCALES", "de"), ",") {
		locale = strings.TrimSpace(locale)
		if locale == "" || len(locale) > 20 ||
			strings.Trim(locale, "abcdefghijklmnopqrstuvwxyz0123456789-") != "" ||
			locale == "-" {
			return CatalogConfig{}, fmt.Errorf("invalid catalog locale")
		}
		if !seen[locale] {
			locales = append(locales, locale)
			seen[locale] = true
		}
	}
	filer := Env("SEAWEEDFS_FILER_URL", "http://seaweedfs:8888")
	u, err := url.Parse(filer)
	if err != nil || (u.Scheme != "http" && u.Scheme != "https") || u.Host == "" || u.User != nil ||
		u.RawQuery != "" ||
		u.Fragment != "" {
		return CatalogConfig{}, fmt.Errorf("invalid SEAWEEDFS_FILER_URL")
	}
	snapshotURL := Env("CATALOG_SNAPSHOT_URL", "")
	if snapshotURL != "" {
		u, err := url.Parse(snapshotURL)
		if err != nil || u.Scheme != "https" || u.Host == "" || u.User != nil || u.Fragment != "" {
			return CatalogConfig{}, fmt.Errorf("CATALOG_SNAPSHOT_URL must be an HTTPS URL")
		}
	}
	checksum := Env("CATALOG_SNAPSHOT_SHA256", "")
	if checksum != "" {
		raw, err := hex.DecodeString(checksum)
		if err != nil || len(raw) != 32 {
			return CatalogConfig{}, fmt.Errorf(
				"CATALOG_SNAPSHOT_SHA256 must be a 64-character hex digest",
			)
		}
	}
	return CatalogConfig{
		Locales:           locales,
		SyncEnabled:       enabled,
		Daily:             daily,
		RetryInterval:     retry,
		RequestsPerSecond: rate,
		FilerURL:          filer,
		SnapshotURL:       snapshotURL,
		SnapshotSHA256:    checksum,
	}, nil
}
