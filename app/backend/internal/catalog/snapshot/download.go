package snapshot

import (
	"context"
	"fmt"
	"io"
	"net/http"
	"time"
)

// OpenURL allows HTTPS redirects because GitHub releases redirect to asset
// storage. It deliberately uses an archive-specific timeout, not the short
// timeout or no-redirect policy of the ordinary upstream API client.
func OpenURL(ctx context.Context, endpoint string) (io.ReadCloser, error) {
	client := &http.Client{
		Timeout: 45 * time.Minute,
		CheckRedirect: func(req *http.Request, via []*http.Request) error {
			if req.URL.Scheme != "https" || req.URL.User != nil || len(via) >= 10 {
				return fmt.Errorf("invalid snapshot redirect")
			}
			return nil
		},
	}
	req, err := http.NewRequestWithContext(ctx, http.MethodGet, endpoint, nil)
	if err != nil {
		return nil, err
	}
	if req.URL.Scheme != "https" || req.URL.User != nil || req.URL.Host == "" {
		return nil, fmt.Errorf("snapshot URL must use HTTPS")
	}
	res, err := client.Do(req)
	if err != nil {
		return nil, err
	}
	if res.StatusCode != http.StatusOK || res.ContentLength > maxArchive {
		_ = res.Body.Close()
		return nil, fmt.Errorf("snapshot download rejected: HTTP %d, length %d",
			res.StatusCode, res.ContentLength)
	}
	return res.Body, nil
}
