package cardwise.trading

import cardwise.api.generated.models.TradeOfferSummary
import cardwise.api.generated.models.TradeThumbnail
import cardwise.api.generated.models.TradeUser
import kotlin.test.Test
import kotlin.test.assertEquals

class TradeSidesTest {

    private val fromSender = listOf(TradeThumbnail(cardId = "c1", name = "Glurak", quantity = 1, imageLow = null))
    private val fromReceiver = listOf(TradeThumbnail(cardId = "c2", name = "Pikachu", quantity = 2, imageLow = null))

    private fun offer(direction: TradeOfferSummary.Direction, give: List<TradeThumbnail>? = fromSender, get: List<TradeThumbnail>? = fromReceiver) =
        TradeOfferSummary(
            createdAt = "2026-12-28T10:00:00Z",
            direction = direction,
            `get` = get,
            give = give,
            id = "o1",
            status = TradeOfferSummary.Status.PENDING,
            updatedAt = "2026-12-28T10:00:00Z",
            user = TradeUser(id = "u1", username = "mira"),
        )

    @Test
    fun aSentOfferGivesWhatTheSenderGives() {
        val offer = offer(TradeOfferSummary.Direction.OUTGOING)

        assertEquals(fromSender, offer.youGive)
        assertEquals(fromReceiver, offer.youGet)
    }

    @Test
    fun aReceivedOfferGivesWhatTheSenderWants() {
        val offer = offer(TradeOfferSummary.Direction.INCOMING)

        assertEquals(fromReceiver, offer.youGive)
        assertEquals(fromSender, offer.youGet)
    }

    @Test
    fun aSideWithoutCardsIsEmpty() {
        val offer = offer(TradeOfferSummary.Direction.OUTGOING, get = null)

        assertEquals(emptyList(), offer.youGet)
    }
}
