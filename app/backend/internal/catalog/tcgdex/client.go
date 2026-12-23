package tcgdex

import (
	"context"
	"errors"
	"fmt"
	"net/http"
	"strconv"
	"strings"
	"time"

	"cardwise/backend/internal/catalog/service"
	"cardwise/backend/internal/httpclient"
)

const BaseURL = "https://api.tcgdex.net/v2"

type Client struct {
	http     *httpclient.Client
	base     string
	interval time.Duration
}

// interval is the minimum delay before each upstream request (including retries).
// Catalog synchronization is sequential and protected by a database lock.
func New(client *httpclient.Client, base string, interval time.Duration) *Client {
	return &Client{http: client, base: strings.TrimRight(base, "/"), interval: interval}
}

func wait(ctx context.Context, delay time.Duration) error {
	if err := ctx.Err(); err != nil {
		return err
	}
	if delay <= 0 {
		return nil
	}
	timer := time.NewTimer(delay)
	defer timer.Stop()
	select {
	case <-ctx.Done():
		return ctx.Err()
	case <-timer.C:
		return nil
	}
}

func retryable(err error) bool {
	var status *httpclient.StatusError
	return !errors.As(err, &status) || status.Code == http.StatusTooManyRequests ||
		status.Code >= 500
}

func retryDelay(err error, attempt int) time.Duration {
	delay := time.Duration(1<<attempt) * time.Second
	var status *httpclient.StatusError
	if errors.As(err, &status) {
		if seconds, e := strconv.Atoi(status.RetryAfter); e == nil && seconds > 0 {
			if seconds > 300 {
				seconds = 300
			}
			delay = time.Duration(seconds) * time.Second
		} else if date, e := http.ParseTime(status.RetryAfter); e == nil {
			remaining := time.Until(date)
			if remaining > 5*time.Minute {
				remaining = 5 * time.Minute
			}
			if remaining > 0 {
				delay = remaining
			}
		}
	}
	return delay
}

func (c *Client) fetch(ctx context.Context, endpoint string, maxBytes int64) ([]byte, error) {
	var last error
	for attempt := 0; attempt < 4; attempt++ {
		if err := wait(ctx, c.interval); err != nil {
			return nil, err
		}
		body, err := c.http.Get(ctx, endpoint, maxBytes)
		if err == nil {
			return body, nil
		}
		last = err
		if ctx.Err() != nil {
			return nil, ctx.Err()
		}
		if !retryable(err) {
			return nil, fmt.Errorf("TCGdex %s: %w", endpoint, err)
		}
		if attempt < 3 {
			if err := wait(ctx, retryDelay(err, attempt)); err != nil {
				return nil, err
			}
		}
	}
	return nil, fmt.Errorf("%w: TCGdex %s: %w", service.ErrSourceUnavailable, endpoint, last)
}

var _ service.Source = (*Client)(nil)
