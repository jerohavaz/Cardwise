package cardwise.collection

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import cardwise.api.Api
import cardwise.api.generated.models.EntryBody
import cardwise.api.generated.models.Summary
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** Entries per request; more are loaded while scrolling. */
private const val PageSize = 30

data class CollectionUiState(
    /** Numbers for the whole collection, independent of search and filters; null while unknown. */
    val summary: Summary? = null,
    val entries: List<EntryBody> = emptyList(),
    val types: List<String> = emptyList(),
    val rarities: List<String> = emptyList(),
    val query: String = "",
    /** Selected type; null shows all types. */
    val type: String? = null,
    /** Selected rarity; null shows all rarities. */
    val rarity: String? = null,
    val isLoading: Boolean = true,
    /** The list could not be loaded; the screen offers a retry. */
    val loadFailed: Boolean = false,
    /** All entries for the current search are loaded. */
    val endReached: Boolean = false,
    val isLoadingMore: Boolean = false,
    /** The next page could not be loaded; the end of the list offers a retry. */
    val moreFailed: Boolean = false,
    /** Changes the server did not confirm, by entry id: the wanted quantity, or 0 to remove the entry. */
    val unsaved: Map<String, Int> = emptyMap(),
    /** Entry whose removal waits for the user's confirmation. */
    val removal: EntryBody? = null,
)

/**
 * The user's collection: list, search, filters, quantity changes and removal.
 * A change is only shown once the server confirmed it; a failed change can be sent again.
 */
class CollectionViewModel(private val api: Api) : ViewModel() {

    var state by mutableStateOf(CollectionUiState())
        private set

    /** Entries with a change on its way to the server; further taps on them are ignored. */
    private val saving = mutableSetOf<String>()
    private var loading: Job? = null
    private var loadingMore: Job? = null
    private var loadingSummary: Job? = null

    /** Loads the list and the summary anew: when the tab opens and to retry after an error. */
    fun refresh() {
        load()
        loadSummary()
    }

    fun onQueryChange(value: String) {
        state = state.copy(query = value)
        // Searches once the user stops typing.
        load(delayMillis = 300)
    }

    fun selectType(type: String?) {
        state = state.copy(type = type)
        load()
    }

    fun selectRarity(rarity: String?) {
        state = state.copy(rarity = rarity)
        load()
    }

    fun resetFilters() {
        state = state.copy(type = null, rarity = null)
        load()
    }

    /** Loads the summary; a newer call cancels an older one. */
    private fun loadSummary() {
        loadingSummary?.cancel()
        loadingSummary = viewModelScope.launch {
            val summary = try {
                api.collectionSummary()
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                // No numbers are better than outdated ones.
                null
            }
            state = state.copy(summary = summary)
        }
    }

    /** Loads the first page of entries and the filter options. A newer call cancels an older one. */
    private fun load(delayMillis: Long = 0) {
        loading?.cancel()
        loadingMore?.cancel()
        // Set right away, so no older page is added while the new search waits.
        state = state.copy(isLoading = true, loadFailed = false, isLoadingMore = false, moreFailed = false)
        loading = viewModelScope.launch {
            delay(delayMillis)
            try {
                val entries = api.listCollection(state.query, state.type, state.rarity, offset = 0, limit = PageSize)
                val filters = api.collectionFilters()
                state = state.copy(
                    entries = entries,
                    endReached = entries.size < PageSize,
                    types = filters.types.orEmpty(),
                    rarities = filters.rarities.orEmpty(),
                    isLoading = false,
                )
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                state = state.copy(isLoading = false, loadFailed = true)
            }
        }
    }

    /** Loads the next page while scrolling; also retries after an error. */
    fun loadMore() {
        if (state.isLoading || state.isLoadingMore || state.endReached) return
        state = state.copy(isLoadingMore = true, moreFailed = false)
        loadingMore = viewModelScope.launch {
            try {
                // Removed entries left the server's list too, so the loaded count is the right offset.
                val page = api.listCollection(state.query, state.type, state.rarity, offset = state.entries.size, limit = PageSize)
                val known = state.entries.map { it.id }.toSet()
                state = state.copy(
                    entries = state.entries + page.filter { it.id !in known },
                    endReached = page.size < PageSize,
                    isLoadingMore = false,
                )
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                state = state.copy(isLoadingMore = false, moreFailed = true)
            }
        }
    }

    /** "−" at quantity 1 asks to remove the card instead. */
    fun changeQuantity(entry: EntryBody, quantity: Int) {
        if (quantity < 1) askRemoval(entry) else save(entry.id, quantity)
    }

    fun askRemoval(entry: EntryBody) {
        state = state.copy(removal = entry)
    }

    fun dismissRemoval() {
        state = state.copy(removal = null)
    }

    fun confirmRemoval() {
        val entry = state.removal ?: return
        state = state.copy(removal = null)
        save(entry.id, 0)
    }

    /** Sends a change that failed again. */
    fun retry(entryId: String) {
        val quantity = state.unsaved[entryId] ?: return
        save(entryId, quantity)
    }

    /** Sends a new quantity; 0 removes the entry. The list only changes once the server confirmed it. */
    private fun save(entryId: String, quantity: Int) {
        if (!saving.add(entryId)) return
        state = state.copy(unsaved = state.unsaved - entryId)
        viewModelScope.launch {
            try {
                if (quantity == 0) {
                    api.removeEntry(entryId)
                    state = state.copy(entries = state.entries.filter { it.id != entryId })
                } else {
                    val updated = api.setQuantity(entryId, quantity)
                    state = state.copy(entries = state.entries.map { if (it.id == entryId) updated else it })
                }
                loadSummary()
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                // Keep the change so the user can send it again.
                state = state.copy(unsaved = state.unsaved + (entryId to quantity))
            } finally {
                saving.remove(entryId)
            }
        }
    }
}
