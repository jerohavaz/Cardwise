// Package httpclient provides a reusable, bounded outbound HTTP client.
package httpclient

import (
	"bytes"
	"context"
	"encoding/json"
	"fmt"
	"io"
	"math"
	"net/http"
	"time"
)

type Client struct{ http *http.Client }

func New() *Client {
	return &Client{http: &http.Client{
		Timeout:       45 * time.Second,
		CheckRedirect: func(_ *http.Request, _ []*http.Request) error { return http.ErrUseLastResponse },
	}}
}

// StatusError preserves the HTTP status and Retry-After header for callers.
type StatusError struct {
	Code       int
	RetryAfter string
}

func (e *StatusError) Error() string { return fmt.Sprintf("upstream HTTP status %d", e.Code) }

// Get reads a successful response up to maxBytes and closes its body.
func (c *Client) Get(ctx context.Context, endpoint string, maxBytes int64) ([]byte, error) {
	return c.read(ctx, http.MethodGet, endpoint, "", nil, maxBytes)
}

func (c *Client) Post(ctx context.Context, endpoint string, maxBytes int64) ([]byte, error) {
	return c.PostData(ctx, endpoint, "", nil, maxBytes)
}

func (c *Client) PostData(
	ctx context.Context,
	endpoint, contentType string,
	body io.Reader,
	maxBytes int64,
) ([]byte, error) {
	return c.read(ctx, http.MethodPost, endpoint, contentType, body, maxBytes)
}

func (c *Client) PostJSON(
	ctx context.Context,
	endpoint string,
	data any,
	maxBytes int64,
) ([]byte, error) {
	body, err := json.Marshal(data)
	if err != nil {
		return nil, fmt.Errorf("encode request: %w", err)
	}
	return c.PostData(ctx, endpoint, "application/json", bytes.NewReader(body), maxBytes)
}

// GetStream returns a successful response. The caller must close its body.
func (c *Client) GetStream(ctx context.Context, endpoint string) (*http.Response, error) {
	return c.do(ctx, http.MethodGet, endpoint, "", nil)
}

func (c *Client) Delete(ctx context.Context, endpoint string) error {
	res, err := c.do(ctx, http.MethodDelete, endpoint, "", nil)
	if err != nil {
		return err
	}
	defer func() { _ = res.Body.Close() }()
	_, _ = io.Copy(io.Discard, io.LimitReader(res.Body, 4096))
	return nil
}

func (c *Client) do(
	ctx context.Context,
	method, endpoint, contentType string,
	body io.Reader,
) (*http.Response, error) {
	req, err := http.NewRequestWithContext(ctx, method, endpoint, body)
	if err != nil {
		return nil, err
	}
	if contentType != "" {
		req.Header.Set("Content-Type", contentType)
	}
	res, err := c.http.Do(req)
	if err != nil {
		return nil, err
	}
	if res.StatusCode >= 200 && res.StatusCode < 300 {
		return res, nil
	}
	defer func() { _ = res.Body.Close() }()
	_, _ = io.Copy(io.Discard, io.LimitReader(res.Body, 4096))
	return nil, &StatusError{Code: res.StatusCode, RetryAfter: res.Header.Get("Retry-After")}
}

func (c *Client) read(
	ctx context.Context,
	method, endpoint, contentType string,
	body io.Reader,
	maxBytes int64,
) ([]byte, error) {
	if maxBytes <= 0 || maxBytes == math.MaxInt64 {
		return nil, fmt.Errorf("invalid response size limit")
	}
	res, err := c.do(ctx, method, endpoint, contentType, body)
	if err != nil {
		return nil, err
	}
	defer func() { _ = res.Body.Close() }()
	data, err := io.ReadAll(io.LimitReader(res.Body, maxBytes+1))
	if err != nil {
		return nil, err
	}
	if int64(len(data)) > maxBytes {
		return nil, fmt.Errorf("upstream response exceeds %d bytes", maxBytes)
	}
	return data, nil
}
