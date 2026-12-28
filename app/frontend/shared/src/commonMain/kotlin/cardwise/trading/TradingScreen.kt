package cardwise.trading

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import cardwise.api.generated.apis.TradesApi.BoxListTradeOffers
import cardwise.api.generated.models.TradeOfferSummary
import cardwise.api.generated.models.TradeThumbnail
import cardwise.card.CardThumbnail
import cardwise.designsystem.components.BadgeTone
import cardwise.designsystem.components.ButtonVariant
import cardwise.designsystem.components.CardwiseBadge
import cardwise.designsystem.components.CardwiseButton
import cardwise.designsystem.components.EmptyState
import cardwise.designsystem.components.ErrorState
import cardwise.designsystem.components.NavBarSpace
import cardwise.designsystem.components.PersonRow
import cardwise.designsystem.components.ScreenHeader
import cardwise.designsystem.components.SegmentedControl
import cardwise.designsystem.components.UserAvatar
import cardwise.designsystem.icons.CardwiseIcon
import cardwise.designsystem.theme.CardwiseTheme
import cardwise.format.formatDate
import cardwise.shared.generated.resources.Res
import cardwise.shared.generated.resources.collection_retry
import cardwise.shared.generated.resources.nav_trading
import cardwise.shared.generated.resources.trading_done_empty_message
import cardwise.shared.generated.resources.trading_done_empty_title
import cardwise.shared.generated.resources.trading_empty_title
import cardwise.shared.generated.resources.trading_error_title
import cardwise.shared.generated.resources.trading_eyebrow
import cardwise.shared.generated.resources.trading_incoming_empty_message
import cardwise.shared.generated.resources.trading_more_cards
import cardwise.shared.generated.resources.trading_offer_incoming
import cardwise.shared.generated.resources.trading_offer_other
import cardwise.shared.generated.resources.trading_sent_empty_message
import cardwise.shared.generated.resources.trading_status_accepted
import cardwise.shared.generated.resources.trading_status_cancelled
import cardwise.shared.generated.resources.trading_status_countered
import cardwise.shared.generated.resources.trading_status_declined
import cardwise.shared.generated.resources.trading_status_incoming
import cardwise.shared.generated.resources.trading_status_sent
import cardwise.shared.generated.resources.trading_subtitle
import cardwise.shared.generated.resources.trading_view_done
import cardwise.shared.generated.resources.trading_view_incoming
import cardwise.shared.generated.resources.trading_view_sent
import org.jetbrains.compose.resources.stringResource

/** Cards shown per side of an offer; the rest is counted. */
private const val ThumbnailsPerSide = 3

/** The trading tab: the user's trade offers in the views "Incoming", "Sent" and "Done". */
@Composable
fun TradingScreen(viewModel: TradingViewModel) {
    val state = viewModel.state
    LaunchedEffect(Unit) { viewModel.refresh() }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(bottom = NavBarSpace),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        item {
            ScreenHeader(
                eyebrow = stringResource(Res.string.trading_eyebrow),
                title = stringResource(Res.string.nav_trading),
                subtitle = stringResource(Res.string.trading_subtitle),
            )
        }
        item {
            SegmentedControl(
                options = listOf(
                    stringResource(Res.string.trading_view_incoming, state.incomingCount),
                    stringResource(Res.string.trading_view_sent),
                    stringResource(Res.string.trading_view_done),
                ),
                selectedIndex = state.box.ordinal,
                onSelect = { viewModel.selectBox(BoxListTradeOffers.entries[it]) },
                modifier = Modifier.padding(top = 4.dp),
            )
        }
        when {
            state.loadFailed -> item {
                ErrorState(CardwiseIcon.Trade, stringResource(Res.string.trading_error_title), viewModel::refresh)
            }
            state.isLoading && state.offers.isEmpty() -> Unit
            state.offers.isEmpty() -> item { NoOffers(state.box) }
            else -> items(state.offers, key = { it.id }) { offer -> OfferCard(offer) }
        }
        // Loads the next page once the end of the list comes into view.
        if (state.offers.isNotEmpty() && !state.endReached && !state.loadFailed) {
            item {
                Box(Modifier.fillMaxWidth().padding(vertical = 16.dp), contentAlignment = Alignment.Center) {
                    if (state.moreFailed) {
                        CardwiseButton(
                            text = stringResource(Res.string.collection_retry),
                            onClick = viewModel::loadMore,
                            variant = ButtonVariant.Soft,
                        )
                    } else {
                        LaunchedEffect(state.offers.size) { viewModel.loadMore() }
                        CircularProgressIndicator(color = CardwiseTheme.colors.blue)
                    }
                }
            }
        }
    }
}

/** One offer: the other user, the date, the status and the cards of both sides. */
@Composable
private fun OfferCard(offer: TradeOfferSummary) {
    val waitsForUser = offer.status == TradeOfferSummary.Status.PENDING && offer.direction == TradeOfferSummary.Direction.INCOMING
    PersonRow(
        name = offer.user.username,
        subtitle = stringResource(
            if (waitsForUser) Res.string.trading_offer_incoming else Res.string.trading_offer_other,
            formatDate(offer.createdAt),
        ),
        avatar = { UserAvatar(offer.user.username) },
        trailing = { StatusBadge(offer) },
        details = {
            Row(
                modifier = Modifier.padding(top = 12.dp),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Thumbnails(offer.youGive)
                Text(
                    text = "⇄",
                    style = CardwiseTheme.typography.section,
                    color = CardwiseTheme.colors.muted,
                    modifier = Modifier.padding(horizontal = 6.dp),
                )
                Thumbnails(offer.youGet)
            }
        },
    )
}

/** The first cards of one side; a side with more ends with "+2". */
@Composable
private fun Thumbnails(cards: List<TradeThumbnail>) {
    cards.take(ThumbnailsPerSide).forEach { CardThumbnail(it) }
    if (cards.size > ThumbnailsPerSide) {
        Text(
            text = stringResource(Res.string.trading_more_cards, cards.size - ThumbnailsPerSide),
            style = CardwiseTheme.typography.caption,
            color = CardwiseTheme.colors.muted,
        )
    }
}

@Composable
private fun StatusBadge(offer: TradeOfferSummary) {
    val (text, tone) = when (offer.status) {
        TradeOfferSummary.Status.PENDING ->
            if (offer.direction == TradeOfferSummary.Direction.INCOMING) {
                Res.string.trading_status_incoming to BadgeTone.Warning
            } else {
                Res.string.trading_status_sent to BadgeTone.Neutral
            }
        TradeOfferSummary.Status.ACCEPTED -> Res.string.trading_status_accepted to BadgeTone.Success
        TradeOfferSummary.Status.DECLINED -> Res.string.trading_status_declined to BadgeTone.Danger
        TradeOfferSummary.Status.CANCELLED -> Res.string.trading_status_cancelled to BadgeTone.Neutral
        TradeOfferSummary.Status.COUNTERED -> Res.string.trading_status_countered to BadgeTone.Blue
    }
    CardwiseBadge(stringResource(text), tone = tone)
}

@Composable
private fun NoOffers(box: BoxListTradeOffers) {
    val (title, message) = when (box) {
        BoxListTradeOffers.INCOMING -> Res.string.trading_empty_title to Res.string.trading_incoming_empty_message
        BoxListTradeOffers.SENT -> Res.string.trading_empty_title to Res.string.trading_sent_empty_message
        BoxListTradeOffers.DONE -> Res.string.trading_done_empty_title to Res.string.trading_done_empty_message
    }
    EmptyState(CardwiseIcon.Trade, stringResource(title), stringResource(message))
}
