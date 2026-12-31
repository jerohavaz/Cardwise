package cardwise.auth

/**
 * What the sign-in flow and the email change need from the backend.
 *
 * [ApiAuthService] talks to the real backend and maps the HTTP status codes to [AuthError].
 */
interface AuthService {
    /** Sends a 6-digit code to [email]. */
    suspend fun requestCode(email: String): CodeChallenge

    /**
     * Checks the code and stores the tokens.
     * @return true if the user still has to choose a username
     */
    suspend fun verify(challengeId: String, code: String): Boolean

    /** The signed-in user, or null if there is no valid session. */
    suspend fun currentUser(): AuthUser?

    /** Sets the username during onboarding. */
    suspend fun setUsername(username: String)

    /** Ends the session on the backend and deletes the stored tokens. */
    suspend fun logout()

    /** Ends the user's sessions on all devices and deletes the stored tokens. If it fails, the user stays signed in. */
    suspend fun logoutAll()

    /** Starts changing the email address: sends a 6-digit code to the current address. */
    suspend fun requestEmailChange(newEmail: String): EmailChange

    /**
     * Checks the code sent to the current address and sends one to the new address.
     * @return the change with the challenge for the new code
     */
    suspend fun authorizeEmailChange(change: EmailChange, code: String): EmailChange

    /**
     * Sends a new code to the new address; the code before does not count any more.
     * @return the change with the challenge for the new code
     */
    suspend fun resendEmailChange(change: EmailChange): EmailChange

    /**
     * Checks the code sent to the new address and changes the email address.
     * All sessions end with it, so the stored tokens are deleted.
     */
    suspend fun confirmEmailChange(change: EmailChange, code: String)
}

data class CodeChallenge(
    val challengeId: String,
    /** Seconds until a new code can be requested (`resend_after`). */
    val resendAfterSeconds: Int,
)

/** A running email change and the code it waits for. */
data class EmailChange(
    val requestId: String,
    val challengeId: String,
    /** Seconds until a new code can be requested. */
    val resendAfterSeconds: Int,
)

data class AuthUser(
    val email: String,
    val username: String?,
    val onboardingRequired: Boolean,
)

/** Errors the sign-in and the email change screens can show. */
enum class AuthError {
    InvalidEmail,

    /** 401 on a code: wrong code, expired code or too many attempts. */
    WrongCode,

    /** 429 – a code was requested too recently. */
    TooManyRequests,

    /** 409 on username. */
    UsernameTaken,

    /** 422 on username. */
    InvalidUsername,

    /** 409 on an email change: it has expired or was started again, or the new address is taken. */
    EmailChangeRefused,
    Network,
    Unknown,
}

class AuthException(val error: AuthError) : Exception(error.name)
