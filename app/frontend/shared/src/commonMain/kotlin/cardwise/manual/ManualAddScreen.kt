package cardwise.manual

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import cardwise.api.CatalogPageSize
import cardwise.card.CardThumbnail
import cardwise.card.FilterSheet
import cardwise.card.cardMeta
import cardwise.designsystem.components.BackHeader
import cardwise.designsystem.components.BadgeTone
import cardwise.designsystem.components.ButtonVariant
import cardwise.designsystem.components.CardwiseBadge
import cardwise.designsystem.components.CardwiseButton
import cardwise.designsystem.components.Chip
import cardwise.designsystem.components.ChipRow
import cardwise.designsystem.components.EmptyState
import cardwise.designsystem.components.Panel
import cardwise.designsystem.components.SearchField
import cardwise.designsystem.components.SectionHeader
import cardwise.designsystem.icons.CardwiseIcon
import cardwise.designsystem.theme.CardwiseTheme
import cardwise.shared.generated.resources.Res
import cardwise.shared.generated.resources.collection_filter_active_rarity
import cardwise.shared.generated.resources.collection_filter_all
import cardwise.shared.generated.resources.collection_error_message
import cardwise.shared.generated.resources.collection_retry
import cardwise.shared.generated.resources.manual_add
import cardwise.shared.generated.resources.manual_add_failed
import cardwise.shared.generated.resources.manual_added
import cardwise.shared.generated.resources.manual_adding
import cardwise.shared.generated.resources.manual_empty_message
import cardwise.shared.generated.resources.manual_empty_title
import cardwise.shared.generated.resources.manual_more_results
import cardwise.shared.generated.resources.manual_result_count
import cardwise.shared.generated.resources.manual_results
import cardwise.shared.generated.resources.manual_search_failed
import cardwise.shared.generated.resources.manual_search_placeholder
import cardwise.shared.generated.resources.manual_start_message
import cardwise.shared.generated.resources.manual_start_title
import cardwise.shared.generated.resources.manual_title
import org.jetbrains.compose.resources.stringResource

/** Finds a card by name or number and adds one copy of the chosen variant per tap. */
@Composable
fun ManualAddScreen(viewModel: ManualAddViewModel, onBack: () -> Unit) {
    val state = viewModel.state
    var showFilter by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) { viewModel.reset() }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(bottom = 16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        item { BackHeader(title = stringResource(Res.string.manual_title), onBack = onBack) }
        item {
            SearchField(
                value = state.query,
                onValueChange = viewModel::onQueryChange,
                placeholder = stringResource(Res.string.manual_search_placeholder),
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
        // Results only appear once the user typed something or chose a filter; until then a hint fills the page.
        if (!state.hasSearch) {
            item {
                EmptyState(
                    icon = CardwiseIcon.Search,
                    title = stringResource(Res.string.manual_start_title),
                    message = stringResource(Res.string.manual_start_message),
                )
            }
        } else {
            item {
                SectionHeader(
                    title = stringResource(Res.string.manual_results),
                    actionText = stringResource(Res.string.manual_result_count, state.results.size),
                )
            }
            when {
                state.searchFailed -> item {
                    EmptyState(
                        icon = CardwiseIcon.Search,
                        title = stringResource(Res.string.manual_search_failed),
                        message = stringResource(Res.string.collection_error_message),
                        action = {
                            CardwiseButton(
                                text = stringResource(Res.string.collection_retry),
                                onClick = { viewModel.search() },
                                variant = ButtonVariant.Soft,
                            )
                        },
                    )
                }
                state.results.isEmpty() && !state.isSearching -> item {
                    EmptyState(
                        icon = CardwiseIcon.Search,
                        title = stringResource(Res.string.manual_empty_title),
                        message = stringResource(Res.string.manual_empty_message),
                    )
                }
                else -> items(state.results, key = { it.variant.id }) { printing ->
                    val id = printing.variant.id
                    PrintingRow(
                        printing = printing,
                        isAdding = id in state.adding,
                        addedCount = state.added[id],
                        failed = id in state.failed,
                        onAdd = { viewModel.add(printing) },
                    )
                }
            }
            if (state.hasMore && !state.searchFailed) {
                item {
                    Text(
                        stringResource(Res.string.manual_more_results, CatalogPageSize),
                        style = CardwiseTheme.typography.caption,
                        color = CardwiseTheme.colors.muted,
                        textAlign = TextAlign.Center,
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
            }
        }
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
 * A card variant with its add button. Once the server confirmed an add, a badge shows how often it was added;
 * a failed add gets a retry line below the row.
 */
@Composable
private fun PrintingRow(
    printing: Printing,
    isAdding: Boolean,
    addedCount: Int?,
    failed: Boolean,
    onAdd: () -> Unit,
) {
    val colors = CardwiseTheme.colors
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Panel(contentPadding = 11.dp) {
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
                CardThumbnail(printing.card)
                Column(Modifier.weight(1f)) {
                    Text(
                        printing.card.data.name,
                        style = CardwiseTheme.typography.labelStrong,
                        color = colors.text,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        cardMeta(printing.card, printing.variant),
                        style = CardwiseTheme.typography.caption,
                        color = colors.muted,
                        maxLines = 1,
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
