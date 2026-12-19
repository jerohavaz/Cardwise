package cardwise.scan.recognition

import kotlin.test.Test
import kotlin.test.assertEquals

/** Hand-picked cases where Kotlin and Python string handling differ. Expected values come from Python. */
class TextMatchingTest {
    @Test
    fun normalizedNameFoldsAccentsAndCompatibilityCharacters() {
        assertEquals("pokemon", normalizedName("Pokémon"))
        assertEquals("porygon2", normalizedName("Porygon²"))
        assertEquals("pikachu", normalizedName("Ｐｉｋａｃｈｕ"))
        assertEquals("fire", normalizedName("ﬁre"))
        assertEquals("inek", normalizedName("İnek"))
        assertEquals("mew tu", normalizedName("Mew\u0085tu"))
    }

    @Test
    fun printedLevelIsRemoved() {
        assertEquals("Glurak", stripPrintedLevel("Glurak Lv. 76\n"))
        assertEquals("Glurak", stripPrintedLevel("Glurak Lv.٧٦"))
        assertEquals("Arceus", stripPrintedLevel("Arceus ΑV.100"))
        assertEquals("Mew\u0085tu", stripPrintedLevel("Mew\u0085tu"))
    }

    @Test
    fun normalizedNumberFollowsPythonIsDigit() {
        assertEquals("p0ryg0n", normalizedNumber("Porygon²"))
        assertEquals("g1urak1v", normalizedNumber("Glurak Lv.٧٦"))
        assertEquals("0", normalizedNumber("６O/102"))
        assertEquals(null, collectorDenominator("６O/102"))
    }

    @Test
    fun collectorTokens() {
        assertEquals("025/165", extractCollectorToken("Nr. 025/165 ★"))
        assertEquals("", extractCollectorToken("x025/165"))
        assertEquals("SWSH170", extractCollectorToken("SWSH 170"))
        assertEquals("", extractCollectorToken("ésvp 12"))
    }

    @Test
    fun ocrNameSimilarityIgnoresSurroundingHeaderText() {
        assertEquals(1.0, ocrNameSimilarity("7 ignivor KPOl YS", "Ignivor"))
        assertEquals(1.0, ocrNameSimilarity("Glurak ex KP 330", "Glurak-ex"))
    }
}
