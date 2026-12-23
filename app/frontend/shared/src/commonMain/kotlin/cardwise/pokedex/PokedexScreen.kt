package cardwise.pokedex

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyGridScope
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.unit.dp
import cardwise.ApiBaseUrl
import cardwise.api.generated.models.CardResponse
import cardwise.card.AddToCollectionSheet
import cardwise.card.FilterSheet
import cardwise.card.activeVariants
import cardwise.card.trendPrice
import cardwise.designsystem.components.ButtonVariant
import cardwise.designsystem.components.CardArtwork
import cardwise.designsystem.components.CardTile
import cardwise.designsystem.components.CardwiseButton
import cardwise.designsystem.components.Chip
import cardwise.designsystem.components.ChipRow
import cardwise.designsystem.components.EmptyState
import cardwise.designsystem.components.NavBarSpace
import cardwise.designsystem.components.ScreenHeader
import cardwise.designsystem.components.SearchField
import cardwise.designsystem.components.SectionHeader
import cardwise.designsystem.components.TileArtworkHeight
import cardwise.designsystem.icons.CardwiseIcon
import cardwise.designsystem.theme.CardwiseTheme
import cardwise.format.formatEuroRange
import cardwise.shared.generated.resources.Res
import cardwise.shared.generated.resources.collection_error_message
import cardwise.shared.generated.resources.collection_filter_active_rarity
import cardwise.shared.generated.resources.collection_filter_all
import cardwise.shared.generated.resources.collection_retry
import cardwise.shared.generated.resources.nav_pokedex
import cardwise.shared.generated.resources.pokedex_all_cards
import cardwise.shared.generated.resources.pokedex_count
import cardwise.shared.generated.resources.pokedex_count_more
import cardwise.shared.generated.resources.pokedex_empty_message
import cardwise.shared.generated.resources.pokedex_empty_title
import cardwise.shared.generated.resources.pokedex_error_title
import cardwise.shared.generated.resources.pokedex_eyebrow
import cardwise.shared.generated.resources.pokedex_search_placeholder
import cardwise.shared.generated.resources.pokedex_subtitle
import cardwise.shared.generated.resources.sort_name
import cardwise.shared.generated.resources.sort_newest
import cardwise.shared.generated.resources.sort_price_asc
import cardwise.shared.generated.resources.sort_price_desc
import coil3.compose.AsyncImage
import org.jetbrains.compose.resources.stringResource

/** Cards before the end of the list at which the next page starts loading. */
private const val LoadAhead = 6

/** The whole catalog as a grid of tiles with search, type chips, filters, sorting and loading more while scrolling. */
@Composable
fun PokedexScreen(viewModel: PokedexViewModel, onOpenCard: (cardId: String) -> Unit) {
    val state = viewModel.state
    var showFilter by remember { mutableStateOf(false) }
    // The card whose variants the add sheet shows.
    var sheetCard by remember { mutableStateOf<CardResponse?>(null) }

    LazyVerticalGrid(
        columns = GridCells.Fixed(2),
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(bottom = NavBarSpace),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        fullWidth {
            ScreenHeader(
                eyebrow = stringResource(Res.string.pokedex_eyebrow),
                title = stringResource(Res.string.nav_pokedex),
                subtitle = stringResource(Res.string.pokedex_subtitle),
            )
        }
        fullWidth {
            SectionHeader(
                title = stringResource(Res.string.pokedex_all_cards),
                actionText = when {
                    state.cards.isEmpty() -> null
                    // The total is only known once the last page is loaded.
                    state.endReached -> stringResource(Res.string.pokedex_count, state.cards.size)
                    else -> stringResource(Res.string.pokedex_count_more, state.cards.size)
                },
            )
        }
        fullWidth {
            SearchField(
                value = state.query,
                onValueChange = viewModel::onQueryChange,
                placeholder = stringResource(Res.string.pokedex_search_placeholder),
                onFilterClick = { showFilter = true },
            )
        }
        fullWidth {
            ChipRow(
                options = listOf(stringResource(Res.string.collection_filter_all)) + state.types,
                selectedIndex = state.type?.let { state.types.indexOf(it) + 1 } ?: 0,
                onSelect = { viewModel.selectType(state.types.getOrNull(it - 1)) },
                contentPadding = PaddingValues(0.dp),
            )
        }
        // The rarity is chosen in the filter sheet, so the active one is shown here and removed with a tap.
        state.rarity?.let { rarity ->
            fullWidth {
                Box(Modifier.fillMaxWidth()) {
                    Chip(
                        text = stringResource(Res.string.collection_filter_active_rarity, rarity),
                        selected = true,
                        onClick = { viewModel.applyFilters(null, state.sort) },
                    )
                }
            }
        }
        itemsIndexed(state.cards, key = { _, card -> card.id }) { index, card ->
            // Loads the next page shortly before the end of the list.
            if (index >= state.cards.size - LoadAhead) {
                LaunchedEffect(state.cards.size) { viewModel.loadMore() }
            }
            CardTile(
                name = card.data.name,
                meta = "${card.data.localId} · ${card.data.set.name}",
                price = priceRange(card),
                rarity = card.data.rarity,
                onClick = { onOpenCard(card.id) },
                onAdd = {
                    // Counts start at zero each time the sheet opens.
                    viewModel.adder.reset()
                    sheetCard = card
                },
                artwork = { TileImage(card) },
            )
        }
        when {
            state.isLoading -> fullWidth {
                Box(Modifier.fillMaxWidth().padding(vertical = 24.dp), contentAlignment = Alignment.Center) {
                    CircularProgressIndicator(color = CardwiseTheme.colors.blue)
                }
            }
            state.loadFailed -> fullWidth {
                EmptyState(
                    icon = CardwiseIcon.Layers,
                    title = stringResource(Res.string.pokedex_error_title),
                    message = stringResource(Res.string.collection_error_message),
                    action = {
                        CardwiseButton(
                            text = stringResource(Res.string.collection_retry),
                            onClick = viewModel::loadMore,
                            variant = ButtonVariant.Soft,
                        )
                    },
                )
            }
            state.cards.isEmpty() && state.endReached -> fullWidth {
                EmptyState(
                    icon = CardwiseIcon.Search,
                    title = stringResource(Res.string.pokedex_empty_title),
                    message = stringResource(Res.string.pokedex_empty_message),
                )
            }
        }
    }

    sheetCard?.let { card ->
        AddToCollectionSheet(card, viewModel.adder, onDismiss = { sheetCard = null })
    }

    if (showFilter) {
        val sorts = PokedexSort.entries
        // The sheet reports the sort first, then the rarity; both are applied in one search.
        var chosenSort = state.sort
        FilterSheet(
            rarities = state.rarities,
            selected = state.rarity,
            sortOptions = sorts.map { stringResource(it.label()) },
            selectedSort = sorts.indexOf(state.sort),
            onApplySort = { chosenSort = sorts[it] },
            onApply = { rarity ->
                viewModel.applyFilters(rarity, chosenSort)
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

/** An item over both columns, e.g. the header or the search. */
private fun LazyGridScope.fullWidth(content: @Composable () -> Unit) =
    item(span = { GridItemSpan(maxLineSpan) }) { content() }

@Composable
private fun TileImage(card: CardResponse) {
    val imagePath = card.imageLow
    CardArtwork(
        modifier = Modifier.height(TileArtworkHeight),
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
}

/** "0,35 – 12,00 €" over the card's variants; "–" if none has a price, never 0 €. */
private fun priceRange(card: CardResponse): String {
    val prices = card.activeVariants().mapNotNull { it.trendPrice() }
    return if (prices.isEmpty()) "–" else formatEuroRange(prices.min(), prices.max())
}

private fun PokedexSort.label() = when (this) {
    PokedexSort.Newest -> Res.string.sort_newest
    PokedexSort.Name -> Res.string.sort_name
    PokedexSort.PriceAscending -> Res.string.sort_price_asc
    PokedexSort.PriceDescending -> Res.string.sort_price_desc
}
