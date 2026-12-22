package cardwise.format

import kotlin.test.Test
import kotlin.test.assertEquals

class FormatTest {

    @Test
    fun euroHasTwoDecimalsAndComma() {
        assertEquals("14,80 €", formatEuro(14.8))
        assertEquals("0,05 €", formatEuro(0.05))
        assertEquals("3,00 €", formatEuro(2.999))
        assertEquals("1.234,50 €", formatEuro(1234.5))
        assertEquals("12.313,00 €", formatEuro(12313.0))
        assertEquals("999,00 €", formatEuro(999.0))
    }

    @Test
    fun rangeShowsLowestAndHighest() {
        assertEquals("0,35 – 12.313,00 €", formatEuroRange(0.35, 12313.0))
        assertEquals("1,20 €", formatEuroRange(1.2, 1.2))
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
}
