package cardwise.collection

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import cardwise.api.Api
import cardwise.api.generated.models.EntryBody
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

data class CollectionUiState(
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

    /** Loads the entries and the filter options. A newer call cancels an older one. */
    fun load(delayMillis: Long = 0) {
        loading?.cancel()
        loading = viewModelScope.launch {
            delay(delayMillis)
            state = state.copy(isLoading = true, loadFailed = false)
            try {
                val entries = api.listCollection(state.query, state.type, state.rarity)
                val filters = api.collectionFilters()
                state = state.copy(
                    entries = entries,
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
