package cardwise.pokedex

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import cardwise.api.Api
import cardwise.api.generated.apis.CatalogApi.SortSearchCatalog
import cardwise.api.generated.models.CardResponse
import cardwise.card.CollectionAdder
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** Cards per request; more are loaded while scrolling. */
private const val PageSize = 30

/** Sort orders offered in the filter sheet, in the order of Figma. */
enum class PokedexSort(val api: SortSearchCatalog) {
    Newest(SortSearchCatalog.NEWEST),
    Name(SortSearchCatalog.NAME),
    PriceAscending(SortSearchCatalog.PRICE_ASC),
    PriceDescending(SortSearchCatalog.PRICE_DESC),
}

data class PokedexUiState(
    val query: String = "",
    /** Filter options from the catalog. */
    val types: List<String> = emptyList(),
    val rarities: List<String> = emptyList(),
    /** Selected filters; null means all. */
    val type: String? = null,
    val rarity: String? = null,
    val sort: PokedexSort = PokedexSort.Newest,
    val cards: List<CardResponse> = emptyList(),
    val isLoading: Boolean = false,
    /** The last request failed; the list offers a retry. */
    val loadFailed: Boolean = false,
    /** The backend has no more cards for this search. */
    val endReached: Boolean = false,
)

/** The whole catalog, searchable, filterable and sortable, loaded page by page while scrolling. */
class PokedexViewModel(private val api: Api) : ViewModel() {

    var state by mutableStateOf(PokedexUiState())
        private set

    /** Adds the variants from the "Zur Sammlung" sheet of a tile. */
    val adder = CollectionAdder(api, viewModelScope)

    private var loading: Job? = null

    init {
        reload()
        viewModelScope.launch {
            try {
                val filters = api.catalogFilters()
                state = state.copy(types = filters.types.orEmpty(), rarities = filters.rarities.orEmpty())
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                // Without filter options the search still works.
            }
        }
    }

    fun onQueryChange(value: String) {
        state = state.copy(query = value)
        // Searches once the user stops typing.
        reload(delayMillis = 300)
    }

    fun selectType(type: String?) {
        state = state.copy(type = type)
        reload()
    }

    fun applyFilters(rarity: String?, sort: PokedexSort) {
        state = state.copy(rarity = rarity, sort = sort)
        reload()
    }

    fun resetFilters() {
        state = state.copy(type = null, rarity = null, sort = PokedexSort.Newest)
        reload()
    }

    /** Starts the list from the beginning; a newer call cancels an older one. */
    fun reload(delayMillis: Long = 0) {
        loading?.cancel()
        state = state.copy(cards = emptyList(), endReached = false, loadFailed = false, isLoading = true)
        loading = viewModelScope.launch {
            delay(delayMillis)
            loadPage()
        }
    }

    /** Loads the next page, unless one is loading or the end is reached. Also retries after an error. */
    fun loadMore() {
        if (state.isLoading || state.endReached) return
        // Set right away, so several calls in one frame load the page only once.
        state = state.copy(isLoading = true, loadFailed = false)
        loading = viewModelScope.launch { loadPage() }
    }

    private suspend fun loadPage() {
        try {
            val page = api.searchCatalog(
                query = state.query.trim(),
                type = state.type,
                rarity = state.rarity,
                sort = state.sort.api,
                offset = state.cards.size,
                limit = PageSize,
            )
            // The catalog can shift between two pages; a card listed twice would crash the grid, whose keys are the ids.
            val cards = (state.cards + page).distinctBy { it.id }
            state = state.copy(cards = cards, endReached = page.size < PageSize, isLoading = false)
        } catch (e: CancellationException) {
            // Only a newer search cancels, and it sets its own state.
            throw e
        } catch (_: Exception) {
            state = state.copy(isLoading = false, loadFailed = true)
        }
    }
}
