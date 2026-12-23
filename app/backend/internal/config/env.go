// Package config provides simple environment-based configuration.
package config

import (
	"fmt"
	"os"
	"strconv"
	"strings"
	"time"
)

func Env(key, fallback string) string {
	if value := os.Getenv(key); value != "" {
		return value
	}
	return fallback
}

func Required(key string) (string, error) {
	if value := os.Getenv(key); value != "" {
		return value, nil
	}
	return "", fmt.Errorf("%s is required", key)
}

func DurationEnv(key string, fallback time.Duration) (time.Duration, error) {
	value := os.Getenv(key)
	if value == "" {
		return fallback, nil
	}

	duration, err := time.ParseDuration(value)
	if err != nil {
		return 0, fmt.Errorf("parse %s: %w", key, err)
	}
	if duration <= 0 {
		return 0, fmt.Errorf("%s must be positive", key)
	}
	return duration, nil
}

func BoolEnv(key string, fallback bool) (bool, error) {
	value := Env(key, "")
	if value == "" {
		return fallback, nil
	}
	parsed, err := strconv.ParseBool(value)
	if err != nil {
		return false, fmt.Errorf("parse %s: %w", key, err)
	}
	return parsed, nil
}

func intEnv(key string, fallback int64, bitSize int) (int64, error) {
	raw := Env(key, "")
	if raw == "" {
		return fallback, nil
	}

	value, err := strconv.ParseInt(raw, 10, bitSize)
	if err != nil {
		return 0, fmt.Errorf("parse %s: %w", key, err)
	}
	return value, nil
}

type AppEnv string

const (
	PROD        AppEnv = "production"
	DEVELOPMENT AppEnv = "development"
)

func ParseAppEnv(value string) (AppEnv, error) {
	switch env := AppEnv(strings.ToLower(strings.TrimSpace(value))); env {
	case PROD, DEVELOPMENT:
		return env, nil
	default:
		return "", fmt.Errorf("invalid APP_ENV: %q", value)
	}
}

func LoadAppEnv() (AppEnv, error) {
	value, err := Required("APP_ENV")
	if err != nil {
		return "", err
	}
	return ParseAppEnv(value)
}

func (e AppEnv) IsProduction() bool {
	return e == PROD
}

func (e AppEnv) IsDevelopment() bool {
	return e == DEVELOPMENT
}
