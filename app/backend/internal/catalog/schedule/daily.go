// Package schedule calculates daily refresh windows in a configured timezone.
package schedule

import (
	"fmt"
	"time"
	_ "time/tzdata" // Include IANA timezone data in the distroless image.
)

type Daily struct {
	hour, minute int
	location     *time.Location
}

func Parse(clock, timezone string) (Daily, error) {
	t, err := time.Parse("15:04", clock)
	if err != nil || t.Format("15:04") != clock {
		return Daily{}, fmt.Errorf("invalid daily time %q (expected HH:MM)", clock)
	}
	if timezone == "" || timezone == "Local" {
		return Daily{}, fmt.Errorf("expected UTC or an IANA timezone")
	}
	loc, err := time.LoadLocation(timezone)
	if err != nil {
		return Daily{}, fmt.Errorf("invalid timezone %q: %w", timezone, err)
	}
	return Daily{hour: t.Hour(), minute: t.Minute(), location: loc}, nil
}

// Window returns the most recent due slot and the next slot, both absolute instants.
// On DST days the first occurrence is used; a missing wall-clock time runs at
// the first valid minute after the gap.
func (d Daily) Window(now time.Time) (due, next time.Time) {
	local := now.In(d.location)
	// Use a UTC calendar date so stepping days is independent of DST.
	day := time.Date(local.Year(), local.Month(), local.Day(), 0, 0, 0, 0, time.UTC)
	today := d.slot(day)
	if now.Before(today) {
		return d.slot(day.AddDate(0, 0, -1)), today
	}
	return today, d.slot(day.AddDate(0, 0, 1))
}

func (d Daily) slot(day time.Time) time.Time {
	start := time.Date(day.Year(), day.Month(), day.Day(), 0, 0, 0, 0, d.location)
	endDay := day.AddDate(0, 0, 1)
	end := time.Date(endDay.Year(), endDay.Month(), endDay.Day(), 0, 0, 0, 0, d.location)
	target := d.hour*60 + d.minute
	for t := start; t.Before(end); t = t.Add(time.Minute) {
		local := t.In(d.location)
		if local.Day() == day.Day() && local.Hour()*60+local.Minute() >= target {
			return t
		}
	}
	return end
}
