package cardwise.scan

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import cardwise.api.Api
import cardwise.api.generated.models.CardResponse
import cardwise.card.CollectionAdder
import cardwise.scan.recognition.CardLabel
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope

/** Looks up the scanner's suggestions in the catalog and adds the chosen card to the collection. */
class ScanViewModel(private val api: Api) : ViewModel() {

    /** Adds the variants of the chosen card and counts them since the photo was taken. */
    val adder = CollectionAdder(api, viewModelScope)

    /** The catalog cards for the scanner's suggestions, best first. Throws if the backend cannot be reached. */
    suspend fun catalogCards(suggestions: List<CardLabel>): List<CardResponse> =
        findCatalogCards(suggestions) { api.searchCatalog(it, type = null, rarity = null) }
}

/**
 * The scanner only knows a card's TCGdex id, while the collection needs the card from the backend.
 * Each suggestion is searched by name and number and picked from the results by its TCGdex id.
 * Suggestions the catalog does not have are left out.
 */
internal suspend fun findCatalogCards(
    suggestions: List<CardLabel>,
    search: suspend (query: String) -> List<CardResponse>,
): List<CardResponse> = coroutineScope {
    suggestions
        .map { label -> async { search("${label.name} ${label.number}").firstOrNull { it.data.id == label.id } } }
        .awaitAll()
        .filterNotNull()
}
