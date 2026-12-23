package cardwise.api

import cardwise.api.generated.apis.SessionsApi
import cardwise.api.generated.models.RefreshInputBody
import cardwise.auth.TokenStore
import io.ktor.client.HttpClient
import io.ktor.client.plugins.ClientRequestException
import io.ktor.client.plugins.auth.Auth
import io.ktor.client.plugins.auth.providers.BearerTokens
import io.ktor.client.plugins.auth.providers.bearer
import io.ktor.client.plugins.contentnegotiation.ContentNegotiation
import io.ktor.http.HttpStatusCode
import io.ktor.serialization.kotlinx.json.json
import kotlinx.serialization.json.Json

/**
 * Creates the HTTP client for the backend.
 *
 * @param baseUrl backend address ending with "/", e.g. "http://10.0.2.2:8080/"
 * @param store where the tokens are loaded from and saved to
 */
internal fun createClient(baseUrl: String, store: TokenStore): HttpClient = HttpClient {
    // Own client without Auth, so a 401 on refresh does not start another refresh.
    val sessions = SessionsApi(baseUrl, httpClientConfig = { it.expectSuccess = true })

    // Throw an exception for every response that is not 2xx.
    expectSuccess = true

    install(ContentNegotiation) {
        json(Json { ignoreUnknownKeys = true })
    }

    install(Auth) {
        bearer {
            // Send the access token with every request.
            sendWithoutRequest { true }

            loadTokens {
                store.load()?.let { BearerTokens(it.accessToken, it.refreshToken) }
            }

            // Called on 401: get new tokens with the refresh token.
            refreshTokens {
                val refreshToken = oldTokens?.refreshToken ?: return@refreshTokens null
                try {
                    val response = sessions.refreshToken(RefreshInputBody(refreshToken)).body()
                    val tokens = Tokens(response.accessToken, response.refreshToken)
                    store.save(tokens)
                    BearerTokens(tokens.accessToken, tokens.refreshToken)
                } catch (e: ClientRequestException) {
                    // Other errors, e.g. 429 from the rate limit, say nothing about the token: keep the user signed in.
                    if (e.response.status != HttpStatusCode.Unauthorized) throw e
                    // Refresh token is invalid or expired: the user is signed out.
                    store.clear()
                    null
                }
            }
        }
    }
}
