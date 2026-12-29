package cardwise.trading

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import cardwise.api.Api
import cardwise.api.generated.models.TradeOffer
import io.ktor.client.plugins.ClientRequestException
import io.ktor.http.HttpStatusCode
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

/** What the user can answer to an open offer. */
enum class TradeAnswer { Accept, Decline, Withdraw }

/** Why an answer did not go through. */
enum class TradeFailure {
    /** One of the two no longer has the cards of the offer. */
    CardsMissing,

    /** Anything else, e.g. no connection. */
    Other,
}

data class TradeOfferUiState(
    /** Null while it loads. */
    val offer: TradeOffer? = null,
    /** The offer could not be loaded; the screen offers a retry. */
    val loadFailed: Boolean = false,
    /** An answer is on its way to the server; the buttons wait for it. */
    val busy: Boolean = false,
    /** The answer that waits for the user's confirmation. */
    val confirm: TradeAnswer? = null,
    /** Set when the last answer did not go through. */
    val failure: TradeFailure? = null,
)

/**
 * One trade offer with the cards of both sides and the answers to it.
 * An answer is only shown once the server confirmed it.
 */
class TradeOfferViewModel(private val api: Api) : ViewModel() {

    var state by mutableStateOf(TradeOfferUiState())
        private set

    private var loading: Job? = null

    /** Loads the offer; a newer call cancels an older one. Also retries after an error. */
    fun load(id: String) {
        loading?.cancel()
        state = TradeOfferUiState()
        loading = viewModelScope.launch {
            state = try {
                TradeOfferUiState(offer = api.trade(id))
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                TradeOfferUiState(loadFailed = true)
            }
        }
    }

    fun ask(answer: TradeAnswer) {
        state = state.copy(confirm = answer)
    }

    fun dismiss() {
        state = state.copy(confirm = null)
    }

    /** Sends the answer the user confirmed; taps while one is on its way are ignored. */
    fun confirm() {
        val answer = state.confirm ?: return
        val id = state.offer?.id ?: return
        if (state.busy) return
        state = state.copy(busy = true, confirm = null, failure = null)
        loading = viewModelScope.launch {
            state = try {
                val answered = when (answer) {
                    TradeAnswer.Accept -> api.acceptTrade(id)
                    TradeAnswer.Decline -> api.declineTrade(id)
                    TradeAnswer.Withdraw -> api.cancelTrade(id)
                }
                state.copy(offer = answered, busy = false)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                state.copy(busy = false, failure = TradeFailure.Other).afterConflict(e, id)
            }
        }
    }

    /**
     * The server refuses an answer with a conflict when the offer was answered in the meantime or cards are gone.
     * The offer loaded anew tells which: an answered one shows its new status, an open one lacks cards.
     */
    private suspend fun TradeOfferUiState.afterConflict(error: Exception, id: String): TradeOfferUiState {
        if ((error as? ClientRequestException)?.response?.status != HttpStatusCode.Conflict) return this
        return try {
            val fresh = api.trade(id)
            copy(offer = fresh, failure = TradeFailure.CardsMissing.takeIf { fresh.status == TradeOffer.Status.PENDING })
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            this
        }
    }
}
