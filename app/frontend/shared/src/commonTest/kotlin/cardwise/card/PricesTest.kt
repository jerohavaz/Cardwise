package cardwise.card

import cardwise.api.generated.models.CardPricing
import cardwise.api.generated.models.CardmarketPrice
import cardwise.api.generated.models.Variant
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class PricesTest {

    @Test
    fun trendPriceIsTheCardmarketTrend() {
        assertEquals(1.2, variant(cardmarketPrice(trend = 1.2)).trendPrice())
    }

    // A missing price must never end up as 0 €, so it stays null.
    @Test
    fun missingPriceIsNull() {
        assertNull(variant(pricing = null).trendPrice())
        assertNull(variant(CardPricing(cardmarket = null)).trendPrice())
        assertNull(variant(cardmarketPrice(trend = null)).trendPrice())
    }

    private fun cardmarketPrice(trend: Double?) = CardPricing(
        cardmarket = CardmarketPrice(
            avg30 = null,
            currency = "EUR",
            fetchedAt = "2026-12-18T06:00:00Z",
            resolution = CardmarketPrice.Resolution.MAPPED,
            source = null,
            sourcePriceKey = null,
            trend = trend,
            updated = null,
        ),
    )

    private fun variant(pricing: CardPricing?) = Variant(
        foil = null,
        id = "variant",
        isActive = true,
        pricing = pricing,
        propertySize = null,
        stamps = null,
        subtype = null,
        tcgdexId = null,
        type = "normal",
    )
}
