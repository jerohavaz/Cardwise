package cardwise.trading

import cardwise.api.generated.models.CardData
import cardwise.api.generated.models.CatalogSeries
import cardwise.api.generated.models.CatalogSet
import cardwise.api.generated.models.PricelessCard
import cardwise.api.generated.models.PricelessVariant
import cardwise.api.generated.models.TradeItem
import cardwise.api.generated.models.TradeOffer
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
            user = TradeUser(avatarUrl = null, id = "u1", username = "mira"),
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

    private val mira = TradeUser(avatarUrl = null, id = "u1", username = "mira")
    private val theo = TradeUser(avatarUrl = null, id = "u2", username = "theo")
    private val glurak = listOf(item("Glurak"))
    private val pikachu = listOf(item("Pikachu"))

    /** An offer with all cards, which mira sent to theo: she gives Glurak for Pikachu. */
    private fun fullOffer(direction: TradeOffer.Direction) = TradeOffer(
        counterOfferId = null,
        counteredFromId = null,
        createdAt = "2026-12-28T10:00:00Z",
        direction = direction,
        `get` = pikachu,
        give = glurak,
        history = null,
        id = "o1",
        message = null,
        `receiver` = theo,
        sender = mira,
        status = TradeOffer.Status.PENDING,
        updatedAt = "2026-12-28T10:00:00Z",
    )

    private fun item(name: String) = TradeItem(
        card = PricelessCard(
            data = CardData(
                category = "Pokemon",
                id = name,
                localId = "1",
                name = name,
                set = CatalogSet(id = "base1", logo = null, name = "Set", serie = CatalogSeries(id = "base", name = "Base"), uuid = "set-uuid"),
            ),
            id = "uuid-$name",
            imageHigh = null,
            imageLow = null,
            isActive = true,
            locale = "de",
            variants = null,
        ),
        quantity = 1,
        variant = PricelessVariant(
            foil = null, id = "variant-$name", isActive = true, propertySize = null,
            stamps = null, subtype = null, tcgdexId = null, type = "normal",
        ),
    )

    @Test
    fun theSenderSeesTheirOwnOfferAsSent() {
        val offer = fullOffer(TradeOffer.Direction.OUTGOING)

        assertEquals(theo, offer.partner)
        assertEquals(glurak, offer.youGive)
        assertEquals(pikachu, offer.youGet)
    }

    @Test
    fun theReceiverSeesTheOfferTurnedAround() {
        val offer = fullOffer(TradeOffer.Direction.INCOMING)

        assertEquals(mira, offer.partner)
        assertEquals(pikachu, offer.youGive)
        assertEquals(glurak, offer.youGet)
    }
}
