package integration

import (
	"net/http"
	"testing"

	identity "cardwise/backend/internal/identity/service"
)

const newEmail = "changed@example.com"

func TestEmailChange(t *testing.T) {
	f := setup(t)
	u, _ := f.signIn(testEmail)
	other, _ := f.signIn("other@example.com")
	change, err := f.svc.RequestEmailChange(f.ctx, u.ID, newEmail)
	if err != nil {
		t.Fatal(err)
	}
	if f.mail.email != testEmail || f.mail.purpose != identity.PurposeAuthorizeEmailChange {
		t.Fatal("wrong old address delivery")
	}
	_, err = f.svc.VerifyAuthChallenge(f.ctx, change.ChallengeID, f.mail.code)
	requireError(t, err, identity.ErrInvalidChallenge)
	_, err = f.svc.AuthorizeEmailChange(
		f.ctx,
		other.ID,
		change.EmailChangeRequestID,
		change.ChallengeID,
		f.mail.code,
	)
	requireError(t, err, identity.ErrInvalidEmailChange)
}

func TestEmailChangeFailurePersists(t *testing.T) {
	f := setup(t)
	u, _ := f.signIn(testEmail)
	change, err := f.svc.RequestEmailChange(f.ctx, u.ID, newEmail)
	if err != nil {
		t.Fatal(err)
	}
	_, err = f.svc.AuthorizeEmailChange(
		f.ctx,
		u.ID,
		change.EmailChangeRequestID,
		change.ChallengeID,
		wrongCode(f.mail.code),
	)
	requireError(t, err, identity.ErrInvalidChallenge)
	if f.challenge(change.ChallengeID).FailedAttempts != 1 {
		t.Fatal("authorization failure not persisted")
	}
	next, err := f.svc.AuthorizeEmailChange(
		f.ctx,
		u.ID,
		change.EmailChangeRequestID,
		change.ChallengeID,
		f.mail.code,
	)
	if err != nil {
		t.Fatal(err)
	}
	if f.mail.email != newEmail || f.mail.purpose != identity.PurposeVerifyNewEmail {
		t.Fatal("wrong new address delivery")
	}
	err = f.svc.ConfirmEmailChange(
		f.ctx,
		u.ID,
		change.EmailChangeRequestID,
		next.ChallengeID,
		wrongCode(f.mail.code),
	)
	requireError(t, err, identity.ErrInvalidChallenge)
	current, err := f.svc.GetMe(f.ctx, u.ID)
	if err != nil {
		t.Fatal(err)
	}
	if f.challenge(next.ChallengeID).FailedAttempts != 1 || current.Email != testEmail {
		t.Fatal("confirmation failure incorrectly handled")
	}
	f.mail.failNotify = true
	if err = f.svc.ConfirmEmailChange(
		f.ctx,
		u.ID,
		change.EmailChangeRequestID,
		next.ChallengeID,
		f.mail.code,
	); err != nil {
		t.Fatal(err)
	}
	current, err = f.svc.GetMe(f.ctx, u.ID)
	if err != nil {
		t.Fatal(err)
	}
	if current.Email != newEmail ||
		f.count("SELECT count(*) FROM refresh_sessions WHERE revoked_at IS NULL") != 0 ||
		f.mail.changed != testEmail {
		t.Fatal("email change incomplete")
	}
	err = f.svc.ConfirmEmailChange(
		f.ctx,
		u.ID,
		change.EmailChangeRequestID,
		next.ChallengeID,
		f.mail.code,
	)
	requireError(t, err, identity.ErrInvalidEmailChange)
}

func TestEmailChangeHTTP(t *testing.T) {
	f := setup(t)
	_, r := f.signIn(testEmail)
	change := decode[struct {
		RequestID string `json:"email_change_request_id"`
		ID        string `json:"challenge_id"`
	}](
		t,
		f.http(
			http.MethodPost,
			"/v1/users/me/email-change",
			map[string]string{"new_email": newEmail},
			r.AccessToken,
			202,
		),
	)
	if change.RequestID == "" || change.ID == "" {
		t.Fatal("missing change challenge")
	}
	body := map[string]string{
		"email_change_request_id": change.RequestID,
		"challenge_id":            change.ID,
		"code":                    f.mail.code,
	}
	next := decode[challengeResponse](
		t,
		f.http(http.MethodPost, "/v1/users/me/email-change/authorize", body, r.AccessToken, 200),
	)
	if next.ID == "" {
		t.Fatal("missing second challenge")
	}
	body["challenge_id"] = next.ID
	body["code"] = f.mail.code
	f.http(http.MethodPost, "/v1/users/me/email-change/confirm", body, r.AccessToken, 204)
	if f.mail.changed != testEmail {
		t.Fatal("missing security notification")
	}
	u := decode[userResponse](t, f.http(http.MethodGet, "/v1/users/me", nil, r.AccessToken, 200))
	if u.Email != newEmail {
		t.Fatal("email not changed")
	}
	f.http(
		http.MethodPost,
		"/v1/auth/refresh",
		map[string]string{"refresh_token": r.RefreshToken},
		"",
		401,
	)
}

func TestResendEmailChangeCode(t *testing.T) {
	f := setup(t)
	u, r := f.signIn(testEmail)
	change, err := f.svc.RequestEmailChange(f.ctx, u.ID, newEmail)
	if err != nil {
		t.Fatal(err)
	}
	const path = "/v1/users/me/email-change"
	resend := map[string]string{"email_change_request_id": change.EmailChangeRequestID.String()}
	body := map[string]string{
		"email_change_request_id": change.EmailChangeRequestID.String(),
		"challenge_id":            change.ChallengeID.String(),
		"code":                    wrongCode(f.mail.code),
	}
	f.http(http.MethodPost, path+"/resend", resend, r.AccessToken, 409)
	f.http(http.MethodPost, path+"/authorize", body, r.AccessToken, 422)
	body["code"] = f.mail.code
	first := decode[challengeResponse](
		t,
		f.http(http.MethodPost, path+"/authorize", body, r.AccessToken, 200),
	)
	body["challenge_id"], body["code"] = first.ID, f.mail.code
	f.http(http.MethodPost, path+"/resend", resend, r.AccessToken, 429)

	f.allowResend(newEmail)
	next := decode[challengeResponse](
		t,
		f.http(http.MethodPost, path+"/resend", resend, r.AccessToken, 200),
	)
	if f.mail.email != newEmail || next.ID == first.ID {
		t.Fatal("no new code for the new email")
	}
	f.http(http.MethodPost, path+"/confirm", body, r.AccessToken, 422)
	body["challenge_id"], body["code"] = next.ID, f.mail.code
	f.http(http.MethodPost, path+"/confirm", body, r.AccessToken, 204)
}
