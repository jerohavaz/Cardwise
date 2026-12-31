package cardwise.auth

import cardwise.api.Api
import io.ktor.client.plugins.ResponseException
import io.ktor.http.HttpStatusCode
import kotlinx.coroutines.CancellationException
import kotlinx.io.IOException

/**
 * Connects the sign-in screens to the backend through the [Api] client
 * and turns its HTTP errors into [AuthError]s the screens can show.
 *
 * @param api the app's backend client
 * @param store where the tokens are stored
 */
class ApiAuthService(private val api: Api, private val store: TokenStore) : AuthService {

    override suspend fun requestCode(email: String): CodeChallenge {
        val challenge = call(
            HttpStatusCode.UnprocessableEntity to AuthError.InvalidEmail,
            HttpStatusCode.TooManyRequests to AuthError.TooManyRequests,
        ) { api.requestCode(email) }
        return CodeChallenge(challenge.challengeId, challenge.resendAfter)
    }

    override suspend fun verify(challengeId: String, code: String): Boolean = call(
        HttpStatusCode.Unauthorized to AuthError.WrongCode,
        HttpStatusCode.TooManyRequests to AuthError.TooManyRequests,
    ) { api.verify(challengeId, code).onboardingRequired }

    override suspend fun currentUser(): AuthUser? {
        // Without tokens nobody is signed in; no need to ask the backend.
        if (store.load() == null) return null
        val user = try {
            call { api.me() }
        } catch (e: AuthException) {
            // The client deletes the tokens when the session has ended and cannot be refreshed.
            if (store.load() == null) return null
            throw e
        }
        return AuthUser(user.email, user.username, user.onboardingRequired)
    }

    override suspend fun setUsername(username: String) {
        call(
            HttpStatusCode.Conflict to AuthError.UsernameTaken,
            HttpStatusCode.UnprocessableEntity to AuthError.InvalidUsername,
        ) { api.setUsername(username) }
    }

    override suspend fun logout() = call { api.logout() }

    override suspend fun logoutAll() = call { api.logoutAll() }

    override suspend fun requestEmailChange(newEmail: String): EmailChange {
        val change = call(
            HttpStatusCode.BadRequest to AuthError.InvalidEmail,
            HttpStatusCode.UnprocessableEntity to AuthError.InvalidEmail,
            HttpStatusCode.Conflict to AuthError.EmailChangeRefused,
            HttpStatusCode.TooManyRequests to AuthError.TooManyRequests,
        ) { api.requestEmailChange(newEmail) }
        return EmailChange(change.emailChangeRequestId, change.challengeId, change.resendAfter)
    }

    override suspend fun authorizeEmailChange(change: EmailChange, code: String): EmailChange {
        val next = call(*codeErrors) { api.authorizeEmailChange(change.requestId, change.challengeId, code) }
        return change.copy(challengeId = next.challengeId, resendAfterSeconds = next.resendAfter)
    }

    override suspend fun resendEmailChange(change: EmailChange): EmailChange {
        val next = call(
            HttpStatusCode.Conflict to AuthError.EmailChangeRefused,
            HttpStatusCode.TooManyRequests to AuthError.TooManyRequests,
        ) { api.resendEmailChange(change.requestId) }
        return change.copy(challengeId = next.challengeId, resendAfterSeconds = next.resendAfter)
    }

    override suspend fun confirmEmailChange(change: EmailChange, code: String) =
        call(*codeErrors) { api.confirmEmailChange(change.requestId, change.challengeId, code) }

    /** What the backend answers to a code of an email change. */
    private val codeErrors = arrayOf(
        HttpStatusCode.UnprocessableEntity to AuthError.WrongCode,
        HttpStatusCode.Conflict to AuthError.EmailChangeRefused,
        HttpStatusCode.TooManyRequests to AuthError.TooManyRequests,
    )

    /**
     * Runs a backend call and converts its failure into an [AuthException].
     * [errors] says what a status code means for this call.
     */
    private suspend fun <T> call(vararg errors: Pair<HttpStatusCode, AuthError>, block: suspend () -> T): T =
        try {
            block()
        } catch (e: CancellationException) {
            throw e
        } catch (e: ResponseException) {
            throw AuthException(errors.toMap()[e.response.status] ?: AuthError.Unknown)
        } catch (e: IOException) {
            // No connection, timeout, server not reachable.
            throw AuthException(AuthError.Network)
        }
}
