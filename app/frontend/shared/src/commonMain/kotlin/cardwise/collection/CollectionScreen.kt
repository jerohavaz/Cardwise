package cardwise.collection

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.unit.dp
import cardwise.ApiBaseUrl
import cardwise.api.generated.models.EntryBody
import cardwise.designsystem.components.BottomSheet
import cardwise.designsystem.components.ButtonVariant
import cardwise.designsystem.components.CardArtwork
import cardwise.designsystem.components.CardwiseButton
import cardwise.designsystem.components.CardwiseIconButton
import cardwise.designsystem.components.Chip
import cardwise.designsystem.components.ChipRow
import cardwise.designsystem.components.CollectionItemRow
import cardwise.designsystem.components.ConfirmSheet
import cardwise.designsystem.components.EmptyState
import cardwise.designsystem.components.IconButtonVariant
import cardwise.designsystem.components.ScreenHeader
import cardwise.designsystem.components.SearchField
import cardwise.designsystem.components.SectionHeader
import cardwise.designsystem.components.StatsRow
import cardwise.designsystem.icons.CardwiseIcon
import cardwise.designsystem.theme.CardwiseTheme
import cardwise.shared.generated.resources.Res
import cardwise.shared.generated.resources.collection_count
import cardwise.shared.generated.resources.collection_empty_message
import cardwise.shared.generated.resources.collection_empty_title
import cardwise.shared.generated.resources.collection_error_message
import cardwise.shared.generated.resources.collection_error_title
import cardwise.shared.generated.resources.collection_eyebrow
import cardwise.shared.generated.resources.collection_filter_active_rarity
import cardwise.shared.generated.resources.collection_filter_all
import cardwise.shared.generated.resources.collection_filter_apply
import cardwise.shared.generated.resources.collection_filter_rarity
import cardwise.shared.generated.resources.collection_filter_reset
import cardwise.shared.generated.resources.collection_filter_title
import cardwise.shared.generated.resources.collection_manual
import cardwise.shared.generated.resources.collection_my_cards
import cardwise.shared.generated.resources.collection_remove_confirm
import cardwise.shared.generated.resources.collection_remove_message
import cardwise.shared.generated.resources.collection_remove_title
import cardwise.shared.generated.resources.collection_retry
import cardwise.shared.generated.resources.collection_scan
import cardwise.shared.generated.resources.collection_search_placeholder
import cardwise.shared.generated.resources.collection_stat_total
import cardwise.shared.generated.resources.collection_stat_unique
import cardwise.shared.generated.resources.collection_stat_value
import cardwise.shared.generated.resources.collection_subtitle
import cardwise.shared.generated.resources.collection_unsaved_quantity
import cardwise.shared.generated.resources.collection_unsaved_removal
import cardwise.shared.generated.resources.nav_collection
import cardwise.shared.generated.resources.variant_holo
import cardwise.shared.generated.resources.variant_normal
import cardwise.shared.generated.resources.variant_reverse
import coil3.compose.AsyncImage
import kotlin.math.roundToLong
import org.jetbrains.compose.resources.stringResource

/** The collection tab: the user's cards with search, filters, quantities and removal. */
@Composable
fun CollectionScreen(viewModel: CollectionViewModel, onScan: () -> Unit) {
    val state = viewModel.state
    var showFilter by remember { mutableStateOf(false) }

    // Reloads whenever the tab is opened, so the list shows the server's current state.
    LaunchedEffect(Unit) { viewModel.load() }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(bottom = 16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        item {
            ScreenHeader(
                eyebrow = stringResource(Res.string.collection_eyebrow),
                title = stringResource(Res.string.nav_collection),
                subtitle = stringResource(Res.string.collection_subtitle),
                action = {
                    CardwiseIconButton(
                        icon = CardwiseIcon.Camera,
                        onClick = onScan,
                        contentDescription = stringResource(Res.string.collection_scan),
                        variant = IconButtonVariant.Soft,
                    )
                },
            )
        }
        item {
            // Shown as in the design; the numbers follow with #37.
            StatsRow(
                listOf(
                    "–" to stringResource(Res.string.collection_stat_total),
                    "–" to stringResource(Res.string.collection_stat_unique),
                    "–" to stringResource(Res.string.collection_stat_value),
                ),
            )
        }
        item {
            Row(horizontalArrangement = Arrangement.spacedBy(9.dp)) {
                CardwiseButton(
                    text = stringResource(Res.string.collection_scan),
                    onClick = onScan,
                    icon = CardwiseIcon.Camera,
                    modifier = Modifier.weight(2f),
                )
                // Manual add follows with #33.
                CardwiseButton(
                    text = stringResource(Res.string.collection_manual),
                    onClick = {},
                    variant = ButtonVariant.Soft,
                    icon = CardwiseIcon.Plus,
                    modifier = Modifier.weight(1f),
                )
            }
        }
        item {
            SectionHeader(
                title = stringResource(Res.string.collection_my_cards),
                actionText = stringResource(Res.string.collection_count, state.entries.size),
            )
        }
        item {
            SearchField(
                value = state.query,
                onValueChange = viewModel::onQueryChange,
                placeholder = stringResource(Res.string.collection_search_placeholder),
                onFilterClick = { showFilter = true },
            )
        }
        item {
            ChipRow(
                options = listOf(stringResource(Res.string.collection_filter_all)) + state.types,
                selectedIndex = state.type?.let { state.types.indexOf(it) + 1 } ?: 0,
                onSelect = { viewModel.selectType(state.types.getOrNull(it - 1)) },
                contentPadding = PaddingValues(0.dp),
            )
        }
        // The rarity is chosen in the filter sheet, so the active one is shown here and removed with a tap.
        state.rarity?.let { rarity ->
            item {
                Chip(
                    text = stringResource(Res.string.collection_filter_active_rarity, rarity),
                    selected = true,
                    onClick = { viewModel.selectRarity(null) },
                )
            }
        }
        when {
            state.loadFailed -> item {
                EmptyState(
                    icon = CardwiseIcon.Layers,
                    title = stringResource(Res.string.collection_error_title),
                    message = stringResource(Res.string.collection_error_message),
                    action = {
                        CardwiseButton(
                            text = stringResource(Res.string.collection_retry),
                            onClick = { viewModel.load() },
                            variant = ButtonVariant.Soft,
                        )
                    },
                )
            }
            state.entries.isEmpty() && !state.isLoading -> item {
                EmptyState(
                    icon = CardwiseIcon.Layers,
                    title = stringResource(Res.string.collection_empty_title),
                    message = stringResource(Res.string.collection_empty_message),
                )
            }
            else -> items(state.entries, key = { it.id }) { entry ->
                EntryRow(
                    entry = entry,
                    unsaved = state.unsaved[entry.id],
                    onQuantityChange = { viewModel.changeQuantity(entry, it) },
                    onRemove = { viewModel.askRemoval(entry) },
                    onRetry = { viewModel.retry(entry.id) },
                )
            }
        }
    }

    state.removal?.let { entry ->
        ConfirmSheet(
            title = stringResource(Res.string.collection_remove_title),
            message = stringResource(Res.string.collection_remove_message, entry.card.data.name),
            confirmText = stringResource(Res.string.collection_remove_confirm),
            onConfirm = viewModel::confirmRemoval,
            onDismiss = viewModel::dismissRemoval,
        )
    }

    if (showFilter) {
        FilterSheet(
            rarities = state.rarities,
            selected = state.rarity,
            onApply = {
                viewModel.selectRarity(it)
                showFilter = false
            },
            onReset = {
                viewModel.resetFilters()
                showFilter = false
            },
            onDismiss = { showFilter = false },
        )
    }
}

/**
 * One collection entry. If the server did not confirm a change ([unsaved]),
 * a line below the row offers to send it again.
 */
@Composable
private fun EntryRow(
    entry: EntryBody,
    unsaved: Int?,
    onQuantityChange: (Int) -> Unit,
    onRemove: () -> Unit,
    onRetry: () -> Unit,
) {
    val card = entry.card
    val imagePath = card.imageLow
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        CollectionItemRow(
            name = card.data.name,
            meta = "${card.data.set.name} · ${card.data.localId} · ${variantLabel(entry.variant.type)}",
            // A missing price is shown as "–", never as 0 €.
            price = entry.variant.pricing?.cardmarket?.trend?.let(::formatEuro) ?: "–",
            quantity = entry.quantity,
            onQuantityChange = onQuantityChange,
            onRemove = onRemove,
            onClick = {},
            artwork = {
                CardArtwork(
                    modifier = Modifier.width(56.dp),
                    cornerRadius = 4.dp,
                    image = if (imagePath == null) null else {
                        {
                            AsyncImage(
                                model = ApiBaseUrl.trimEnd('/') + imagePath,
                                contentDescription = null,
                                contentScale = ContentScale.Crop,
                                modifier = Modifier.fillMaxSize(),
                            )
                        }
                    },
                )
            },
        )
        if (unsaved != null) {
            Text(
                text = if (unsaved == 0) {
                    stringResource(Res.string.collection_unsaved_removal)
                } else {
                    stringResource(Res.string.collection_unsaved_quantity, unsaved)
                },
                style = CardwiseTheme.typography.caption,
                color = CardwiseTheme.colors.danger,
                modifier = Modifier.clickable(onClick = onRetry).padding(horizontal = 11.dp, vertical = 4.dp),
            )
        }
    }
}

/** Rarity filter; the type filter is the chip row on the screen. */
@Composable
private fun FilterSheet(
    rarities: List<String>,
    selected: String?,
    onApply: (String?) -> Unit,
    onReset: () -> Unit,
    onDismiss: () -> Unit,
) {
    var rarity by remember { mutableStateOf(selected) }
    BottomSheet(title = stringResource(Res.string.collection_filter_title), onDismiss = onDismiss) {
        Text(
            stringResource(Res.string.collection_filter_rarity),
            style = CardwiseTheme.typography.labelStrong,
            color = CardwiseTheme.colors.text,
            modifier = Modifier.padding(top = 18.dp, bottom = 10.dp),
        )
        FlowRow(horizontalArrangement = Arrangement.spacedBy(7.dp), verticalArrangement = Arrangement.spacedBy(7.dp)) {
            Chip(stringResource(Res.string.collection_filter_all), selected = rarity == null, onClick = { rarity = null })
            rarities.forEach { option ->
                Chip(option, selected = rarity == option, onClick = { rarity = option })
            }
        }
        CardwiseButton(
            text = stringResource(Res.string.collection_filter_apply),
            onClick = { onApply(rarity) },
            modifier = Modifier.fillMaxWidth().padding(top = 22.dp),
        )
        CardwiseButton(
            text = stringResource(Res.string.collection_filter_reset),
            onClick = onReset,
            variant = ButtonVariant.Neutral,
            modifier = Modifier.fillMaxWidth().padding(top = 9.dp),
        )
    }
}

@Composable
private fun variantLabel(type: String): String = when (type) {
    "normal" -> stringResource(Res.string.variant_normal)
    "holo" -> stringResource(Res.string.variant_holo)
    "reverse" -> stringResource(Res.string.variant_reverse)
    else -> type
}

/** 14.8 → "14,80 €" */
private fun formatEuro(value: Double): String {
    val cents = (value * 100).roundToLong()
    return "${cents / 100},${(cents % 100).toString().padStart(2, '0')} €"
}
