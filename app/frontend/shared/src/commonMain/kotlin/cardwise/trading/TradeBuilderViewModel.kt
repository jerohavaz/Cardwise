package cardwise.trading

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import cardwise.api.Api
import cardwise.api.generated.models.CollectionEntryBody
import cardwise.api.generated.models.EntryBody
import cardwise.api.generated.models.Friend
import cardwise.api.generated.models.TradeItem
import cardwise.api.generated.models.TradeItemInput
import cardwise.api.generated.models.TradeUser
import io.ktor.client.plugins.ClientRequestException
import io.ktor.http.HttpStatusCode
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

/** Cards loaded per page and side; more follow while scrolling. */
private const val PageSize = 30

/** The longest message the backend takes. */
private const val MaxMessageLength = 500

/** The two card lists of the builder. */
enum class BuilderSide { Mine, Theirs }

data class TradeBuilderUiState(
    /** The friends to pick from, while no friend is chosen. */
    val friends: List<Friend> = emptyList(),
    /** The friend to trade with; null while the user picks one. */
    val friend: TradeUser? = null,
    /** The open list. */
    val side: BuilderSide = BuilderSide.Mine,
    val mine: List<EntryBody> = emptyList(),
    val theirs: List<CollectionEntryBody> = emptyList(),
    /** Picked copies of the user's cards, by variant id. */
    val give: Map<String, Int> = emptyMap(),
    /** Picked copies of the friend's cards, by variant id. */
    val get: Map<String, Int> = emptyMap(),
    val isLoading: Boolean = true,
    /** The friends or the cards could not be loaded; the screen offers a retry. */
    val loadFailed: Boolean = false,
    val mineEndReached: Boolean = true,
    val theirsEndReached: Boolean = true,
    val isLoadingMore: Boolean = false,
    /** The next page could not be loaded; the list offers a retry at its end. */
    val moreFailed: Boolean = false,
    /** The summary with the message and the send button is open. */
    val reviewing: Boolean = false,
    val message: String = "",
    val isSending: Boolean = false,
    /** Set when the server did not take the offer; the input stays as it is. */
    val failure: TradeFailure? = null,
) {
    val giveCount: Int get() = give.values.sum()
    val getCount: Int get() = get.values.sum()

    /** An offer needs at least one card, on either side. */
    val canSend: Boolean get() = give.isNotEmpty() || get.isNotEmpty()
}

/** Sets how many copies of a variant are picked; 0 takes the card out again. */
internal fun Map<String, Int>.picking(variantId: String, quantity: Int): Map<String, Int> =
    if (quantity > 0) this + (variantId to quantity) else this - variantId

/**
 * Builds a trade offer in two steps: pick a friend, then the cards of both sides.
 * A counter offer starts with the friend and the cards of the offer it answers.
 */
class TradeBuilderViewModel(private val api: Api) : ViewModel() {

    var state by mutableStateOf(TradeBuilderUiState())
        private set

    private var loading: Job? = null
    private var loadingMore: Job? = null

    /**
     * Starts an offer anew. With [friendId] the friend is set, with [counterOfferId] the friend and the cards
     * come from that offer; with neither, the user picks a friend first.
     */
    fun start(friendId: String?, counterOfferId: String?) {
        // Nothing of an earlier offer stays, also when loading fails.
        state = TradeBuilderUiState()
        load {
            when {
                counterOfferId != null -> {
                    val offer = api.trade(counterOfferId)
                    withCards(TradeBuilderUiState(friend = offer.partner, give = offer.youGive.picked(), get = offer.youGet.picked()))
                }
                friendId != null -> {
                    val profile = api.userProfile(friendId)
                    withCards(TradeBuilderUiState(friend = TradeUser(avatarUrl = profile.avatarUrl, id = friendId, username = profile.username)))
                }
                else -> TradeBuilderUiState(friends = api.listFriends(), isLoading = false)
            }
        }
    }

    /** Step 1: the friend to trade with. */
    fun pick(friend: Friend) = load {
        withCards(TradeBuilderUiState(friends = state.friends, friend = TradeUser(avatarUrl = friend.avatarUrl, id = friend.id, username = friend.username)))
    }

    /** Loads a step of the builder; a newer call cancels an older one. */
    private fun load(step: suspend () -> TradeBuilderUiState) {
        loading?.cancel()
        loadingMore?.cancel()
        state = state.copy(isLoading = true, loadFailed = false)
        loading = viewModelScope.launch {
            state = try {
                step()
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                state.copy(isLoading = false, loadFailed = true)
            }
        }
    }

    /** Adds the first page of both collections. */
    private suspend fun withCards(base: TradeBuilderUiState): TradeBuilderUiState {
        val mine = api.listCollection(query = "", type = null, rarity = null, offset = 0, limit = PageSize)
        val theirs = api.friendCollection(checkNotNull(base.friend).id, query = "", offset = 0, limit = PageSize)
        return base.copy(
            mine = mine,
            theirs = theirs,
            mineEndReached = mine.size < PageSize,
            theirsEndReached = theirs.size < PageSize,
            isLoading = false,
        )
    }

    fun selectSide(side: BuilderSide) {
        loadingMore?.cancel()
        state = state.copy(side = side, isLoadingMore = false, moreFailed = false)
    }

    /** Sets how many copies of a card of the open list go into the offer. */
    fun setQuantity(variantId: String, quantity: Int) {
        state = when (state.side) {
            BuilderSide.Mine -> state.copy(give = state.give.picking(variantId, quantity))
            BuilderSide.Theirs -> state.copy(get = state.get.picking(variantId, quantity))
        }
    }

    /** Loads the next page of the open list while scrolling; also retries after an error. */
    fun loadMore() {
        val friend = state.friend ?: return
        val side = state.side
        val endReached = if (side == BuilderSide.Mine) state.mineEndReached else state.theirsEndReached
        if (state.isLoading || state.isLoadingMore || endReached) return
        state = state.copy(isLoadingMore = true, moreFailed = false)
        loadingMore = viewModelScope.launch {
            try {
                // A card added or traded in the meantime moves the pages, so one can come twice.
                state = if (side == BuilderSide.Mine) {
                    val page = api.listCollection(query = "", type = null, rarity = null, offset = state.mine.size, limit = PageSize)
                    val known = state.mine.map { it.id }.toSet()
                    state.copy(mine = state.mine + page.filter { it.id !in known }, mineEndReached = page.size < PageSize, isLoadingMore = false)
                } else {
                    val page = api.friendCollection(friend.id, query = "", offset = state.theirs.size, limit = PageSize)
                    val known = state.theirs.map { it.id }.toSet()
                    state.copy(theirs = state.theirs + page.filter { it.id !in known }, theirsEndReached = page.size < PageSize, isLoadingMore = false)
                }
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                state = state.copy(isLoadingMore = false, moreFailed = true)
            }
        }
    }

    /** Opens the summary with the message and the send button. */
    fun review() {
        state = state.copy(reviewing = true, failure = null)
    }

    fun dismissReview() {
        state = state.copy(reviewing = false)
    }

    fun onMessageChange(value: String) {
        state = state.copy(message = value.take(MaxMessageLength))
    }

    /**
     * Sends the offer, as an answer to [counterOfferId] if there is one, and hands the new offer's id to [onSent].
     * If the server does not take it, the input stays and the summary shows why.
     */
    fun send(counterOfferId: String?, onSent: (String) -> Unit) {
        val friend = state.friend ?: return
        if (state.isSending || !state.canSend) return
        state = state.copy(isSending = true, failure = null)
        viewModelScope.launch {
            state = try {
                val give = state.give.toItems()
                val get = state.get.toItems()
                val message = state.message.trim().ifEmpty { null }
                val offer = if (counterOfferId == null) {
                    api.createTrade(friend.id, give, get, message)
                } else {
                    api.counterTrade(counterOfferId, give, get, message)
                }
                onSent(offer.id)
                state.copy(isSending = false, reviewing = false)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                // A conflict means that picked cards are gone, or that the offer to answer was answered in the meantime.
                val conflict = (e as? ClientRequestException)?.response?.status == HttpStatusCode.Conflict
                state.copy(isSending = false, failure = if (conflict) TradeFailure.CardsMissing else TradeFailure.Other)
            }
        }
    }
}

/** The cards of an offer as picked quantities by variant id. */
private fun List<TradeItem>.picked(): Map<String, Int> = associate { it.variant.id to it.quantity }

private fun Map<String, Int>.toItems(): List<TradeItemInput> =
    map { (variantId, quantity) -> TradeItemInput(quantity = quantity, variantId = variantId) }
