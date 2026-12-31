package cardwise.trading

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import cardwise.api.fileUrl
import cardwise.api.generated.models.TradeItem
import cardwise.api.generated.models.TradeOffer
import cardwise.card.CardThumbnail
import cardwise.card.cardMeta
import cardwise.designsystem.components.BackHeader
import cardwise.designsystem.components.ButtonVariant
import cardwise.designsystem.components.CardQuantityRow
import cardwise.designsystem.components.CardwiseButton
import cardwise.designsystem.components.ConfirmSheet
import cardwise.designsystem.components.ErrorState
import cardwise.designsystem.components.NavBarSpace
import cardwise.designsystem.components.Panel
import cardwise.designsystem.components.PersonRow
import cardwise.designsystem.components.SectionHeader
import cardwise.designsystem.components.UserAvatar
import cardwise.designsystem.icons.CardwiseIcon
import cardwise.designsystem.theme.CardwiseTheme
import cardwise.format.formatDate
import cardwise.shared.generated.resources.Res
import cardwise.shared.generated.resources.friends_accept
import cardwise.shared.generated.resources.friends_decline
import cardwise.shared.generated.resources.trade_offer_accept
import cardwise.shared.generated.resources.trade_offer_accept_message
import cardwise.shared.generated.resources.trade_offer_accept_title
import cardwise.shared.generated.resources.trade_offer_action_failed
import cardwise.shared.generated.resources.trade_offer_cards_missing
import cardwise.shared.generated.resources.trade_offer_counter
import cardwise.shared.generated.resources.trade_offer_decline
import cardwise.shared.generated.resources.trade_offer_decline_message
import cardwise.shared.generated.resources.trade_offer_decline_title
import cardwise.shared.generated.resources.trade_offer_error_title
import cardwise.shared.generated.resources.trade_offer_message
import cardwise.shared.generated.resources.trade_offer_no_cards
import cardwise.shared.generated.resources.trade_offer_title
import cardwise.shared.generated.resources.trade_offer_withdraw
import cardwise.shared.generated.resources.trade_offer_withdraw_confirm
import cardwise.shared.generated.resources.trade_offer_withdraw_message
import cardwise.shared.generated.resources.trade_offer_withdraw_title
import cardwise.shared.generated.resources.trade_offer_you_get
import cardwise.shared.generated.resources.trade_offer_you_give
import org.jetbrains.compose.resources.StringResource
import org.jetbrains.compose.resources.stringResource

/** One trade offer: the other user, the cards of both sides, the message and the answers the user can give. */
@Composable
fun TradeOfferScreen(viewModel: TradeOfferViewModel, offerId: String, onBack: () -> Unit, onCounter: () -> Unit) {
    val state = viewModel.state
    val offer = state.offer
    LaunchedEffect(offerId) { viewModel.load(offerId) }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(bottom = NavBarSpace),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        item { BackHeader(title = stringResource(Res.string.trade_offer_title), onBack = onBack) }
        when {
            state.loadFailed -> item {
                ErrorState(CardwiseIcon.Trade, stringResource(Res.string.trade_offer_error_title)) { viewModel.load(offerId) }
            }
            offer != null -> {
                val incoming = offer.direction == TradeOffer.Direction.INCOMING
                item {
                    PersonRow(
                        name = offer.partner.username,
                        subtitle = formatDate(offer.createdAt),
                        avatar = { UserAvatar(offer.partner.username, offer.partner.avatarUrl?.let(::fileUrl)) },
                        trailing = { TradeStatusBadge(offer.status, incoming) },
                    )
                }
                side(Res.string.trade_offer_you_give, offer.youGive)
                side(Res.string.trade_offer_you_get, offer.youGet)
                offer.message?.let { item { Message(it) } }
                state.failure?.let { item { Failure(it) } }
                // Only an open offer can be answered: by its receiver, or withdrawn by its sender.
                if (offer.status == TradeOffer.Status.PENDING) {
                    item { Answers(incoming, enabled = !state.busy, onAsk = viewModel::ask, onCounter = onCounter) }
                }
            }
        }
    }

    val answer = state.confirm
    if (answer != null && offer != null) {
        val (title, message, confirmText) = when (answer) {
            TradeAnswer.Accept ->
                Triple(Res.string.trade_offer_accept_title, Res.string.trade_offer_accept_message, Res.string.friends_accept)
            TradeAnswer.Decline ->
                Triple(Res.string.trade_offer_decline_title, Res.string.trade_offer_decline_message, Res.string.friends_decline)
            TradeAnswer.Withdraw ->
                Triple(Res.string.trade_offer_withdraw_title, Res.string.trade_offer_withdraw_message, Res.string.trade_offer_withdraw_confirm)
        }
        ConfirmSheet(
            title = stringResource(title),
            message = stringResource(message, offer.partner.username),
            confirmText = stringResource(confirmText),
            onConfirm = viewModel::confirm,
            onDismiss = viewModel::dismiss,
            destructive = answer != TradeAnswer.Accept,
        )
    }
}

/** One side of the offer: a heading and its cards with image, variant and quantity. */
private fun LazyListScope.side(title: StringResource, cards: List<TradeItem>) {
    item { SectionHeader(stringResource(title)) }
    if (cards.isEmpty()) {
        item {
            Text(
                text = stringResource(Res.string.trade_offer_no_cards),
                style = CardwiseTheme.typography.caption,
                color = CardwiseTheme.colors.muted,
            )
        }
    }
    items(cards) { entry ->
        CardQuantityRow(
            name = entry.card.data.name,
            meta = cardMeta(entry.card, entry.variant),
            quantity = entry.quantity,
            artwork = { CardThumbnail(entry.card) },
        )
    }
}

@Composable
private fun Message(text: String) {
    Panel(Modifier.padding(top = 8.dp)) {
        Text(stringResource(Res.string.trade_offer_message), style = CardwiseTheme.typography.caption, color = CardwiseTheme.colors.muted)
        Text(text, style = CardwiseTheme.typography.body, color = CardwiseTheme.colors.text, modifier = Modifier.padding(top = 8.dp))
    }
}

@Composable
private fun Failure(failure: TradeFailure) {
    Text(
        text = stringResource(
            when (failure) {
                TradeFailure.CardsMissing -> Res.string.trade_offer_cards_missing
                TradeFailure.Other -> Res.string.trade_offer_action_failed
            },
        ),
        style = CardwiseTheme.typography.caption,
        color = CardwiseTheme.colors.danger,
    )
}

/** The buttons for an open offer: accept, counter or decline one that came in, withdraw one the user sent. */
@Composable
private fun Answers(incoming: Boolean, enabled: Boolean, onAsk: (TradeAnswer) -> Unit, onCounter: () -> Unit) {
    Column(Modifier.padding(top = 8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        if (incoming) {
            CardwiseButton(
                text = stringResource(Res.string.trade_offer_accept),
                onClick = { onAsk(TradeAnswer.Accept) },
                modifier = Modifier.fillMaxWidth(),
                enabled = enabled,
            )
            CardwiseButton(
                text = stringResource(Res.string.trade_offer_counter),
                onClick = onCounter,
                modifier = Modifier.fillMaxWidth(),
                variant = ButtonVariant.Soft,
                enabled = enabled,
            )
            CardwiseButton(
                text = stringResource(Res.string.trade_offer_decline),
                onClick = { onAsk(TradeAnswer.Decline) },
                modifier = Modifier.fillMaxWidth(),
                variant = ButtonVariant.Danger,
                enabled = enabled,
            )
        } else {
            CardwiseButton(
                text = stringResource(Res.string.trade_offer_withdraw),
                onClick = { onAsk(TradeAnswer.Withdraw) },
                modifier = Modifier.fillMaxWidth(),
                variant = ButtonVariant.Danger,
                enabled = enabled,
            )
        }
    }
}
