package cardwise.friends

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import cardwise.api.Api
import cardwise.api.generated.models.CollectionEntryBody
import cardwise.api.generated.models.Profile
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** Entries per request; more are loaded while scrolling. */
private const val PageSize = 30

data class CollectorProfileUiState(
    /** Null while it loads. */
    val profile: Profile? = null,
    /** The friend's collection for [query]; stays empty for users who are not friends. */
    val entries: List<CollectionEntryBody> = emptyList(),
    val query: String = "",
    /** The profile could not be loaded; the screen offers a retry. */
    val loadFailed: Boolean = false,
    val isSearching: Boolean = false,
    /** The collection could not be searched; the list offers a retry. */
    val searchFailed: Boolean = false,
    /** All entries for [query] are loaded. */
    val endReached: Boolean = false,
    val isLoadingMore: Boolean = false,
    /** The next page could not be loaded; the end of the list offers a retry. */
    val moreFailed: Boolean = false,
    /** A change of the friendship is on its way to the server; the buttons wait for it. */
    val busy: Boolean = false,
    /** "Remove" waits for the user's confirmation. */
    val confirmRemoval: Boolean = false,
)

/**
 * Another collector's profile: card counts, the friendship and, for a friend, the collection with a search.
 * A change of the friendship is only shown once the server confirmed it: the profile is loaded anew after it.
 */
class CollectorProfileViewModel(private val api: Api) : ViewModel() {

    var state by mutableStateOf(CollectorProfileUiState())
        private set

    private var loading: Job? = null
    private var loadingMore: Job? = null

    /** Loads the profile and, for a friend, the first page of the collection; a newer call cancels an older one. */
    fun load(userId: String) {
        loading?.cancel()
        loadingMore?.cancel()
        state = CollectorProfileUiState()
        loading = viewModelScope.launch {
            state = try {
                loadProfile(userId, query = "")
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                CollectorProfileUiState(loadFailed = true)
            }
        }
    }

    fun onQueryChange(value: String) {
        state = state.copy(query = value)
        // Searches once the user stops typing.
        search(delayMillis = 300)
    }

    /** Loads the first page of the collection for the query anew; also retries after an error. */
    fun search(delayMillis: Long = 0) {
        val profile = state.profile ?: return
        loading?.cancel()
        loadingMore?.cancel()
        // Set right away, so no older page is added while the new search waits.
        state = state.copy(isSearching = true, searchFailed = false, isLoadingMore = false, moreFailed = false)
        loading = viewModelScope.launch {
            delay(delayMillis)
            try {
                val entries = api.friendCollection(profile.id, state.query, offset = 0, limit = PageSize)
                state = state.copy(entries = entries, endReached = entries.size < PageSize, isSearching = false)
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                state = state.copy(isSearching = false, searchFailed = true)
            }
        }
    }

    /** Loads the next page of the collection while scrolling; also retries after an error. */
    fun loadMore() {
        val profile = state.profile ?: return
        if (state.isSearching || state.isLoadingMore || state.endReached) return
        state = state.copy(isLoadingMore = true, moreFailed = false)
        loadingMore = viewModelScope.launch {
            try {
                val page = api.friendCollection(profile.id, state.query, offset = state.entries.size, limit = PageSize)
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

    fun sendRequest() = act { api.sendFriendRequest(it.id) }

    fun cancelRequest() = act { profile -> profile.requestId?.let { api.cancelFriendRequest(it) } }

    fun accept() = act { profile -> profile.requestId?.let { api.acceptFriendRequest(it) } }

    fun decline() = act { profile -> profile.requestId?.let { api.declineFriendRequest(it) } }

    fun askRemoval() {
        state = state.copy(confirmRemoval = true)
    }

    fun dismissRemoval() {
        state = state.copy(confirmRemoval = false)
    }

    fun confirmRemoval() {
        state = state.copy(confirmRemoval = false)
        act { api.removeFriend(it.id) }
    }

    /** Sends a change of the friendship, then loads the profile anew; taps while one is on its way are ignored. */
    private fun act(action: suspend (Profile) -> Unit) {
        val profile = state.profile ?: return
        if (state.busy) return
        loading?.cancel()
        loadingMore?.cancel()
        state = state.copy(busy = true)
        loading = viewModelScope.launch {
            state = try {
                action(profile)
                // The friendship decides whether the collection is shown.
                loadProfile(profile.id, state.query)
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                // The buttons stay as they were, so the user can try again.
                state.copy(busy = false)
            }
        }
    }

    private suspend fun loadProfile(userId: String, query: String): CollectorProfileUiState {
        val profile = api.userProfile(userId)
        // Only friends can see the collection.
        val entries = if (profile.friendship == Profile.Friendship.FRIENDS) {
            api.friendCollection(userId, query, offset = 0, limit = PageSize)
        } else {
            emptyList()
        }
        return CollectorProfileUiState(profile = profile, entries = entries, query = query, endReached = entries.size < PageSize)
    }
}
