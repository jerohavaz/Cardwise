package seaweedfs

import (
	"bytes"
	"context"
	"errors"
	"fmt"
	"io"
	"mime"
	"mime/multipart"
	"net/http"
	"net/textproto"
	"net/url"
	"path"
	"strings"

	"cardwise/backend/internal/httpclient"
	"cardwise/backend/internal/storage"
)

type Client struct {
	base string
	http *httpclient.Client
}

func New(client *httpclient.Client, base string) *Client {
	return &Client{base: strings.TrimRight(base, "/"), http: client}
}

func (c *Client) endpoint(key string) (string, error) {
	if key == "" || strings.HasPrefix(key, "/") || path.Clean(key) != key {
		return "", fmt.Errorf("invalid storage key")
	}
	parts := strings.Split(key, "/")
	for i := range parts {
		if parts[i] == ".." || parts[i] == "." {
			return "", fmt.Errorf("invalid storage key")
		}
		parts[i] = url.PathEscape(parts[i])
	}
	return c.base + "/" + strings.Join(parts, "/"), nil
}

// Put stores a file using the filer's multipart upload API.
func (c *Client) Put(ctx context.Context, key, contentType string, data []byte) error {
	endpoint, err := c.endpoint(key)
	if err != nil {
		return err
	}
	var body bytes.Buffer
	writer := multipart.NewWriter(&body)
	header := make(textproto.MIMEHeader)
	header.Set("Content-Disposition", mime.FormatMediaType("form-data", map[string]string{
		"name":     "file",
		"filename": path.Base(key),
	}))
	header.Set("Content-Type", contentType)
	part, err := writer.CreatePart(header)
	if err != nil {
		return err
	}
	if _, err := part.Write(data); err != nil {
		return err
	}
	if err := writer.Close(); err != nil {
		return err
	}
	_, err = c.http.PostData(ctx, endpoint, writer.FormDataContentType(), &body, 1<<20)
	if err != nil {
		return fmt.Errorf("upload %s: %w", key, err)
	}
	return nil
}

// Get opens an object stream. The caller owns the returned reader.
func (c *Client) Get(ctx context.Context, key string) (io.ReadCloser, error) {
	endpoint, err := c.endpoint(key)
	if err != nil {
		return nil, err
	}
	res, err := c.http.GetStream(ctx, endpoint)
	if err != nil {
		var status *httpclient.StatusError
		if errors.As(err, &status) && status.Code == http.StatusNotFound {
			return nil, storage.ErrNotFound
		}
		return nil, fmt.Errorf("read %s: %w", key, err)
	}
	if res.StatusCode != http.StatusOK {
		_ = res.Body.Close()
		return nil, fmt.Errorf("unexpected storage response status %d", res.StatusCode)
	}
	return res.Body, nil
}

func (c *Client) Delete(ctx context.Context, key string) error {
	endpoint, err := c.endpoint(key)
	if err != nil {
		return err
	}
	err = c.http.Delete(ctx, endpoint)
	var status *httpclient.StatusError
	if errors.As(err, &status) && status.Code == http.StatusNotFound {
		return nil
	}
	if err != nil {
		return fmt.Errorf("delete %s: %w", key, err)
	}
	return nil
}
