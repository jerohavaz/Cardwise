package schedule

import (
	"testing"
	"time"
)

func TestWindow(t *testing.T) {
	daily, err := Parse("04:00", "UTC")
	if err != nil {
		t.Fatal(err)
	}
	for _, tc := range []struct {
		now, due, next string
	}{
		{"2026-12-07T03:59:59Z", "2026-12-06T04:00:00Z", "2026-12-07T04:00:00Z"},
		{"2026-12-07T04:00:00Z", "2026-12-07T04:00:00Z", "2026-12-08T04:00:00Z"},
		{"2026-12-07T15:30:00Z", "2026-12-07T04:00:00Z", "2026-12-08T04:00:00Z"},
	} {
		now, _ := time.Parse(time.RFC3339, tc.now)
		due, next := daily.Window(now)
		if due.Format(time.RFC3339) != tc.due || next.Format(time.RFC3339) != tc.next {
			t.Fatalf("now=%s due=%s next=%s", now, due, next)
		}
	}
}

func TestDST(t *testing.T) {
	daily, err := Parse("02:30", "Europe/Berlin")
	if err != nil {
		t.Fatal(err)
	}
	for _, tc := range []struct {
		now, due string
	}{
		{"2026-03-29T12:00:00Z", "2026-03-29T01:00:00Z"}, // 02:30 does not exist.
		{"2026-10-25T12:00:00Z", "2026-10-25T00:30:00Z"}, // First 02:30.
	} {
		now, _ := time.Parse(time.RFC3339, tc.now)
		due, next := daily.Window(now)
		if due.UTC().Format(time.RFC3339) != tc.due || !next.After(now) {
			t.Fatalf("now=%s due=%s next=%s", now, due, next)
		}
	}
}

func TestInvalidSchedule(t *testing.T) {
	for _, clock := range []string{"4:00", "24:00", "12:60", ""} {
		if _, err := Parse(clock, "UTC"); err == nil {
			t.Errorf("accepted %q", clock)
		}
	}
	if _, err := Parse("04:00", "invalid/zone"); err == nil {
		t.Fatal("accepted invalid timezone")
	}
}
