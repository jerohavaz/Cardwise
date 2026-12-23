package snapshot

import (
	"archive/tar"
	"bytes"
	"testing"
)

func TestAssetKey(t *testing.T) {
	id := "12345678-1234-1234-1234-123456789abc"
	for _, key := range []string{
		"catalog/cards/de/" + id + "/low.webp",
		"catalog/sets/de/" + id + "/logo.webp",
	} {
		if !validAssetKey(key) {
			t.Errorf("rejected %s", key)
		}
	}
	for _, key := range []string{
		"../../private",
		"catalog/cards/de/" + id + "/logo.webp",
		"catalog/sets/de/" + id + "/high.webp",
		"catalog/cards/de/" + id + "/../../low.webp",
	} {
		if validAssetKey(key) {
			t.Errorf("accepted %s", key)
		}
	}
}

func TestArchiveEntryLimit(t *testing.T) {
	var buf bytes.Buffer
	w := tar.NewWriter(&buf)
	if err := writeEntry(w, "manifest.json", []byte("test")); err != nil {
		t.Fatal(err)
	}
	if err := w.Close(); err != nil {
		t.Fatal(err)
	}
	if _, err := nextEntry(
		tar.NewReader(bytes.NewReader(buf.Bytes())),
		"manifest.json",
		3,
	); err == nil {
		t.Fatal("accepted oversized archive entry")
	}
}

func TestRejectLegacySnapshotManifest(t *testing.T) {
	var buf bytes.Buffer
	w := tar.NewWriter(&buf)
	if err := writeEntry(
		w,
		"manifest.json",
		[]byte(`{"version":2,"createdAt":"2026-01-01T00:00:00Z","locales":["de"]}`),
	); err != nil {
		t.Fatal(err)
	}
	if err := w.Close(); err != nil {
		t.Fatal(err)
	}
	if _, err := readManifest(tar.NewReader(&buf)); err == nil {
		t.Fatal("accepted obsolete snapshot format")
	}
}
