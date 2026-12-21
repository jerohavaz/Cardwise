package cardwise.scan

import cardwise.api.generated.models.CardData
import cardwise.api.generated.models.CardResponse
import cardwise.api.generated.models.CatalogSeries
import cardwise.api.generated.models.CatalogSet
import cardwise.scan.recognition.CardLabel
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlinx.coroutines.test.runTest

class CatalogLookupTest {

    private val glurak = card(tcgdexId = "base1-4", name = "Glurak", number = "4")
    private val glurakOtherSet = card(tcgdexId = "base4-4", name = "Glurak", number = "4")
    private val pikachu = card(tcgdexId = "base1-58", name = "Pikachu", number = "58")

    @Test
    fun searchesEachSuggestionByNameAndNumber() = runTest {
        val queries = mutableListOf<String>()
        findCatalogCards(listOf(CardLabel("base1-4", "Glurak", "4", "base1"))) {
            queries += it
            emptyList()
        }
        assertEquals(listOf("Glurak 4"), queries)
    }

    // The same name and number exist in several sets, so only the TCGdex id decides.
    @Test
    fun picksTheCardWithTheSuggestedId() = runTest {
        val found = findCatalogCards(listOf(CardLabel("base4-4", "Glurak", "4", "base4"))) {
            listOf(glurak, glurakOtherSet)
        }
        assertEquals(listOf(glurakOtherSet), found)
    }

    @Test
    fun keepsTheScannersOrderAndLeavesOutUnknownCards() = runTest {
        val labels = listOf(
            CardLabel("base1-58", "Pikachu", "58", "base1"),
            CardLabel("gone-1", "Mew", "1", "gone"),
            CardLabel("base1-4", "Glurak", "4", "base1"),
        )
        val found = findCatalogCards(labels) { query ->
            when (query) {
                "Pikachu 58" -> listOf(pikachu)
                "Glurak 4" -> listOf(glurakOtherSet, glurak)
                else -> emptyList()
            }
        }
        assertEquals(listOf(pikachu, glurak), found)
    }

    private fun card(tcgdexId: String, name: String, number: String) = CardResponse(
        data = CardData(
            category = "Pokemon",
            id = tcgdexId,
            localId = number,
            name = name,
            set = CatalogSet(
                id = tcgdexId.substringBefore('-'),
                logo = null,
                name = "Set",
                serie = CatalogSeries(id = "base", name = "Base"),
                uuid = "set-uuid",
            ),
        ),
        id = "uuid-$tcgdexId",
        imageHigh = null,
        imageLow = null,
        isActive = true,
        locale = "de",
        referencePricing = null,
        variants = null,
    )
}
