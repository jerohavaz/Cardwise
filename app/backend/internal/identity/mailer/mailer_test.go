package mailer

import (
	"context"
	"errors"
	"strings"
	"testing"

	"cardwise/backend/internal/config"

	"go.uber.org/zap"
	"go.uber.org/zap/zaptest/observer"
)

func TestNewSenderDevelopment(t *testing.T) {
	core, logs := observer.New(zap.WarnLevel)
	// Even invalid SMTP settings are ignored in development.
	sender, err := NewSender(config.DEVELOPMENT, config.SMTPConfig{Port: -1}, zap.New(core))
	if err != nil {
		t.Fatal(err)
	}
	if _, ok := sender.(*DevelopmentMailer); !ok {
		t.Fatal("expected development mailer")
	}
	if logs.Len() != 1 {
		t.Fatal("expected development warning")
	}
	if _, err := NewSender(config.DEVELOPMENT, config.SMTPConfig{}, nil); err == nil {
		t.Fatal("expected error for missing logger")
	}
}

func TestNewSenderProduction(t *testing.T) {
	cfg := config.SMTPConfig{
		Host: "smtp.example.com", Port: 465,
		FromAddress: "cardwise@example.com", TLS: config.TLSImplicit,
		Username: "cardwise@example.com", Password: "test-password",
	}
	core, logs := observer.New(zap.InfoLevel)
	// The constructor validates configuration but does not dial SMTP.
	sender, err := NewSender(config.PROD, cfg, zap.New(core))
	if err != nil {
		t.Fatal(err)
	}
	if _, ok := sender.(*Mailer); !ok {
		t.Fatal("expected SMTP mailer")
	}
	if logs.Len() != 0 {
		t.Fatal("unexpected production startup logs")
	}
	cfg.TLS = config.TLSDisabled
	if _, err := NewSender(config.PROD, cfg, nil); err == nil {
		t.Fatal("production must reject plaintext SMTP")
	}
	if _, err := NewSender(config.PROD, config.SMTPConfig{}, nil); err == nil {
		t.Fatal("production must validate SMTP settings")
	}
}

func TestNewSenderRejectsUnknownEnvironment(t *testing.T) {
	for _, env := range []config.AppEnv{"", "test", "staging", "typo"} {
		if _, err := NewSender(env, config.SMTPConfig{}, zap.NewNop()); err == nil {
			t.Fatalf("unexpected success for %q", env)
		}
	}
}

func TestDevelopmentMailerCodes(t *testing.T) {
	core, logs := observer.New(zap.InfoLevel)
	var sender Sender = NewDevelopmentMailer(zap.New(core))
	cases := []struct {
		purpose CodePurpose
		send    func(context.Context, string, string, int) error
	}{
		{SignIn, sender.SendSignInCode},
		{AuthorizeEmailChange, sender.SendEmailChangeAuthorizationCode},
		{VerifyNewEmail, sender.SendNewEmailVerificationCode},
	}
	for _, tc := range cases {
		t.Run(string(tc.purpose), func(t *testing.T) {
			logs.TakeAll()
			if err := tc.send(context.Background(), "user@example.com", "004281", 10); err != nil {
				t.Fatal(err)
			}
			entries := logs.TakeAll()
			if len(entries) != 1 {
				t.Fatalf("expected one log, got %d", len(entries))
			}
			fields := entries[0].ContextMap()
			if fields["code"] != "004281" ||
				fields["purpose"] != string(tc.purpose) ||
				fields["recipient"] != "user@example.com" ||
				fields["expires_in_minutes"] != int64(10) {
				t.Fatalf("unexpected log fields: %v", fields)
			}
		})
	}
	if err := sender.SendEmailChanged(context.Background(), "old@example.com"); err != nil {
		t.Fatal(err)
	}
	entries := logs.TakeAll()
	if len(entries) != 1 {
		t.Fatal("expected change notification")
	}
	fields := entries[0].ContextMap()
	if fields["purpose"] != "email_changed" {
		t.Fatal("wrong purpose")
	}
	if _, ok := fields["code"]; ok {
		t.Fatal("notification must not contain a code")
	}
}

func TestDevelopmentMailerRejectsInvalidInput(t *testing.T) {
	core, logs := observer.New(zap.InfoLevel)
	m := NewDevelopmentMailer(zap.New(core))
	ctx, cancel := context.WithCancel(context.Background())
	cancel()
	if err := m.SendSignInCode(
		ctx,
		"user@example.com",
		"004281",
		10,
	); !errors.Is(
		err,
		context.Canceled,
	) {
		t.Fatalf("expected cancellation, got %v", err)
	}
	for _, input := range []struct {
		recipient, code string
		expiry          int
	}{
		{"invalid", "004281", 10}, {"user@example.com", "123", 10}, {"user@example.com", "004281", 0},
	} {
		if err := m.SendSignInCode(
			context.Background(),
			input.recipient,
			input.code,
			input.expiry,
		); err == nil {
			t.Fatal("expected validation error")
		}
	}
	if logs.Len() != 0 {
		t.Fatal("invalid or canceled requests must not log codes")
	}
}

func TestRenderCodes(t *testing.T) {
	cases := []struct {
		purpose CodePurpose
		subject string
		warning string
	}{
		{SignIn, "Dein Cardwise-Anmeldecode", "Falls du diesen Code nicht angefordert hast"},
		{
			AuthorizeEmailChange,
			"Bestätige die Änderung deiner Cardwise-E-Mail-Adresse",
			"Überprüfe die Sicherheit deines Kontos.",
		},
		{
			VerifyNewEmail,
			"Bestätige deine neue Cardwise-E-Mail-Adresse",
			"Falls du diese Änderung nicht angefordert hast",
		},
	}
	for _, tc := range cases {
		t.Run(string(tc.purpose), func(t *testing.T) {
			msg, err := RenderCode(tc.purpose, "004281", 10)
			if err != nil {
				t.Fatal(err)
			}
			if msg.Subject != tc.subject {
				t.Errorf("subject = %q, want %q", msg.Subject, tc.subject)
			}
			for _, body := range []string{msg.HTML, msg.Text} {
				for _, expected := range []string{
					"004281",
					"Bestätigungscode",
					"10 Minuten",
					tc.warning,
					"Teile diesen Code niemals mit anderen.",
					"Dies ist eine automatisch versendete E-Mail.",
				} {
					if !strings.Contains(body, expected) {
						t.Errorf("missing localized content %q", expected)
					}
				}
			}
			if !strings.Contains(msg.HTML, `lang="de"`) {
				t.Error("missing German HTML language")
			}
			if strings.Contains(msg.HTML, "ZgotmplZ") {
				t.Fatal("invalid HTML URL")
			}
		})
	}
}

func TestRenderCodeSingularExpiry(t *testing.T) {
	msg, err := RenderCode(SignIn, "004281", 1)
	if err != nil {
		t.Fatal(err)
	}
	for _, body := range []string{msg.HTML, msg.Text} {
		if !strings.Contains(body, "1 Minute") || strings.Contains(body, "1 Minuten") {
			t.Error("incorrect singular expiry")
		}
	}
}

func TestInvalidCode(t *testing.T) {
	if _, err := RenderCode(SignIn, "12345", 10); err == nil {
		t.Fatal("accepted invalid code")
	}
	if _, err := RenderCode("unknown", "123456", 10); err == nil {
		t.Fatal("accepted unknown purpose")
	}
}

func TestEmailChanged(t *testing.T) {
	msg, err := RenderEmailChanged()
	if err != nil {
		t.Fatal(err)
	}
	if msg.Subject != "Deine Cardwise-E-Mail-Adresse wurde geändert" {
		t.Errorf("unexpected subject: %q", msg.Subject)
	}
	if !strings.Contains(msg.HTML, `lang="de"`) {
		t.Error("missing German HTML language")
	}
	for _, body := range []string{msg.HTML, msg.Text} {
		if !strings.Contains(body, "Deine E-Mail-Adresse wurde geändert") ||
			!strings.Contains(body, "Sichere umgehend dein E-Mail-Konto") ||
			!strings.Contains(body, "Dies ist eine automatisch versendete E-Mail.") {
			t.Fatal("missing security notification")
		}
		if strings.Contains(body, "mailto:") || strings.Contains(body, "Cardwise support") {
			t.Fatal("unexpected support reference")
		}
	}
}

func TestLogoMarkup(t *testing.T) {
	data := codeData{Subject: "Test", Code: "123456", ExpiresInMinutes: 10, ShowLogo: true}
	msg, err := render(data.Subject, true, codeHTML, codeText, "code.txt", data)
	if err != nil {
		t.Fatal(err)
	}
	if !strings.Contains(msg.HTML, `src="cid:cardwise-logo@cardwise"`) {
		t.Fatal("missing CID logo reference")
	}
}
