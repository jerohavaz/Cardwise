package cardwise.friends

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import cardwise.api.Api
import cardwise.api.generated.models.Friend
import cardwise.api.generated.models.FriendRequest
import cardwise.api.generated.models.SearchResult
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** Usernames only have letters, digits and "_" (3–30), so other input finds no one. */
private val UsernamePart = Regex("[a-zA-Z0-9_]{1,30}")

enum class FriendsView { Friends, Requests }

data class FriendsUiState(
    val friends: List<Friend> = emptyList(),
    val incoming: List<FriendRequest> = emptyList(),
    val outgoing: List<FriendRequest> = emptyList(),
    /** Other users found for [query], shown below the friends. */
    val results: List<SearchResult> = emptyList(),
    val query: String = "",
    val view: FriendsView = FriendsView.Friends,
    val isLoading: Boolean = true,
    /** Friends or requests could not be loaded; the screen offers a retry. */
    val loadFailed: Boolean = false,
    val isSearching: Boolean = false,
    /** Users and requests with an action on its way to the server; their buttons wait for it. */
    val busy: Set<String> = emptySet(),
)

/**
 * The friends tab: friends, open requests and the search for other users.
 * A request changes only once the server confirmed it: after every action the lists are loaded anew.
 */
class FriendsViewModel(private val api: Api) : ViewModel() {

    var state by mutableStateOf(FriendsUiState())
        private set

    private var loading: Job? = null
    private var searching: Job? = null

    /** Loads friends, requests and the search results anew: when the tab opens and to retry. */
    fun refresh() {
        load()
        search()
    }

    fun onQueryChange(value: String) {
        state = state.copy(query = value)
        // Searches once the user stops typing.
        search(delayMillis = 300)
    }

    fun selectView(view: FriendsView) {
        state = state.copy(view = view)
    }

    fun sendRequest(userId: String) = act(userId) { api.sendFriendRequest(userId) }

    fun accept(requestId: String) = act(requestId) { api.acceptFriendRequest(requestId) }

    fun decline(requestId: String) = act(requestId) { api.declineFriendRequest(requestId) }

    fun cancel(requestId: String) = act(requestId) { api.cancelFriendRequest(requestId) }

    private fun load() {
        loading?.cancel()
        state = state.copy(isLoading = true, loadFailed = false)
        loading = viewModelScope.launch {
            try {
                loadLists()
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                state = state.copy(isLoading = false, loadFailed = true)
            }
        }
    }

    private fun search(delayMillis: Long = 0) {
        searching?.cancel()
        if (!UsernamePart.matches(state.query.trim())) {
            state = state.copy(results = emptyList(), isSearching = false)
            return
        }
        state = state.copy(isSearching = true)
        searching = viewModelScope.launch {
            delay(delayMillis)
            try {
                loadResults()
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                // Without results only the friends stay; the next input searches again.
                state = state.copy(results = emptyList(), isSearching = false)
            }
        }
    }

    /** Sends an action, then loads the lists anew; taps on a user or request that is already busy are ignored. */
    private fun act(id: String, action: suspend () -> Unit) {
        if (id in state.busy) return
        state = state.copy(busy = state.busy + id)
        viewModelScope.launch {
            try {
                action()
                loadLists()
                if (UsernamePart.matches(state.query.trim())) loadResults()
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                // The buttons stay as they were, so the user can try again.
            } finally {
                state = state.copy(busy = state.busy - id)
            }
        }
    }

    private suspend fun loadLists() {
        val friends = api.listFriends()
        val requests = api.listFriendRequests()
        state = state.copy(
            friends = friends,
            incoming = requests.incoming.orEmpty(),
            outgoing = requests.outgoing.orEmpty(),
            isLoading = false,
            loadFailed = false,
        )
    }

    private suspend fun loadResults() {
        val results = api.searchUsers(state.query.trim())
        state = state.copy(results = results, isSearching = false)
    }
}
