package cardwise.card

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.unit.dp
import cardwise.designsystem.components.BottomSheet
import cardwise.designsystem.components.ButtonVariant
import cardwise.designsystem.components.CardwiseButton
import cardwise.designsystem.components.Chip
import cardwise.designsystem.components.Panel
import cardwise.designsystem.components.SearchField
import cardwise.designsystem.theme.CardwiseTheme
import cardwise.shared.generated.resources.Res
import cardwise.shared.generated.resources.collection_filter_all_rarities
import cardwise.shared.generated.resources.collection_filter_apply
import cardwise.shared.generated.resources.collection_filter_rarity
import cardwise.shared.generated.resources.collection_filter_rarity_empty
import cardwise.shared.generated.resources.collection_filter_rarity_search
import cardwise.shared.generated.resources.collection_filter_reset
import cardwise.shared.generated.resources.collection_filter_sort
import cardwise.shared.generated.resources.collection_filter_sort_title
import org.jetbrains.compose.resources.stringResource

/**
 * Rarity filter for the collection and the catalog search; the type filter is the chip row on the screen.
 * The rarities are a long list, so they show as a searchable list with a checkmark on the selected one.
 * With [sortOptions] the sheet also offers sorting (Pokédex).
 */
@Composable
fun FilterSheet(
    rarities: List<String>,
    selected: String?,
    onApply: (String?) -> Unit,
    onReset: () -> Unit,
    onDismiss: () -> Unit,
    sortOptions: List<String> = emptyList(),
    selectedSort: Int = 0,
    onApplySort: (Int) -> Unit = {},
) {
    var rarity by remember { mutableStateOf(selected) }
    var sort by remember { mutableStateOf(selectedSort) }
    val hasSort = sortOptions.isNotEmpty()
    var search by remember { mutableStateOf("") }
    // null stands for "all rarities"; it is only offered while nothing is searched.
    val options: List<String?> =
        if (search.isBlank()) listOf(null) + rarities
        else rarities.filter { it.contains(search.trim(), ignoreCase = true) }

    val title = if (hasSort) Res.string.collection_filter_sort_title else Res.string.collection_filter_rarity
    BottomSheet(title = stringResource(title), onDismiss = onDismiss) {
        // Sorting only shows where the list can be sorted, e.g. in the Pokédex.
        if (hasSort) {
            SectionLabel(stringResource(Res.string.collection_filter_sort))
            FlowRow(horizontalArrangement = Arrangement.spacedBy(7.dp), verticalArrangement = Arrangement.spacedBy(7.dp)) {
                sortOptions.forEachIndexed { index, option ->
                    Chip(option, selected = sort == index, onClick = { sort = index })
                }
            }
            SectionLabel(stringResource(Res.string.collection_filter_rarity))
        }
        SearchField(
            value = search,
            onValueChange = { search = it },
            placeholder = stringResource(Res.string.collection_filter_rarity_search),
            modifier = Modifier.padding(top = if (hasSort) 0.dp else 14.dp),
        )
        Panel(contentPadding = 0.dp, modifier = Modifier.padding(top = 12.dp)) {
            if (options.isEmpty()) {
                Text(
                    stringResource(Res.string.collection_filter_rarity_empty),
                    style = CardwiseTheme.typography.body,
                    color = CardwiseTheme.colors.muted,
                    modifier = Modifier.padding(15.dp),
                )
            }
            val listState = rememberLazyListState()
            Box {
                // About six and a half rows, so the cut-off row also shows there is more.
                LazyColumn(Modifier.heightIn(max = 320.dp), state = listState) {
                    itemsIndexed(options) { index, option ->
                        if (index > 0) HorizontalDivider(color = CardwiseTheme.colors.line)
                        RarityRow(
                            text = option ?: stringResource(Res.string.collection_filter_all_rarities),
                            selected = option == rarity,
                            onClick = { rarity = option },
                        )
                    }
                }
                // Fades out the edge where more rows follow, so it is clear the list scrolls.
                if (listState.canScrollBackward) EdgeFade(Modifier.align(Alignment.TopCenter), toBottom = false)
                if (listState.canScrollForward) EdgeFade(Modifier.align(Alignment.BottomCenter), toBottom = true)
            }
        }
        CardwiseButton(
            text = stringResource(Res.string.collection_filter_apply),
            onClick = {
                onApplySort(sort)
                onApply(rarity)
            },
            modifier = Modifier.fillMaxWidth().padding(top = 18.dp),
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
private fun SectionLabel(text: String) {
    Text(
        text,
        style = CardwiseTheme.typography.labelStrong,
        color = CardwiseTheme.colors.text,
        modifier = Modifier.padding(top = 18.dp, bottom = 10.dp),
    )
}

@Composable
private fun EdgeFade(modifier: Modifier, toBottom: Boolean) {
    val surface = CardwiseTheme.colors.surface
    val colors = listOf(surface.copy(alpha = 0f), surface)
    Box(
        modifier
            .fillMaxWidth()
            .height(48.dp)
            .background(Brush.verticalGradient(if (toBottom) colors else colors.reversed())),
    )
}

@Composable
private fun RarityRow(text: String, selected: Boolean, onClick: () -> Unit) {
    val colors = CardwiseTheme.colors
    Row(
        modifier = Modifier.fillMaxWidth().clickable(onClick = onClick).padding(horizontal = 15.dp, vertical = 13.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text,
            style = CardwiseTheme.typography.body,
            color = if (selected) colors.blue else colors.text,
            modifier = Modifier.weight(1f),
        )
        if (selected) Text("✓", style = CardwiseTheme.typography.bodyStrong, color = colors.blue)
    }
}
