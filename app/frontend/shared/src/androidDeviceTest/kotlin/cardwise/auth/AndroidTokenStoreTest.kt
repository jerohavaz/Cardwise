package cardwise.auth

import android.content.Context
import cardwise.api.Tokens
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

/** Runs on an emulator or device, because the Android Keystore is only available there. */
@RunWith(AndroidJUnit4::class)
class AndroidTokenStoreTest {

    private val context: Context = InstrumentationRegistry.getInstrumentation().targetContext
    private val store = AndroidTokenStore(context)

    @Before
    fun setUp() = store.clear()

    @After
    fun tearDown() = store.clear()

    @Test
    fun loadReturnsNullWhenNothingIsStored() {
        assertNull(store.load())
    }

    @Test
    fun saveThenLoadReturnsSameTokens() {
        val tokens = Tokens("access-1", "refresh-1")
        store.save(tokens)
        assertEquals(tokens, store.load())
    }

    @Test
    fun saveOverwritesPreviousTokens() {
        store.save(Tokens("access-1", "refresh-1"))
        val newer = Tokens("access-2", "refresh-2")
        store.save(newer)
        assertEquals(newer, store.load())
    }

    @Test
    fun clearRemovesTokens() {
        store.save(Tokens("access-1", "refresh-1"))
        store.clear()
        assertNull(store.load())
    }

    @Test
    fun clearWithoutStoredTokensDoesNotFail() {
        store.clear()
        assertNull(store.load())
    }

    @Test
    fun handlesLongAndNonAsciiValues() {
        val tokens = Tokens("ä€😀".repeat(500), "x".repeat(4096))
        store.save(tokens)
        assertEquals(tokens, store.load())
    }

    @Test
    fun persistsAcrossInstances() {
        val tokens = Tokens("access-1", "refresh-1")
        store.save(tokens)
        assertEquals(tokens, AndroidTokenStore(context).load())
    }

    @Test
    fun storesTokensEncrypted() {
        store.save(Tokens("access-1", "refresh-1"))
        val stored = context.getSharedPreferences("tokens", Context.MODE_PRIVATE).all.values.joinToString()
        assertFalse(stored.contains("access-1"))
        assertFalse(stored.contains("refresh-1"))
    }

    @Test
    fun loadReturnsNullForCorruptedData() {
        context.getSharedPreferences("tokens", Context.MODE_PRIVATE).edit()
            .putString("access_token", "not-encrypted")
            .putString("refresh_token", "not-encrypted")
            .commit()
        assertNull(store.load())
    }
}
