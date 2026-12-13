package cardwise.api

import cardwise.api.generated.apis.AuthenticationApi
import cardwise.api.generated.apis.SessionsApi
import cardwise.api.generated.apis.UsersApi
import cardwise.api.generated.models.ChallengeBody
import cardwise.api.generated.models.ChallengeInputBody
import cardwise.api.generated.models.ClaimUsernameInputBody
import cardwise.api.generated.models.GetMeOutputBody
import cardwise.api.generated.models.RefreshInputBody
import cardwise.api.generated.models.VerifyInputBody
import cardwise.api.generated.models.VerifyOutputBody
import cardwise.auth.TokenStore
import io.ktor.client.plugins.auth.authProvider
import io.ktor.client.plugins.auth.providers.BearerAuthProvider

/**
 * Calls the backend endpoints.
 * Every function throws an exception if the request fails.
 *
 * @param baseUrl backend address ending with "/", e.g. "http://10.0.2.2:8080/"
 * @param store where the tokens are stored
 */
class Api(baseUrl: String, private val store: TokenStore) {

    private val client = createClient(baseUrl, store)
    private val auth = AuthenticationApi(baseUrl, client)
    private val users = UsersApi(baseUrl, client)
    private val sessions = SessionsApi(baseUrl, client)

    /** Sends a 6-digit sign-in code to the email address. */
    suspend fun requestCode(email: String): ChallengeBody =
        auth.requestAuthChallenge(ChallengeInputBody(email)).body()

    /** Checks the code and stores the tokens. */
    suspend fun verify(challengeId: String, code: String): VerifyOutputBody {
        val session = auth.verifyAuthChallenge(VerifyInputBody(challengeId, code)).body()
        store.save(Tokens(session.accessToken, session.refreshToken))
        resetTokens()
        return session
    }

    /** Returns the signed-in user. */
    suspend fun me(): GetMeOutputBody =
        users.getMe().body()

    /** Sets the username during onboarding and returns it. */
    suspend fun setUsername(username: String): String =
        users.claimUsername(ClaimUsernameInputBody(username)).body().username

    /** Ends the session on the backend and deletes the local tokens. */
    suspend fun logout() {
        val tokens = store.load()
        try {
            if (tokens != null) {
                sessions.logout(RefreshInputBody(tokens.refreshToken))
            }
        } finally {
            store.clear()
            resetTokens()
        }
    }

    /** Makes the client load the tokens from the store again. */
    private fun resetTokens() {
        client.authProvider<BearerAuthProvider>()?.clearToken()
    }
}
