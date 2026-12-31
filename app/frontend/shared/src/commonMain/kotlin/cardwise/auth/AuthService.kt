package cardwise.auth

/**
 * What the sign-in flow needs from the backend.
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
}

data class CodeChallenge(
    val challengeId: String,
    /** Seconds until a new code can be requested (`resend_after`). */
    val resendAfterSeconds: Int,
)

data class AuthUser(
    val email: String,
    val username: String?,
    val onboardingRequired: Boolean,
)

/** Errors the sign-in screens can show. */
enum class AuthError {
    InvalidEmail,

    /** 401 on verify: wrong code, expired code or too many attempts. */
    WrongCode,

    /** 429 – a code was requested too recently. */
    TooManyRequests,

    /** 409 on username. */
    UsernameTaken,

    /** 422 on username. */
    InvalidUsername,
    Network,
    Unknown,
}

class AuthException(val error: AuthError) : Exception(error.name)
