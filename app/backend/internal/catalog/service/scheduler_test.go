package service

import (
	"context"
	"encoding/json"
	"errors"
	"testing"
	"time"

	"go.uber.org/zap"
)

type scheduleRepo struct {
	Repository
	completed map[string]time.Time
	starts    map[string]int
	now       time.Time
	locked    bool
}

func (r *scheduleRepo) Lock(context.Context) (func(), error) {
	if r.locked {
		return nil, ErrSyncRunning
	}
	r.locked = true
	return func() { r.locked = false }, nil
}

func (r *scheduleRepo) BootstrapComplete(_ context.Context, locale string) (bool, error) {
	return !r.completed[locale].IsZero(), nil
}

func (r *scheduleRepo) SyncCompleteSince(
	_ context.Context,
	locale string,
	since time.Time,
) (bool, error) {
	return !r.completed[locale].Before(since), nil
}

func (r *scheduleRepo) StartSync(_ context.Context, locale string) error {
	r.starts[locale]++
	return nil
}

func (r *scheduleRepo) CompleteSync(_ context.Context, locale string) error {
	r.completed[locale] = r.now
	return nil
}

func (r *scheduleRepo) UpsertSeries(context.Context, string, json.RawMessage) error {
	return nil
}

func (r *scheduleRepo) UpsertSet(context.Context, string, json.RawMessage) error {
	return nil
}

func (r *scheduleRepo) UpsertCard(context.Context, string, json.RawMessage) error {
	return nil
}

type scheduleSource struct {
	Source
	failLocale string
}

func (s *scheduleSource) List(_ context.Context, locale, resource string) ([]string, error) {
	if s.failLocale == locale {
		return nil, errors.New("upstream unavailable")
	}
	return []string{resource + "-1"}, nil
}

func (s *scheduleSource) Detail(_ context.Context, _, resource, id string) (Document, error) {
	doc := Document{ID: id, Payload: json.RawMessage(`{}`)}
	if resource == "sets" {
		doc.CardIDs = []string{"card-1"}
	}
	return doc, nil
}

func TestBootstrapAndScheduledCatchup(t *testing.T) {
	ctx := context.Background()
	due := time.Date(2026, 12, 7, 4, 0, 0, 0, time.UTC)
	repo := &scheduleRepo{
		completed: map[string]time.Time{},
		starts:    map[string]int{},
		now:       due.Add(time.Hour),
	}
	source := &scheduleSource{}
	svc := New(repo, source, nil, zap.NewNop())
	locales := []string{"de"}
	if err := svc.Sync(ctx, locales, false); err != nil {
		t.Fatal(err)
	}
	// A restart after a successful initial import should not import again.
	svc = New(repo, source, nil, zap.NewNop())
	if err := svc.sync(ctx, locales, false, &due); err != nil {
		t.Fatal(err)
	}
	if repo.starts["de"] != 1 {
		t.Fatalf("repeated successful bootstrap: %v", repo.starts)
	}
	// Three days of downtime require one catch-up, not three historical imports.
	later := due.AddDate(0, 0, 3)
	repo.now = later.Add(time.Hour)
	if err := svc.sync(ctx, locales, false, &later); err != nil {
		t.Fatal(err)
	}
	if repo.starts["de"] != 2 || !repo.completed["de"].Equal(repo.now) {
		t.Fatalf("catch-up not recorded: starts=%v completed=%v", repo.starts, repo.completed)
	}
	// Manual refresh bypasses the due check.
	if err := svc.Sync(ctx, locales, true); err != nil {
		t.Fatal(err)
	}
	if repo.starts["de"] != 3 {
		t.Fatalf("manual refresh skipped: %v", repo.starts)
	}
}

func TestInitialImportBeforeCutoff(t *testing.T) {
	ctx := context.Background()
	due := time.Date(2026, 12, 7, 4, 0, 0, 0, time.UTC)
	repo := &scheduleRepo{
		completed: map[string]time.Time{},
		starts:    map[string]int{},
		now:       due.Add(-time.Hour),
	}
	svc := New(repo, &scheduleSource{}, nil, zap.NewNop())
	if err := svc.Sync(ctx, []string{"de"}, false); err != nil {
		t.Fatal(err)
	}
	repo.now = due
	if err := svc.sync(ctx, []string{"de"}, false, &due); err != nil {
		t.Fatal(err)
	}
	if repo.starts["de"] != 2 {
		t.Fatalf("today's scheduled import was skipped: %v", repo.starts)
	}
}

func TestFailedLocaleRetriesWithoutRepeatingSuccess(t *testing.T) {
	ctx := context.Background()
	due := time.Date(2026, 12, 7, 4, 0, 0, 0, time.UTC)
	repo := &scheduleRepo{
		completed: map[string]time.Time{},
		starts:    map[string]int{},
		now:       due.Add(time.Hour),
	}
	source := &scheduleSource{failLocale: "de"}
	svc := New(repo, source, nil, zap.NewNop())
	locales := []string{"de", "en"}
	if err := svc.sync(ctx, locales, false, &due); err == nil {
		t.Fatal("expected failed locale")
	}
	if !repo.completed["de"].IsZero() || repo.completed["en"].IsZero() || repo.locked {
		t.Fatalf("incorrect completion or lock state: %+v", repo)
	}
	source.failLocale = ""
	if err := svc.sync(ctx, locales, false, &due); err != nil {
		t.Fatal(err)
	}
	if repo.starts["de"] != 2 || repo.starts["en"] != 1 {
		t.Fatalf("unexpected attempt counts: %v", repo.starts)
	}
}
