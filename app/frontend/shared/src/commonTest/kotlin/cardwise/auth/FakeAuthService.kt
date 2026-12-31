package cardwise.auth

import kotlinx.coroutines.delay
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Duration.Companion.seconds
import kotlin.time.TimeMark
import kotlin.time.TimeSource

/**
 * In-memory stand-in for the backend, used by the view model tests.
 *
 * - The code is always [Code].
 * - Usernames in [TakenUsernames] are already taken.
 * - A new code can only be requested after [ResendAfter], like the real backend.
 * - An email change takes [Code] twice and ends the session.
 */
class FakeAuthService(
    signedIn: Boolean = false,
    private val timeSource: TimeSource = TimeSource.Monotonic,
) : AuthService {

    private var user: AuthUser? = if (signedIn) AuthUser("demo@cardwise.app", "demo", onboardingRequired = false) else null
    private var pendingEmail: String? = null
    private val usernames = mutableMapOf<String, String>()
    private val lastCodeSent = mutableMapOf<String, TimeMark>()
    private var emailChange: EmailChange? = null
    private var emailChanges = 0

    override suspend fun requestCode(email: String): CodeChallenge {
        delay(Latency)
        val address = email.trim().lowercase()
        if (!isValidEmail(address)) throw AuthException(AuthError.InvalidEmail)
        val last = lastCodeSent[address]
        if (last != null && last.elapsedNow() < ResendAfter) throw AuthException(AuthError.TooManyRequests)
        lastCodeSent[address] = timeSource.markNow()
        pendingEmail = address
        return CodeChallenge("fake-$address", ResendAfter.inWholeSeconds.toInt())
    }

    override suspend fun verify(challengeId: String, code: String): Boolean {
        delay(Latency)
        val email = pendingEmail
        if (email == null || challengeId != "fake-$email" || code != Code) throw AuthException(AuthError.WrongCode)
        val username = usernames[email]
        user = AuthUser(email, username, onboardingRequired = username == null)
        return username == null
    }

    override suspend fun currentUser(): AuthUser? {
        delay(Latency)
        return user
    }

    override suspend fun setUsername(username: String) {
        delay(Latency)
        val current = user ?: throw AuthException(AuthError.Unknown)
        if (!isValidUsername(username)) throw AuthException(AuthError.InvalidUsername)
        if (username.lowercase() in TakenUsernames) throw AuthException(AuthError.UsernameTaken)
        usernames[current.email] = username
        user = current.copy(username = username, onboardingRequired = false)
    }

    override suspend fun logout() {
        delay(Latency)
        user = null
        pendingEmail = null
    }

    override suspend fun logoutAll() = logout()

    override suspend fun requestEmailChange(newEmail: String): EmailChange {
        delay(Latency)
        val current = user ?: throw AuthException(AuthError.Unknown)
        if (!isValidEmail(newEmail)) throw AuthException(AuthError.InvalidEmail)
        val last = lastCodeSent[current.email]
        if (last != null && last.elapsedNow() < ResendAfter) throw AuthException(AuthError.TooManyRequests)
        lastCodeSent[current.email] = timeSource.markNow()
        emailChanges++
        // Starting again replaces the change before, so its codes do not count any more.
        return EmailChange("change-$emailChanges", "current-$emailChanges", ResendAfter.inWholeSeconds.toInt()).also { emailChange = it }
    }

    override suspend fun authorizeEmailChange(change: EmailChange, code: String): EmailChange {
        delay(Latency)
        if (change != emailChange) throw AuthException(AuthError.EmailChangeRefused)
        if (code != Code) throw AuthException(AuthError.WrongCode)
        return change.copy(challengeId = "new-$emailChanges").also { emailChange = it }
    }

    override suspend fun resendEmailChange(change: EmailChange): EmailChange {
        delay(Latency)
        if (change != emailChange || !change.challengeId.startsWith("new-")) throw AuthException(AuthError.EmailChangeRefused)
        // The challenge before does not count any more.
        return change.copy(challengeId = change.challengeId + "+").also { emailChange = it }
    }

    override suspend fun confirmEmailChange(change: EmailChange, code: String) {
        delay(Latency)
        if (change != emailChange || !change.challengeId.startsWith("new-")) throw AuthException(AuthError.EmailChangeRefused)
        if (code != Code) throw AuthException(AuthError.WrongCode)
        emailChange = null
        user = null
    }

    companion object {
        const val Code = "123456"
        val TakenUsernames = setOf("taken", "admin", "cardwise")
        val ResendAfter = 60.seconds
        private val Latency = 600.milliseconds
    }
}
