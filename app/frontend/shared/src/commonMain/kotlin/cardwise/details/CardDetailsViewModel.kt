package cardwise.details

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import cardwise.api.Api
import cardwise.api.generated.models.CardResponse
import cardwise.api.generated.models.PriceSnapshot
import cardwise.api.generated.models.Variant
import cardwise.card.CollectionAdder
import cardwise.card.activeVariants
import cardwise.card.trendPrice
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

/** The variant of a card the user owns, and how many. */
data class OwnedVariant(val variantId: String, val quantity: Int)

data class CardDetailsUiState(
    val card: CardResponse? = null,
    val loadFailed: Boolean = false,
    /** Variant whose price history the market tab shows. */
    val variantId: String? = null,
    /** Price history of [variantId], newest first; null while it loads. */
    val history: List<PriceSnapshot>? = null,
    val historyFailed: Boolean = false,
)

/** Loads one catalog card with the price history of one variant and adds its variants to the collection. */
class CardDetailsViewModel(private val api: Api) : ViewModel() {

    var state by mutableStateOf(CardDetailsUiState())
        private set

    /** Adds the card's variants from the "Zur Sammlung" sheet. */
    val adder = CollectionAdder(api, viewModelScope)

    private var loading: Job? = null
    private var historyLoading: Job? = null

    /**
     * Loads the card and the price history of [variantId], or of its first variant if that has no price;
     * a newer call cancels an older one.
     */
    fun load(cardId: String, variantId: String? = null) {
        loading?.cancel()
        historyLoading?.cancel()
        state = CardDetailsUiState()
        loading = viewModelScope.launch {
            state = try {
                CardDetailsUiState(card = api.card(cardId))
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                CardDetailsUiState(loadFailed = true)
            }
            val variants = state.card?.marketVariants().orEmpty()
            (variants.firstOrNull { it.id == variantId } ?: variants.firstOrNull())?.let { selectVariant(it.id) }
        }
    }

    /** Shows the price history of another variant. */
    fun selectVariant(variantId: String) {
        val card = state.card ?: return
        historyLoading?.cancel()
        state = state.copy(variantId = variantId, history = null, historyFailed = false)
        historyLoading = viewModelScope.launch {
            state = try {
                state.copy(history = api.priceHistory(card.id, variantId))
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                state.copy(historyFailed = true)
            }
        }
    }
}

/** The card's variants with a price; only these have a price history for the market tab. */
fun CardResponse.marketVariants(): List<Variant> = activeVariants().filter { it.trendPrice() != null }
