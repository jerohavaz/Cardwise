package config

import (
	"testing"
	"time"
)

func TestCatalogConfig(t *testing.T) {
	t.Setenv("CATALOG_LOCALES", "en,de,en")
	t.Setenv("CATALOG_SYNC_ENABLED", "")
	t.Setenv("CATALOG_SYNC_INTERVAL", "")
	t.Setenv("CATALOG_SYNC_TIME", "04:00")
	t.Setenv("CATALOG_SYNC_TIMEZONE", "UTC")
	t.Setenv("CATALOG_SYNC_RETRY_INTERVAL", "15m")
	t.Setenv("CATALOG_REQUESTS_PER_SECOND", "5")
	t.Setenv("SEAWEEDFS_FILER_URL", "http://seaweedfs:8888")
	t.Setenv("CATALOG_SNAPSHOT_URL", "")
	t.Setenv("CATALOG_SNAPSHOT_SHA256", "")
	cfg, err := LoadCatalog()
	if err != nil || len(cfg.Locales) != 2 || !cfg.SyncEnabled ||
		cfg.RetryInterval != 15*time.Minute || cfg.RequestsPerSecond != 5 {
		t.Fatalf("cfg=%+v err=%v", cfg, err)
	}
	t.Setenv("CATALOG_SYNC_INTERVAL", "0s")
	if cfg, err := LoadCatalog(); err != nil || cfg.SyncEnabled {
		t.Fatalf("legacy disabled: cfg=%+v err=%v", cfg, err)
	}
	t.Setenv("CATALOG_SYNC_ENABLED", "true")
	if cfg, err := LoadCatalog(); err != nil || !cfg.SyncEnabled {
		t.Fatalf("explicit override: cfg=%+v err=%v", cfg, err)
	}
	t.Setenv("CATALOG_SYNC_ENABLED", "false")
	if cfg, err := LoadCatalog(); err != nil || cfg.SyncEnabled {
		t.Fatalf("disabled: cfg=%+v err=%v", cfg, err)
	}
	for _, tc := range []struct{ key, value string }{
		{"CATALOG_SYNC_ENABLED", "maybe"},
		{"CATALOG_SYNC_TIME", "26:00"},
		{"CATALOG_SYNC_TIMEZONE", "Mars/Olympus"},
		{"CATALOG_SYNC_RETRY_INTERVAL", "0s"},
		{"CATALOG_REQUESTS_PER_SECOND", "0"},
		{"CATALOG_SNAPSHOT_URL", "http://github.com/example"},
		{"CATALOG_SNAPSHOT_SHA256", "invalid"},
	} {
		t.Run(tc.key, func(t *testing.T) {
			t.Setenv(tc.key, tc.value)
			if _, err := LoadCatalog(); err == nil {
				t.Fatal("accepted invalid configuration")
			}
		})
	}
}
