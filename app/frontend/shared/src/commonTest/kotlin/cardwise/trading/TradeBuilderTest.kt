package cardwise.trading

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class TradeBuilderTest {

    @Test
    fun pickingACardAddsItWithItsQuantity() {
        assertEquals(mapOf("a" to 1, "b" to 2), mapOf("a" to 1).picking("b", 2))
    }

    @Test
    fun pickingACardAgainChangesItsQuantity() {
        assertEquals(mapOf("a" to 3), mapOf("a" to 1).picking("a", 3))
    }

    @Test
    fun pickingZeroTakesTheCardOut() {
        assertEquals(emptyMap(), mapOf("a" to 1).picking("a", 0))
    }

    @Test
    fun theCountsAddUpTheCopies() {
        val state = TradeBuilderUiState(give = mapOf("a" to 2, "b" to 1), get = mapOf("c" to 4))

        assertEquals(3, state.giveCount)
        assertEquals(4, state.getCount)
    }

    @Test
    fun anOfferNeedsACardOnOneSide() {
        assertFalse(TradeBuilderUiState().canSend)
        assertTrue(TradeBuilderUiState(give = mapOf("a" to 1)).canSend)
        assertTrue(TradeBuilderUiState(get = mapOf("c" to 1)).canSend)
    }
}
