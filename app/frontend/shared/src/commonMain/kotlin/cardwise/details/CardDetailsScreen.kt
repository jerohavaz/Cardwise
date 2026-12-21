package cardwise.details

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import cardwise.ApiBaseUrl
import cardwise.api.generated.models.Attack
import cardwise.api.generated.models.CardResponse
import cardwise.api.generated.models.Variant
import cardwise.card.AddToCollectionSheet
import cardwise.card.activeVariants
import cardwise.card.formatDate
import cardwise.card.formatEuro
import cardwise.card.trendPrice
import cardwise.card.variantName
import cardwise.designsystem.components.BackHeader
import cardwise.designsystem.components.ButtonVariant
import cardwise.designsystem.components.CardArtwork
import cardwise.designsystem.components.CardwiseBadge
import cardwise.designsystem.components.CardwiseButton
import cardwise.designsystem.components.EmptyState
import cardwise.designsystem.components.NavBarSpace
import cardwise.designsystem.components.Panel
import cardwise.designsystem.components.SectionHeader
import cardwise.designsystem.components.SegmentedControl
import cardwise.designsystem.components.StickyActionBar
import cardwise.designsystem.icons.CardwiseIcon
import cardwise.designsystem.theme.CardwiseTheme
import cardwise.shared.generated.resources.Res
import cardwise.shared.generated.resources.collection_error_message
import cardwise.shared.generated.resources.collection_retry
import cardwise.shared.generated.resources.details_add
import cardwise.shared.generated.resources.details_attacks
import cardwise.shared.generated.resources.details_error_title
import cardwise.shared.generated.resources.details_fact_hp
import cardwise.shared.generated.resources.details_fact_rarity
import cardwise.shared.generated.resources.details_fact_set
import cardwise.shared.generated.resources.details_fact_type
import cardwise.shared.generated.resources.details_no_price
import cardwise.shared.generated.resources.details_price_date
import cardwise.shared.generated.resources.details_price_source
import cardwise.shared.generated.resources.details_price_source_dated
import cardwise.shared.generated.resources.details_tab_market
import cardwise.shared.generated.resources.details_tab_overview
import cardwise.shared.generated.resources.details_title
import coil3.compose.AsyncImage
import org.jetbrains.compose.resources.stringResource

/**
 * Card details: image and facts, attacks, Cardmarket prices per variant and adding it to the collection.
 * [canAdd] is false when opened from the collection, where the card already is.
 */
@Composable
fun CardDetailsScreen(viewModel: CardDetailsViewModel, cardId: String, canAdd: Boolean, onBack: () -> Unit) {
    val state = viewModel.state
    val card = state.card
    var tab by remember { mutableStateOf(0) }
    var showAdd by remember { mutableStateOf(false) }
    LaunchedEffect(cardId) { viewModel.load(cardId) }

    Box(Modifier.fillMaxSize()) {
        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            // Leaves room for the navigation bar and the button fixed above it.
            contentPadding = PaddingValues(bottom = if (canAdd) NavBarSpace + 74.dp else NavBarSpace),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            item { BackHeader(title = stringResource(Res.string.details_title), onBack = onBack) }
            when {
                state.loadFailed -> item {
                    EmptyState(
                        icon = CardwiseIcon.Layers,
                        title = stringResource(Res.string.details_error_title),
                        message = stringResource(Res.string.collection_error_message),
                        action = {
                            CardwiseButton(
                                text = stringResource(Res.string.collection_retry),
                                onClick = { viewModel.load(cardId) },
                                variant = ButtonVariant.Soft,
                            )
                        },
                    )
                }
                card != null -> {
                    item { CardHeader(card) }
                    item {
                        SegmentedControl(
                            options = listOf(
                                stringResource(Res.string.details_tab_overview),
                                stringResource(Res.string.details_tab_market),
                            ),
                            selectedIndex = tab,
                            onSelect = { tab = it },
                        )
                    }
                    if (tab == 0) {
                        item { Facts(card) }
                        val attacks = card.data.attacks.orEmpty().filter { !it.name.isNullOrBlank() }
                        if (attacks.isNotEmpty()) {
                            item { SectionHeader(title = stringResource(Res.string.details_attacks)) }
                            item { Attacks(attacks) }
                        }
                    } else {
                        item { Prices(card.activeVariants()) }
                    }
                }
            }
        }
        if (card != null && canAdd) {
            StickyActionBar {
                CardwiseButton(
                    text = stringResource(Res.string.details_add),
                    onClick = {
                        // Counts start at zero each time the sheet opens.
                        viewModel.adder.reset()
                        showAdd = true
                    },
                    icon = CardwiseIcon.Plus,
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        }
    }

    if (showAdd && card != null) {
        AddToCollectionSheet(card, viewModel.adder, onDismiss = { showAdd = false })
    }
}

/** Large image, rarity, name and "Nr. · Set · Typ". */
@Composable
private fun CardHeader(card: CardResponse) {
    val colors = CardwiseTheme.colors
    val imagePath = card.imageHigh ?: card.imageLow
    Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
        CardArtwork(
            modifier = Modifier.width(210.dp),
            cornerRadius = 12.dp,
            elevation = 8.dp,
            image = if (imagePath == null) null else {
                {
                    AsyncImage(
                        model = ApiBaseUrl.trimEnd('/') + imagePath,
                        contentDescription = card.data.name,
                        contentScale = ContentScale.Crop,
                        modifier = Modifier.fillMaxSize(),
                    )
                }
            },
        )
        card.data.rarity?.let { CardwiseBadge(it, modifier = Modifier.padding(top = 18.dp)) }
        Text(
            card.data.name,
            style = CardwiseTheme.typography.headline,
            color = colors.text,
            textAlign = TextAlign.Center,
            modifier = Modifier.padding(top = 6.dp),
        )
        val meta = listOf(card.data.localId, card.data.set.name) + card.data.types.orEmpty()
        Text(
            meta.joinToString(" · "),
            style = CardwiseTheme.typography.label,
            color = colors.muted,
            textAlign = TextAlign.Center,
        )
    }
}

/** Tiles for type, HP, set and rarity; facts the card does not have are left out. */
@Composable
private fun Facts(card: CardResponse) {
    val facts = listOfNotNull(
        card.data.types?.takeIf { it.isNotEmpty() }?.let { stringResource(Res.string.details_fact_type) to it.joinToString(", ") },
        card.data.hp?.let { stringResource(Res.string.details_fact_hp) to it.toString() },
        stringResource(Res.string.details_fact_set) to card.data.set.name,
        card.data.rarity?.let { stringResource(Res.string.details_fact_rarity) to it },
    )
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        facts.chunked(2).forEach { row ->
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                row.forEach { (label, value) ->
                    Panel(Modifier.weight(1f)) {
                        Text(label, style = CardwiseTheme.typography.caption, color = CardwiseTheme.colors.muted)
                        Text(
                            value,
                            style = CardwiseTheme.typography.labelStrong,
                            color = CardwiseTheme.colors.text,
                            modifier = Modifier.padding(top = 4.dp),
                        )
                    }
                }
                // Keeps a single last tile at half width.
                if (row.size == 1) Box(Modifier.weight(1f))
            }
        }
    }
}

@Composable
private fun Attacks(attacks: List<Attack>) {
    val colors = CardwiseTheme.colors
    Panel {
        attacks.forEachIndexed { index, attack ->
            if (index > 0) HorizontalDivider(color = colors.line, modifier = Modifier.padding(vertical = 10.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    attack.name.orEmpty(),
                    style = CardwiseTheme.typography.labelStrong,
                    color = colors.text,
                    modifier = Modifier.weight(1f),
                )
                attack.damage?.takeIf { it.isNotBlank() }?.let {
                    Text(it, style = CardwiseTheme.typography.labelStrong, color = colors.text)
                }
            }
            attack.effect?.takeIf { it.isNotBlank() }?.let {
                Text(it, style = CardwiseTheme.typography.caption, color = colors.muted, modifier = Modifier.padding(top = 4.dp))
            }
        }
    }
}

/**
 * Cardmarket trend price per variant; priced variants come first.
 * The date stands in the heading if all prices share it, otherwise below each price.
 */
@Composable
private fun Prices(variants: List<Variant>) {
    val colors = CardwiseTheme.colors
    val sorted = variants.sortedBy { it.trendPrice() == null }
    val dates = sorted.mapNotNull { it.priceDate() }.distinct()
    val sharedDate = dates.singleOrNull()
    Panel {
        Text(
            if (sharedDate != null) {
                stringResource(Res.string.details_price_source_dated, formatDate(sharedDate))
            } else {
                stringResource(Res.string.details_price_source)
            },
            style = CardwiseTheme.typography.caption,
            color = colors.muted,
        )
        sorted.forEach { variant ->
            HorizontalDivider(color = colors.line, modifier = Modifier.padding(vertical = 10.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    variantName(variant),
                    style = CardwiseTheme.typography.label,
                    color = colors.text,
                    modifier = Modifier.weight(1f).padding(end = 12.dp),
                )
                Column(horizontalAlignment = Alignment.End) {
                    val trend = variant.trendPrice()
                    if (trend == null) {
                        // A missing price is never shown as 0 €.
                        Text(stringResource(Res.string.details_no_price), style = CardwiseTheme.typography.caption, color = colors.muted)
                    } else {
                        Text(formatEuro(trend), style = CardwiseTheme.typography.labelStrong, color = colors.text)
                        val date = variant.priceDate()
                        if (sharedDate == null && date != null) {
                            Text(
                                stringResource(Res.string.details_price_date, formatDate(date)),
                                style = CardwiseTheme.typography.caption,
                                color = colors.muted,
                            )
                        }
                    }
                }
            }
        }
    }
}

/** When Cardmarket last updated the price, or when it was fetched. */
private fun Variant.priceDate(): String? = pricing?.cardmarket?.let { it.updated ?: it.fetchedAt }
