package config

import (
	"errors"
	"fmt"
	"strings"
	"time"

	identityservice "cardwise/backend/internal/identity/service"
)

type Config struct {
	// Application
	AppEnv      AppEnv
	HTTPAddr    string
	DocsEnabled bool

	// Database
	DatabaseURL string

	// JWT signing
	JWTKeyPath   string
	JWTIssuer    string
	JWTAudience  string
	JWTAccessTTL time.Duration

	// Identity policies
	Identity identityservice.Config

	// SMTP (production only)
	SMTP SMTPConfig
}

func LoadServe() (Config, error) {
	appEnv, err := LoadAppEnv()
	if err != nil {
		return Config{}, err
	}

	docsEnabled, err := BoolEnv("API_DOCS_ENABLED", appEnv.IsDevelopment())
	if err != nil {
		return Config{}, err
	}

	databaseURL, err := LoadDatabaseURL()
	if err != nil {
		return Config{}, err
	}

	keyPath, err := Required("JWT_KEY_PATH")
	if err != nil {
		return Config{}, err
	}

	accessTTL, err := DurationEnv(
		"JWT_ACCESS_TTL",
		15*time.Minute,
	)
	if err != nil {
		return Config{}, err
	}

	identity, err := loadIdentity()
	if err != nil {
		return Config{}, fmt.Errorf("load identity configuration: %w", err)
	}

	cfg := Config{
		AppEnv:      appEnv,
		HTTPAddr:    Env("HTTP_ADDR", ":8080"),
		DocsEnabled: docsEnabled,

		DatabaseURL: databaseURL,

		JWTKeyPath:   keyPath,
		JWTIssuer:    Env("JWT_ISSUER", "cardwise-identity"),
		JWTAudience:  Env("JWT_AUDIENCE", "cardwise-api"),
		JWTAccessTTL: accessTTL,

		Identity: identity,
	}

	if appEnv.IsProduction() {
		smtp, err := loadSMTP()
		if err != nil {
			return Config{}, fmt.Errorf(
				"load SMTP configuration: %w", err,
			)
		}

		cfg.SMTP = smtp
	}

	if err := cfg.Validate(); err != nil {
		return Config{}, err
	}

	return cfg, nil
}

func (c Config) Validate() error {
	if strings.TrimSpace(c.JWTIssuer) == "" {
		return errors.New("JWT_ISSUER must not be empty")
	}

	if strings.TrimSpace(c.JWTAudience) == "" {
		return errors.New("JWT_AUDIENCE must not be empty")
	}

	if c.JWTAccessTTL <= 0 {
		return errors.New("JWT_ACCESS_TTL must be positive")
	}

	if err := c.Identity.Validate(); err != nil {
		return fmt.Errorf("invalid identity configuration: %w", err)
	}

	return nil
}

func LoadDatabaseURL() (string, error) { return Required("DATABASE_URL") }
