package cardwise.trading

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import cardwise.api.Api
import cardwise.api.generated.apis.TradesApi.BoxListTradeOffers
import cardwise.api.generated.models.TradeOfferSummary
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

/** Offers loaded per page; more follow while scrolling. */
private const val PageSize = 20

data class TradingUiState(
    /** The open view: offers waiting for the user, offers the user sent, or answered ones. */
    val box: BoxListTradeOffers = BoxListTradeOffers.INCOMING,
    val offers: List<TradeOfferSummary> = emptyList(),
    /** Open offers waiting for the user, shown on the "Incoming" view. */
    val incomingCount: Long = 0,
    val isLoading: Boolean = true,
    /** The offers could not be loaded; the screen offers a retry. */
    val loadFailed: Boolean = false,
    /** True once the last page is loaded. */
    val endReached: Boolean = true,
    val isLoadingMore: Boolean = false,
    /** The next page could not be loaded; the list offers a retry at its end. */
    val moreFailed: Boolean = false,
)

/** The trading tab: the user's trade offers, one view per box. */
class TradingViewModel(private val api: Api) : ViewModel() {

    var state by mutableStateOf(TradingUiState())
        private set

    private var loading: Job? = null
    private var loadingMore: Job? = null

    /** Loads the open view anew: when the tab opens and to retry. */
    fun refresh() = load()

    fun selectBox(box: BoxListTradeOffers) {
        if (box == state.box) return
        state = state.copy(box = box, offers = emptyList())
        load()
    }

    /** Loads the first page of the open view and the count of incoming offers. A newer call cancels an older one. */
    private fun load() {
        loading?.cancel()
        loadingMore?.cancel()
        state = state.copy(isLoading = true, loadFailed = false, isLoadingMore = false, moreFailed = false)
        loading = viewModelScope.launch {
            try {
                val offers = api.listTrades(state.box, offset = 0, limit = PageSize)
                val counts = api.tradeCounts()
                state = state.copy(
                    offers = offers,
                    incomingCount = counts.incoming,
                    endReached = offers.size < PageSize,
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
                val page = api.listTrades(state.box, offset = state.offers.size, limit = PageSize)
                // An offer answered in the meantime moves the pages, so one can come twice.
                val known = state.offers.map { it.id }.toSet()
                state = state.copy(
                    offers = state.offers + page.filter { it.id !in known },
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
}
