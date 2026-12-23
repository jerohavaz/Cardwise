package httpclient

import (
	"context"
	"errors"
	"io"
	"net/http"
	"net/http/httptest"
	"strings"
	"testing"
)

func TestRead(t *testing.T) {
	server := httptest.NewServer(http.HandlerFunc(func(w http.ResponseWriter, r *http.Request) {
		switch r.URL.Path {
		case "/rate":
			w.Header().Set("Retry-After", "2")
			w.WriteHeader(http.StatusTooManyRequests)
		case "/redirect":
			http.Redirect(w, r, "/ok", http.StatusFound)
		default:
			_, _ = w.Write([]byte("hello"))
		}
	}))
	defer server.Close()
	c := New()
	ctx := context.Background()
	body, err := c.Get(ctx, server.URL+"/ok", 5)
	if err != nil || string(body) != "hello" {
		t.Fatalf("body=%q err=%v", body, err)
	}
	if _, err := c.Get(ctx, server.URL+"/ok", 4); err == nil {
		t.Fatal("oversized response accepted")
	}
	for _, tc := range []struct {
		path string
		code int
	}{
		{"/rate", 429}, {"/redirect", 302},
	} {
		_, err := c.Get(ctx, server.URL+tc.path, 100)
		var status *StatusError
		if !errors.As(err, &status) || status.Code != tc.code {
			t.Fatalf("expected HTTP %d, got %v", tc.code, err)
		}
	}
}

func TestPostMethodsAndStream(t *testing.T) {
	server := httptest.NewServer(http.HandlerFunc(func(w http.ResponseWriter, r *http.Request) {
		switch r.URL.Path {
		case "/empty":
			if r.Method != http.MethodPost {
				t.Errorf("method=%s", r.Method)
			}
		case "/data":
			if r.Method != http.MethodPost || r.Header.Get("Content-Type") != "text/plain" {
				t.Errorf("unexpected data request")
			}
			body, err := io.ReadAll(r.Body)
			if err != nil || string(body) != "hello" {
				t.Errorf("body=%q err=%v", body, err)
			}
		case "/json":
			if r.Method != http.MethodPost || r.Header.Get("Content-Type") != "application/json" {
				t.Errorf("unexpected json request")
			}
			body, err := io.ReadAll(r.Body)
			if err != nil || string(body) != `{"name":"Pikachu"}` {
				t.Errorf("body=%q err=%v", body, err)
			}
		case "/missing":
			http.NotFound(w, r)
			return
		}
		_, _ = w.Write([]byte("ok"))
	}))
	defer server.Close()
	c := New()
	ctx := context.Background()
	if _, err := c.Post(ctx, server.URL+"/empty", 10); err != nil {
		t.Fatal(err)
	}
	if _, err := c.PostData(
		ctx, server.URL+"/data", "text/plain", strings.NewReader("hello"), 10,
	); err != nil {
		t.Fatal(err)
	}
	if _, err := c.PostJSON(
		ctx, server.URL+"/json", map[string]string{"name": "Pikachu"}, 10,
	); err != nil {
		t.Fatal(err)
	}
	res, err := c.GetStream(ctx, server.URL+"/empty-stream")
	if err != nil {
		t.Fatal(err)
	}
	defer func() {
		if err := res.Body.Close(); err != nil {
			t.Errorf("close: %v", err)
		}
	}()
	body, err := io.ReadAll(res.Body)
	if err != nil || string(body) != "ok" {
		t.Fatalf("body=%q err=%v", body, err)
	}
	missing, err := c.GetStream(ctx, server.URL+"/missing")
	if err == nil {
		if closeErr := missing.Body.Close(); closeErr != nil {
			t.Errorf("close unexpected response: %v", closeErr)
		}
		t.Fatal("expected status error")
	}
	var status *StatusError
	if !errors.As(err, &status) || status.Code != http.StatusNotFound {
		t.Fatalf("expected HTTP 404, got %v", err)
	}
}

func TestCancellation(t *testing.T) {
	c := New()
	ctx, cancel := context.WithCancel(context.Background())
	cancel()
	if _, err := c.Get(ctx, "http://localhost:1", 100); !errors.Is(err, context.Canceled) {
		t.Fatalf("expected cancellation, got %v", err)
	}
}
