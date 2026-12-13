package cardwise.api

import cardwise.auth.MemoryTokenStore
import io.ktor.client.plugins.ClientRequestException
import io.ktor.http.HttpStatusCode
import kotlinx.coroutines.test.runTest
import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue

/**
 * Sends real requests to the local backend.
 * Start it first: `docker compose up -d` in app/backend.
 */
class ApiIntegrationTest {

    private val api = Api("http://localhost:8080/", MemoryTokenStore())

    // A new email per request avoids the backend's per-email rate limit.
    private fun email() = "test-${Random.nextInt(0, Int.MAX_VALUE)}@example.com"

    @Test
    fun requestCodeReturnsChallenge() = runTest {
        val challenge = api.requestCode(email())
        assertTrue(challenge.challengeId.isNotEmpty())
    }

    @Test
    fun verifyWithWrongCodeFails() = runTest {
        val challenge = api.requestCode(email())
        val error = assertFailsWith<ClientRequestException> {
            api.verify(challenge.challengeId, "000000")
        }
        assertEquals(HttpStatusCode.Unauthorized, error.response.status)
    }

    @Test
    fun meWithoutLoginFails() = runTest {
        val error = assertFailsWith<ClientRequestException> { api.me() }
        assertEquals(HttpStatusCode.Unauthorized, error.response.status)
    }
}
