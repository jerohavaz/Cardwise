package cardwise.card

import cardwise.api.generated.models.CardPricing
import cardwise.api.generated.models.CardmarketPrice
import cardwise.api.generated.models.Variant
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class PricesTest {

    @Test
    fun euroHasTwoDecimalsAndComma() {
        assertEquals("14,80 €", formatEuro(14.8))
        assertEquals("0,05 €", formatEuro(0.05))
        assertEquals("3,00 €", formatEuro(2.999))
        assertEquals("1234,50 €", formatEuro(1234.5))
    }

    @Test
    fun dateIsGerman() {
        assertEquals("18.12.2026", formatDate("2026-12-18T06:00:00Z"))
        assertEquals("01.02.2026", formatDate("2026-02-01"))
    }

    @Test
    fun unknownDateStaysAsItIs() {
        assertEquals("gestern", formatDate("gestern"))
    }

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
