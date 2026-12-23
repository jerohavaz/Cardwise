package seaweedfs

import (
	"context"
	"errors"
	"io"
	"net/http"
	"net/http/httptest"
	"testing"

	"cardwise/backend/internal/httpclient"
	"cardwise/backend/internal/storage"
)

func TestPutAndGet(t *testing.T) {
	server := httptest.NewServer(http.HandlerFunc(func(w http.ResponseWriter, r *http.Request) {
		if r.URL.Path == "/missing" {
			http.NotFound(w, r)
			return
		}
		if r.URL.Path != "/catalog/example.webp" {
			t.Errorf("path=%s", r.URL.Path)
		}
		if r.Method == http.MethodPost {
			reader, err := r.MultipartReader()
			if err != nil {
				t.Error(err)
				http.Error(w, "bad multipart", 400)
				return
			}
			part, err := reader.NextPart()
			if err != nil {
				t.Error(err)
				http.Error(w, "bad part", 400)
				return
			}
			defer func() {
				if err := part.Close(); err != nil {
					t.Errorf("close: %v", err)
				}
			}()
			data, err := io.ReadAll(part)
			if err != nil || string(data) != "test image" ||
				part.FileName() != "example.webp" || part.Header.Get("Content-Type") != "image/webp" {
				t.Errorf(
					"data=%s err=%v filename=%s type=%s",
					data, err, part.FileName(), part.Header.Get("Content-Type"),
				)
			}
			w.WriteHeader(http.StatusCreated)
			return
		}
		_, _ = w.Write([]byte("test image"))
	}))
	defer server.Close()
	c := New(httpclient.New(), server.URL)
	ctx := context.Background()
	if err := c.Put(ctx, "catalog/example.webp", "image/webp", []byte("test image")); err != nil {
		t.Fatal(err)
	}
	body, err := c.Get(ctx, "catalog/example.webp")
	if err != nil {
		t.Fatal(err)
	}
	defer func() {
		if err := body.Close(); err != nil {
			t.Errorf("close: %v", err)
		}
	}()
	data, err := io.ReadAll(body)
	if err != nil || string(data) != "test image" {
		t.Fatalf("data=%s err=%v", data, err)
	}
	if _, err := c.Get(ctx, "missing"); !errors.Is(err, storage.ErrNotFound) {
		t.Fatalf("expected missing object, got %v", err)
	}
	if _, err := c.Get(ctx, "../secret"); err == nil {
		t.Fatal("accepted invalid key")
	}
}
