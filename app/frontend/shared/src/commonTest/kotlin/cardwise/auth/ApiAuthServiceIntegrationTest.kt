package cardwise.auth

import cardwise.api.Api
import cardwise.api.Tokens
import kotlinx.coroutines.test.runTest
import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * Sends real requests to the local backend and checks how its answers reach the sign-in screens.
 * Start it first: `docker compose up -d` in app/backend.
 */
class ApiAuthServiceIntegrationTest {

    private val store = MemoryTokenStore()
    private val service = ApiAuthService(Api("http://localhost:8080/", store), store)

    // A new email per request avoids the backend's per-email rate limit.
    private fun email() = "test-${Random.nextInt(0, Int.MAX_VALUE)}@example.com"

    private suspend fun errorOf(block: suspend () -> Unit): AuthError =
        assertFailsWith<AuthException> { block() }.error

    @Test
    fun requestCodeReturnsChallenge() = runTest {
        val challenge = service.requestCode(email())
        assertTrue(challenge.challengeId.isNotEmpty())
        assertTrue(challenge.resendAfterSeconds > 0)
    }

    @Test
    fun emailRejectedByBackendIsInvalidEmail() = runTest {
        assertEquals(AuthError.InvalidEmail, errorOf { service.requestCode("not-an-email") })
    }

    @Test
    fun secondCodeRightAwayIsTooManyRequests() = runTest {
        val email = email()
        service.requestCode(email)
        assertEquals(AuthError.TooManyRequests, errorOf { service.requestCode(email) })
    }

    @Test
    fun wrongCodeIsWrongCode() = runTest {
        val challenge = service.requestCode(email())
        assertEquals(AuthError.WrongCode, errorOf { service.verify(challenge.challengeId, "000000") })
        assertNull(store.load())
    }

    @Test
    fun nobodyIsSignedInWithoutTokens() = runTest {
        assertNull(service.currentUser())
    }

    @Test
    fun invalidTokensEndTheSession() = runTest {
        store.save(Tokens("not-a-token", "not-a-token"))
        assertNull(service.currentUser())
        assertNull(store.load())
    }

    @Test
    fun unreachableBackendIsNetworkError() = runTest {
        val offlineStore = MemoryTokenStore()
        val offline = ApiAuthService(Api("http://localhost:9/", offlineStore), offlineStore)
        assertEquals(AuthError.Network, errorOf { offline.requestCode(email()) })
    }
}
