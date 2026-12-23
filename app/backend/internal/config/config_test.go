package config

import (
	"strings"
	"testing"
	"time"
)

func baseEnv(t *testing.T) {
	t.Helper()

	for key, value := range map[string]string{
		"APP_ENV":                     "development",
		"API_DOCS_ENABLED":            "",
		"DATABASE_URL":                "postgres://example",
		"JWT_KEY_PATH":                "/test/key.pem",
		"JWT_ISSUER":                  "cardwise-identity",
		"JWT_AUDIENCE":                "cardwise-api",
		"JWT_ACCESS_TTL":              "15m",
		"REFRESH_TOKEN_TTL":           "",
		"AUTH_OTP_TTL":                "",
		"AUTH_RESEND_COOLDOWN":        "",
		"AUTH_MAX_ATTEMPTS":           "",
		"AUTH_RATE_WINDOW":            "",
		"AUTH_MAX_REQUESTS_PER_EMAIL": "",
		"AUTH_MAX_REQUESTS_GLOBAL":    "",
		"AUTH_MAX_FAILURES_PER_EMAIL": "",
		"AUTH_EMAIL_CHANGE_TTL":       "",
		"AUTH_REFRESH_TTL":            "",

		"AUTH_OTP_SECRET": strings.Repeat("ab", 32),

		"SMTP_HOST":      "",
		"SMTP_PORT":      "invalid",
		"SMTP_TLS":       "invalid",
		"SMTP_FROM":      "",
		"SMTP_FROM_NAME": "",
		"SMTP_USERNAME":  "",
		"SMTP_PASSWORD":  "",
		"SMTP_TIMEOUT":   "invalid",
	} {
		t.Setenv(key, value)
	}
}

func TestDevelopmentIgnoresSMTP(t *testing.T) {
	baseEnv(t)

	cfg, err := LoadServe()
	if err != nil {
		t.Fatal(err)
	}

	if cfg.AppEnv != DEVELOPMENT {
		t.Fatalf("unexpected environment: %q", cfg.AppEnv)
	}

	if cfg.SMTP != (SMTPConfig{}) {
		t.Fatal("SMTP must not be configured in development")
	}

	if len(cfg.Identity.OTPSecret) != 32 {
		t.Fatal("unexpected OTP secret length")
	}
}

func TestInvalidEnvironment(t *testing.T) {
	for _, value := range []string{"", "staging", "test"} {
		t.Run(value, func(t *testing.T) {
			baseEnv(t)
			t.Setenv("APP_ENV", value)

			if _, err := LoadServe(); err == nil {
				t.Errorf("accepted environment %q", value)
			}
		})
	}
}

func TestProductionRequiresSMTP(t *testing.T) {
	baseEnv(t)
	t.Setenv("APP_ENV", "production")

	if _, err := LoadServe(); err == nil {
		t.Fatal("accepted missing SMTP configuration")
	}

	for key, value := range map[string]string{
		"SMTP_HOST":     "smtp.example.com",
		"SMTP_PORT":     "",
		"SMTP_TLS":      "implicit",
		"SMTP_FROM":     "a@example.com",
		"SMTP_USERNAME": "a@example.com",
		"SMTP_PASSWORD": "secret",
		"SMTP_TIMEOUT":  "10s",
	} {
		t.Setenv(key, value)
	}

	cfg, err := LoadServe()
	if err != nil {
		t.Fatal(err)
	}

	if cfg.AppEnv != PROD {
		t.Fatalf("unexpected environment: %q", cfg.AppEnv)
	}

	if cfg.SMTP.Port != 465 {
		t.Errorf("expected implicit TLS port 465, got %d", cfg.SMTP.Port)
	}

	t.Setenv("SMTP_TLS", "starttls")

	cfg, err = LoadServe()
	if err != nil {
		t.Fatal(err)
	}

	if cfg.SMTP.Port != 587 {
		t.Errorf("expected STARTTLS port 587, got %d", cfg.SMTP.Port)
	}

	t.Setenv("SMTP_TLS", "disabled")

	if _, err := LoadServe(); err == nil {
		t.Fatal("accepted plaintext production SMTP")
	}
}

func TestOTPSecretValidation(t *testing.T) {
	for _, tt := range []struct {
		name  string
		value string
	}{
		{
			name:  "missing",
			value: "",
		},
		{
			name:  "invalid_hex",
			value: "nothex",
		},
		{
			name:  "too_short",
			value: "ab",
		},
		{
			name:  "31_bytes",
			value: strings.Repeat("ab", 31),
		},
	} {
		t.Run(tt.name, func(t *testing.T) {
			baseEnv(t)
			t.Setenv("AUTH_OTP_SECRET", tt.value)

			if _, err := LoadServe(); err == nil {
				t.Fatal("accepted invalid OTP secret")
			}
		})
	}
}

func TestValidOTPSecret(t *testing.T) {
	baseEnv(t)

	cfg, err := LoadServe()
	if err != nil {
		t.Fatal(err)
	}

	if len(cfg.Identity.OTPSecret) != 32 {
		t.Errorf("expected 32-byte OTP secret, got %d", len(cfg.Identity.OTPSecret))
	}
}

func TestInitAndMigrationDoNotLoadServeSecrets(t *testing.T) {
	baseEnv(t)

	t.Setenv("APP_ENV", "production")
	t.Setenv("AUTH_OTP_SECRET", "")
	t.Setenv("SMTP_HOST", "")

	env, path, err := LoadInit()
	if err != nil {
		t.Fatal(err)
	}

	if env != PROD {
		t.Errorf("unexpected environment: %q", env)
	}

	if path != "/test/key.pem" {
		t.Errorf("unexpected signing key path: %q", path)
	}

	databaseURL, err := LoadDatabaseURL()
	if err != nil {
		t.Fatal(err)
	}

	if databaseURL != "postgres://example" {
		t.Fatal("unexpected database URL")
	}

	if _, err := LoadServe(); err == nil {
		t.Fatal("serve accepted missing authentication configuration")
	}
}

func TestEnv(t *testing.T) {
	t.Setenv("CARDWISE_CONFIG_TEST", "from-env")
	if got := Env("CARDWISE_CONFIG_TEST", "fallback"); got != "from-env" {
		t.Fatalf("Env()=%q", got)
	}
	if got := Env("CARDWISE_NONEXISTENT_TEST", "fallback"); got != "fallback" {
		t.Fatalf("fallback=%q", got)
	}
}

func TestRequired(t *testing.T) {
	t.Setenv("CARDWISE_REQUIRED_TEST", "")
	if _, err := Required("CARDWISE_REQUIRED_TEST"); err == nil {
		t.Fatal("expected missing variable error")
	}
}

func TestDurationEnv(t *testing.T) {
	t.Setenv("CARDWISE_DURATION_TEST", "2s")
	if got, err := DurationEnv(
		"CARDWISE_DURATION_TEST",
		time.Second,
	); err != nil ||
		got != 2*time.Second {
		t.Fatalf("duration=%v err=%v", got, err)
	}
	t.Setenv("CARDWISE_DURATION_TEST", "-2s")
	if _, err := DurationEnv("CARDWISE_DURATION_TEST", time.Second); err == nil {
		t.Fatal("expected invalid duration error")
	}
}

func TestAPIDocsDefaultsAndOverrides(t *testing.T) {
	baseEnv(t)
	for _, tc := range []struct {
		env, override string
		want          bool
	}{
		{"development", "", true},
		{"development", "false", false},
		{"production", "", false},
		{"production", "true", true},
	} {
		t.Run(tc.env+"/"+tc.override, func(t *testing.T) {
			t.Setenv("APP_ENV", tc.env)
			t.Setenv("API_DOCS_ENABLED", tc.override)
			t.Setenv("SMTP_HOST", "smtp.example.com")
			t.Setenv("SMTP_TLS", "implicit")
			t.Setenv("SMTP_FROM", "a@example.com")
			t.Setenv("SMTP_USERNAME", "a@example.com")
			t.Setenv("SMTP_PASSWORD", "secret")
			t.Setenv("SMTP_TIMEOUT", "10s")
			t.Setenv("SMTP_PORT", "")
			cfg, err := LoadServe()
			if err != nil || cfg.DocsEnabled != tc.want {
				t.Fatalf("docs=%v err=%v", cfg.DocsEnabled, err)
			}
		})
	}
	t.Setenv("API_DOCS_ENABLED", "maybe")
	if _, err := LoadServe(); err == nil {
		t.Fatal("accepted invalid API_DOCS_ENABLED")
	}
}
