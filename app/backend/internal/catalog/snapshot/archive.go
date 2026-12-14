package snapshot

import (
	"archive/tar"
	"bytes"
	"encoding/json"
	"fmt"
	"io"
	"regexp"
	"time"
)

const (
	formatVersion = 3
	maxManifest   = 64 << 10
	maxTable      = 256 << 20
	maxAsset      = 16 << 20
	maxArchive    = 4 << 30
)

type manifest struct {
	Version   int       `json:"version"`
	CreatedAt time.Time `json:"createdAt"`
	Locales   []string  `json:"locales"`
}

var assetPattern = regexp.MustCompile(
	`^catalog/(cards|sets)/[a-z0-9-]{1,20}/[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}/(low|high|logo)\.webp$`,
)

func validAssetKey(key string) bool {
	match := assetPattern.FindStringSubmatch(key)
	return len(match) == 3 && ((match[1] == "sets") == (match[2] == "logo"))
}

func writeEntry(w *tar.Writer, name string, data []byte) error {
	if err := w.WriteHeader(&tar.Header{
		Name: name, Mode: 0o600, Size: int64(len(data)), Typeflag: tar.TypeReg,
	}); err != nil {
		return err
	}
	_, err := w.Write(data)
	return err
}

func nextEntry(r *tar.Reader, name string, max int64) (*tar.Header, error) {
	h, err := r.Next()
	if err != nil {
		return nil, fmt.Errorf("read %s: %w", name, err)
	}
	if h.Name != name || h.Typeflag != tar.TypeReg || h.Size < 0 || h.Size > max {
		return nil, fmt.Errorf("invalid snapshot entry %q; expected %q", h.Name, name)
	}
	return h, nil
}

func readManifest(r *tar.Reader) (manifest, error) {
	var m manifest
	if _, err := nextEntry(r, "manifest.json", maxManifest); err != nil {
		return m, err
	}
	data, err := readLimited(r, maxManifest)
	if err != nil {
		return m, err
	}
	if err := json.Unmarshal(data, &m); err != nil {
		return m, err
	}
	if m.Version != formatVersion || m.CreatedAt.IsZero() || len(m.Locales) == 0 {
		return m, fmt.Errorf("unsupported or invalid snapshot manifest")
	}
	return m, nil
}

// A table is buffered independently because tar headers require a known size.
// Images are handled one at a time; the full archive is never buffered.
type boundedBuffer struct {
	bytes.Buffer
	limit int
}

func (b *boundedBuffer) Write(p []byte) (int, error) {
	if len(p) > b.limit-b.Len() {
		return 0, fmt.Errorf("snapshot table exceeds %d bytes", b.limit)
	}
	return b.Buffer.Write(p)
}

func readLimited(r io.Reader, limit int64) ([]byte, error) {
	data, err := io.ReadAll(io.LimitReader(r, limit+1))
	if err != nil {
		return nil, err
	}
	if int64(len(data)) > limit {
		return nil, fmt.Errorf("snapshot entry exceeds %d bytes", limit)
	}
	return data, nil
}

func isWebP(data []byte) bool {
	return len(data) >= 12 && string(data[:4]) == "RIFF" && string(data[8:12]) == "WEBP"
}
