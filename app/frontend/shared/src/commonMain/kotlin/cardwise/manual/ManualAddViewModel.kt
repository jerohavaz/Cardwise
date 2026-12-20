package cardwise.manual

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import cardwise.api.Api
import cardwise.api.CatalogPageSize
import cardwise.api.generated.models.CardResponse
import cardwise.api.generated.models.Variant
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** One search result: a card in one of its variants. */
data class Printing(val card: CardResponse, val variant: Variant)

data class ManualAddUiState(
    val query: String = "",
    /** Filter options from the catalog. */
    val types: List<String> = emptyList(),
    val rarities: List<String> = emptyList(),
    /** Selected filters; null means all. */
    val type: String? = null,
    val rarity: String? = null,
    /** One row per variant the card has. */
    val results: List<Printing> = emptyList(),
    /** The backend has more matches than one search returns. */
    val hasMore: Boolean = false,
    val isSearching: Boolean = false,
    val searchFailed: Boolean = false,
    /** Variants on their way to the server. */
    val adding: Set<String> = emptySet(),
    /** How often each variant was added since the screen opened. */
    val added: Map<String, Int> = emptyMap(),
    /** Variants the server did not confirm; the row offers a retry. */
    val failed: Set<String> = emptySet(),
) {
    /** Results only show once the user typed something or chose a filter. */
    val hasSearch: Boolean get() = query.isNotBlank() || type != null || rarity != null
}

/**
 * Finds cards in the catalog and adds them to the collection.
 * The search starts once the user typed something or chose a filter.
 */
class ManualAddViewModel(private val api: Api) : ViewModel() {

    var state by mutableStateOf(ManualAddUiState())
        private set

    private var searching: Job? = null

    fun onQueryChange(value: String) {
        state = state.copy(query = value)
        // Searches once the user stops typing.
        search(delayMillis = 300)
    }

    fun selectType(type: String?) {
        state = state.copy(type = type)
        search()
    }

    fun selectRarity(rarity: String?) {
        state = state.copy(rarity = rarity)
        search()
    }

    fun resetFilters() {
        state = state.copy(type = null, rarity = null)
        search()
    }

    /** Starts over each time the screen opens, so old counts never look like the collection's. */
    fun reset() {
        searching?.cancel()
        state = ManualAddUiState()
        viewModelScope.launch {
            try {
                val filters = api.catalogFilters()
                state = state.copy(types = filters.types.orEmpty(), rarities = filters.rarities.orEmpty())
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                // Without filter options the search by name still works.
            }
        }
    }

    /** Runs the search for the current query and filters. A newer call cancels an older one. */
    fun search(delayMillis: Long = 0) {
        searching?.cancel()
        if (!state.hasSearch) {
            state = state.copy(results = emptyList(), hasMore = false, isSearching = false, searchFailed = false)
            return
        }
        val query = state.query.trim()
        val type = state.type
        val rarity = state.rarity
        searching = viewModelScope.launch {
            delay(delayMillis)
            state = state.copy(isSearching = true, searchFailed = false)
            try {
                val cards = api.searchCatalog(query, type, rarity)
                val results = cards.flatMap { card ->
                    card.variants.orEmpty().filter { it.isActive }.map { Printing(card, it) }
                }
                state = state.copy(results = results, hasMore = cards.size == CatalogPageSize, isSearching = false)
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                state = state.copy(isSearching = false, searchFailed = true)
            }
        }
    }

    /** Adds one copy of the variant; also used to retry after an error. */
    fun add(printing: Printing) {
        val id = printing.variant.id
        if (id in state.adding) return
        state = state.copy(adding = state.adding + id, failed = state.failed - id)
        viewModelScope.launch {
            try {
                api.addToCollection(id, quantity = 1)
                val count = (state.added[id] ?: 0) + 1
                state = state.copy(adding = state.adding - id, added = state.added + (id to count))
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                // The selection stays, so the user can send it again.
                state = state.copy(adding = state.adding - id, failed = state.failed + id)
            }
        }
    }
}
