package cardwise.card

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import cardwise.api.Api
import cardwise.api.generated.models.CardResponse
import cardwise.api.generated.models.Variant
import cardwise.designsystem.components.BadgeTone
import cardwise.designsystem.components.BottomSheet
import cardwise.designsystem.components.ButtonVariant
import cardwise.designsystem.components.CardwiseBadge
import cardwise.designsystem.components.CardwiseButton
import cardwise.designsystem.components.Panel
import cardwise.designsystem.icons.CardwiseIcon
import cardwise.designsystem.theme.CardwiseTheme
import cardwise.format.formatEuro
import cardwise.shared.generated.resources.Res
import cardwise.shared.generated.resources.details_add
import cardwise.shared.generated.resources.details_no_price
import cardwise.shared.generated.resources.manual_add
import cardwise.shared.generated.resources.manual_add_failed
import cardwise.shared.generated.resources.manual_added
import cardwise.shared.generated.resources.manual_adding
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import org.jetbrains.compose.resources.stringResource

/**
 * Adds card variants to the collection, one copy per tap, and keeps each variant's progress for its row.
 * Used by the manual search and the card details.
 */
class CollectionAdder(private val api: Api, private val scope: CoroutineScope) {

    /** Variants on their way to the server. */
    var adding by mutableStateOf(emptySet<String>())
        private set

    /** How often each variant was added since the last reset. */
    var added by mutableStateOf(emptyMap<String, Int>())
        private set

    /** Variants the server did not confirm; their row offers a retry. */
    var failed by mutableStateOf(emptySet<String>())
        private set

    /** Adds one copy of the variant; also used to retry after an error. */
    fun add(variantId: String) {
        if (variantId in adding) return
        adding = adding + variantId
        failed = failed - variantId
        scope.launch {
            try {
                api.addToCollection(variantId, quantity = 1)
                added = added + (variantId to (added[variantId] ?: 0) + 1)
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                // The selection stays, so the user can send it again.
                failed = failed + variantId
            } finally {
                adding = adding - variantId
            }
        }
    }

    /** Clears the counts, so old ones never look like the collection's. */
    fun reset() {
        added = emptyMap()
        failed = emptySet()
    }
}

/** The card's variants that can still be collected. */
fun CardResponse.activeVariants(): List<Variant> = variants.orEmpty().filter { it.isActive }

/**
 * Sheet listing the card's variants with their price, each with its own add button.
 * Used by the manual search and the card details, so adding always looks the same.
 */
@Composable
fun AddToCollectionSheet(card: CardResponse, adder: CollectionAdder, onDismiss: () -> Unit) {
    BottomSheet(title = stringResource(Res.string.details_add), onDismiss = onDismiss) {
        Column(
            modifier = Modifier.padding(top = 14.dp).verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            card.activeVariants().forEach { variant ->
                AddRow(
                    card = card,
                    title = variantName(variant),
                    // A missing price is never shown as 0 €.
                    subtitle = variant.trendPrice()?.let(::formatEuro) ?: stringResource(Res.string.details_no_price),
                    addedCount = adder.added[variant.id],
                    isAdding = variant.id in adder.adding,
                    failed = variant.id in adder.failed,
                    onAdd = { adder.add(variant.id) },
                )
            }
        }
    }
}

/**
 * A card with its add button. A badge shows how often it was added; a failed add gets a retry line
 * below the row. [onClick] opens the card, e.g. its details.
 */
@Composable
fun AddRow(
    card: CardResponse,
    title: String,
    subtitle: String,
    addedCount: Int?,
    isAdding: Boolean,
    failed: Boolean,
    onAdd: () -> Unit,
    onClick: (() -> Unit)? = null,
) {
    val colors = CardwiseTheme.colors
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Panel(contentPadding = 11.dp, onClick = onClick) {
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
                CardThumbnail(card)
                Column(Modifier.weight(1f)) {
                    Text(
                        title,
                        style = CardwiseTheme.typography.labelStrong,
                        color = colors.text,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        subtitle,
                        style = CardwiseTheme.typography.caption,
                        color = colors.muted,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.padding(top = 4.dp),
                    )
                }
                if (addedCount != null) {
                    CardwiseBadge(stringResource(Res.string.manual_added, addedCount), tone = BadgeTone.Success)
                }
                CardwiseButton(
                    text = stringResource(if (isAdding) Res.string.manual_adding else Res.string.manual_add),
                    onClick = onAdd,
                    variant = ButtonVariant.Soft,
                    icon = if (isAdding) null else CardwiseIcon.Plus,
                    enabled = !isAdding,
                )
            }
        }
        if (failed) {
            Text(
                text = stringResource(Res.string.manual_add_failed),
                style = CardwiseTheme.typography.caption,
                color = colors.danger,
                modifier = Modifier.clickable(onClick = onAdd).padding(horizontal = 11.dp, vertical = 4.dp),
            )
        }
    }
}
