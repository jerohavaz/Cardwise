package cardwise.collection

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.PlainTooltip
import androidx.compose.material3.Text
import androidx.compose.material3.TooltipAnchorPosition
import androidx.compose.material3.TooltipBox
import androidx.compose.material3.TooltipDefaults
import androidx.compose.material3.rememberTooltipState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.unit.dp
import cardwise.api.generated.models.EntryBody
import cardwise.api.generated.models.Summary
import cardwise.card.CardThumbnail
import cardwise.card.FilterSheet
import cardwise.card.cardMeta
import cardwise.designsystem.components.ButtonVariant
import cardwise.designsystem.components.CardwiseButton
import cardwise.designsystem.components.CardwiseIconButton
import cardwise.designsystem.components.Chip
import cardwise.designsystem.components.ChipRow
import cardwise.designsystem.components.CollectionItemRow
import cardwise.designsystem.components.ConfirmSheet
import cardwise.designsystem.components.EmptyState
import cardwise.designsystem.components.IconButtonVariant
import cardwise.designsystem.components.NavBarSpace
import cardwise.designsystem.components.ScreenHeader
import cardwise.designsystem.components.SearchField
import cardwise.designsystem.components.SectionHeader
import cardwise.designsystem.components.StatCard
import cardwise.designsystem.icons.CardwiseIcon
import cardwise.designsystem.theme.CardwiseTheme
import cardwise.format.formatDate
import cardwise.format.formatEuro
import cardwise.shared.generated.resources.Res
import cardwise.shared.generated.resources.collection_count
import cardwise.shared.generated.resources.collection_count_more
import cardwise.shared.generated.resources.collection_empty_message
import cardwise.shared.generated.resources.collection_empty_title
import cardwise.shared.generated.resources.collection_error_message
import cardwise.shared.generated.resources.collection_error_title
import cardwise.shared.generated.resources.collection_eyebrow
import cardwise.shared.generated.resources.collection_filter_active_rarity
import cardwise.shared.generated.resources.collection_filter_all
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
import cardwise.shared.generated.resources.collection_without_price
import cardwise.shared.generated.resources.details_price_source
import cardwise.shared.generated.resources.nav_collection
import kotlinx.coroutines.launch
import org.jetbrains.compose.resources.stringResource

/** The collection tab: the user's cards with search, filters, quantities and removal. */
@Composable
fun CollectionScreen(
    viewModel: CollectionViewModel,
    onScan: () -> Unit,
    onManualAdd: () -> Unit,
    onOpenCard: (cardId: String) -> Unit,
) {
    val state = viewModel.state
    var showFilter by remember { mutableStateOf(false) }

    // Reloads whenever the tab is opened, so the list shows the server's current state.
    LaunchedEffect(Unit) { viewModel.refresh() }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(bottom = NavBarSpace),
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
        item { SummaryStats(state.summary) }
        item {
            Row(horizontalArrangement = Arrangement.spacedBy(9.dp)) {
                CardwiseButton(
                    text = stringResource(Res.string.collection_scan),
                    onClick = onScan,
                    icon = CardwiseIcon.Camera,
                    modifier = Modifier.weight(2f),
                )
                CardwiseButton(
                    text = stringResource(Res.string.collection_manual),
                    onClick = onManualAdd,
                    variant = ButtonVariant.Soft,
                    icon = CardwiseIcon.Plus,
                    modifier = Modifier.weight(1f),
                )
            }
        }
        item {
            SectionHeader(
                title = stringResource(Res.string.collection_my_cards),
                // The total is only known once the last page is loaded.
                actionText = stringResource(
                    if (state.endReached) Res.string.collection_count else Res.string.collection_count_more,
                    state.entries.size,
                ),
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
                            onClick = viewModel::refresh,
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
                    onOpen = { onOpenCard(entry.card.id) },
                )
            }
        }
        // Loads the next page once the end of the list comes into view.
        if (state.entries.isNotEmpty() && !state.endReached && !state.loadFailed) {
            item {
                Box(Modifier.fillMaxWidth().padding(vertical = 16.dp), contentAlignment = Alignment.Center) {
                    if (state.moreFailed) {
                        CardwiseButton(
                            text = stringResource(Res.string.collection_retry),
                            onClick = viewModel::loadMore,
                            variant = ButtonVariant.Soft,
                        )
                    } else {
                        LaunchedEffect(state.entries.size) { viewModel.loadMore() }
                        CircularProgressIndicator(color = CardwiseTheme.colors.blue)
                    }
                }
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
 * Total cards, unique cards and total value of the whole collection, "–" while unknown.
 * Tapping the value shows where the prices come from and how many cards have no price,
 * so are not in the value.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun SummaryStats(summary: Summary?) {
    val colors = CardwiseTheme.colors
    val tooltip = rememberTooltipState(isPersistent = true)
    val scope = rememberCoroutineScope()
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        StatCard(
            value = summary?.totalCards?.toString() ?: "–",
            label = stringResource(Res.string.collection_stat_total),
            modifier = Modifier.weight(1f),
        )
        StatCard(
            value = summary?.uniqueCards?.toString() ?: "–",
            label = stringResource(Res.string.collection_stat_unique),
            modifier = Modifier.weight(1f),
        )
        // The tooltip box takes the size of its content, so the share of the row is set around it.
        Box(Modifier.weight(1f)) {
            TooltipBox(
                // Below the tile, so it does not cover the header text.
                positionProvider = TooltipDefaults.rememberTooltipPositionProvider(TooltipAnchorPosition.Below),
                tooltip = {
                    if (summary != null) {
                        // Wide enough for the info to stay on one line.
                        PlainTooltip(
                            maxWidth = 300.dp,
                            containerColor = colors.text,
                            contentColor = colors.surface,
                        ) { ValueInfo(summary) }
                    }
                },
                state = tooltip,
                // Shown on tap instead of long press.
                enableUserInput = false,
            ) {
                StatCard(
                    value = summary?.totalValueEur?.let(::formatEuro) ?: "–",
                    label = stringResource(Res.string.collection_stat_value),
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(CardwiseTheme.shapes.xl)
                        .clickable(enabled = summary != null) { scope.launch { tooltip.show() } },
                )
            }
        }
    }
}

/** Price source, price date and the number of cards without a price, e.g. "Cardmarket-Trend · 19.12.2026 · 2 ohne Preis". */
@Composable
private fun ValueInfo(summary: Summary) {
    val withoutPrice = summary.cardsWithoutPrice.toInt()
    Text(
        listOfNotNull(
            stringResource(Res.string.details_price_source),
            summary.priceUpdatedAt?.let(::formatDate),
            if (withoutPrice > 0) stringResource(Res.string.collection_without_price, withoutPrice) else null,
        ).joinToString(" · "),
        style = CardwiseTheme.typography.caption,
    )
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
    onOpen: () -> Unit,
) {
    val card = entry.card
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        CollectionItemRow(
            name = card.data.name,
            meta = cardMeta(card, entry.variant),
            // A missing price is shown as "–", never as 0 €.
            price = entry.variant.pricing?.cardmarket?.trend?.let(::formatEuro) ?: "–",
            quantity = entry.quantity,
            onQuantityChange = onQuantityChange,
            onRemove = onRemove,
            onClick = onOpen,
            artwork = { CardThumbnail(card) },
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
