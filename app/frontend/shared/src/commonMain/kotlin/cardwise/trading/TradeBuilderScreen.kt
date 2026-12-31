package cardwise.trading

import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import cardwise.api.fileUrl
import cardwise.api.generated.models.Friend
import cardwise.api.generated.models.TradeUser
import cardwise.card.CardThumbnail
import cardwise.card.cardMeta
import cardwise.designsystem.components.BackHeader
import cardwise.designsystem.components.BottomSheet
import cardwise.designsystem.components.ButtonVariant
import cardwise.designsystem.components.CardRow
import cardwise.designsystem.components.CardwiseButton
import cardwise.designsystem.components.CardwiseTextField
import cardwise.designsystem.components.EmptyState
import cardwise.designsystem.components.ErrorState
import cardwise.designsystem.components.HiddenNavBarSpace
import cardwise.designsystem.components.NavBarSlideMillis
import cardwise.designsystem.components.NavBarSpace
import cardwise.designsystem.components.PersonRow
import cardwise.designsystem.components.ScreenHeader
import cardwise.designsystem.components.SegmentedControl
import cardwise.designsystem.components.StatCard
import cardwise.designsystem.components.Stepper
import cardwise.designsystem.components.StickyActionBar
import cardwise.designsystem.components.UserAvatar
import cardwise.designsystem.icons.CardwiseIcon
import cardwise.designsystem.theme.CardwiseTheme
import cardwise.format.formatDate
import cardwise.shared.generated.resources.Res
import cardwise.shared.generated.resources.collection_retry
import cardwise.shared.generated.resources.friends_none_title
import cardwise.shared.generated.resources.friends_since
import cardwise.shared.generated.resources.trade_builder_available
import cardwise.shared.generated.resources.trade_builder_cards_missing
import cardwise.shared.generated.resources.trade_builder_change
import cardwise.shared.generated.resources.trade_builder_continue
import cardwise.shared.generated.resources.trade_builder_counter_refused
import cardwise.shared.generated.resources.trade_builder_counter_title
import cardwise.shared.generated.resources.trade_builder_error_title
import cardwise.shared.generated.resources.trade_builder_hint
import cardwise.shared.generated.resources.trade_builder_message
import cardwise.shared.generated.resources.trade_builder_message_placeholder
import cardwise.shared.generated.resources.trade_builder_mine
import cardwise.shared.generated.resources.trade_builder_no_friends_message
import cardwise.shared.generated.resources.trade_builder_pick_subtitle
import cardwise.shared.generated.resources.trade_builder_pick_title
import cardwise.shared.generated.resources.trade_builder_send
import cardwise.shared.generated.resources.trade_builder_send_counter
import cardwise.shared.generated.resources.trade_builder_step
import cardwise.shared.generated.resources.trade_builder_summary
import cardwise.shared.generated.resources.trade_builder_theirs
import cardwise.shared.generated.resources.trade_builder_title
import cardwise.shared.generated.resources.trade_builder_with
import cardwise.shared.generated.resources.trade_offer_action_failed
import cardwise.shared.generated.resources.trade_offer_no_cards
import cardwise.shared.generated.resources.trade_offer_you_get
import cardwise.shared.generated.resources.trade_offer_you_give
import org.jetbrains.compose.resources.stringResource

/** Room for the button that floats above the navigation bar. */
private val ActionBarSpace = 76.dp

/**
 * Builds a trade offer: pick a friend, pick cards on both sides, then send it with an optional message.
 * With [friendId] the friend is already set; with [counterOfferId] the offer answers that one and starts with its cards.
 * With [navBarHidden] the button at the bottom takes the place of the navigation bar.
 */
@Composable
fun TradeBuilderScreen(
    viewModel: TradeBuilderViewModel,
    friendId: String?,
    counterOfferId: String?,
    navBarHidden: Boolean,
    onBack: () -> Unit,
    onSent: (String) -> Unit,
) {
    val state = viewModel.state
    val friend = state.friend
    val counter = counterOfferId != null
    LaunchedEffect(friendId, counterOfferId) { viewModel.start(friendId, counterOfferId) }
    val barSpace by animateDpAsState(if (navBarHidden) HiddenNavBarSpace else NavBarSpace, tween(NavBarSlideMillis))

    Box(Modifier.fillMaxSize()) {
        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(bottom = NavBarSpace + ActionBarSpace),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            item {
                BackHeader(
                    title = stringResource(if (counter) Res.string.trade_builder_counter_title else Res.string.trade_builder_title),
                    onBack = onBack,
                )
            }
            when {
                state.loadFailed -> item {
                    ErrorState(CardwiseIcon.Trade, stringResource(Res.string.trade_builder_error_title)) {
                        viewModel.start(friendId, counterOfferId)
                    }
                }
                state.isLoading -> Unit
                friend == null -> friends(state.friends, viewModel::pick)
                // A counter offer goes to the sender of the offer it answers, so the friend is fixed.
                else -> cards(friend, state, viewModel, onChange = if (counter) null else ({ viewModel.start(null, null) }))
            }
        }
        if (friend != null && !state.isLoading && !state.loadFailed) {
            StickyActionBar(bottomSpace = barSpace) {
                CardwiseButton(
                    text = stringResource(Res.string.trade_builder_continue),
                    onClick = viewModel::review,
                    modifier = Modifier.fillMaxWidth(),
                    enabled = state.canSend,
                )
            }
        }
    }

    if (state.reviewing) {
        Summary(viewModel, counter) { viewModel.send(counterOfferId, onSent) }
    }
}

/** Step 1: the friends to pick from. */
private fun LazyListScope.friends(friends: List<Friend>, onPick: (Friend) -> Unit) {
    item {
        ScreenHeader(
            eyebrow = stringResource(Res.string.trade_builder_step),
            title = stringResource(Res.string.trade_builder_pick_title),
            subtitle = stringResource(Res.string.trade_builder_pick_subtitle),
        )
    }
    if (friends.isEmpty()) {
        item {
            EmptyState(
                icon = CardwiseIcon.Users,
                title = stringResource(Res.string.friends_none_title),
                message = stringResource(Res.string.trade_builder_no_friends_message),
            )
        }
    }
    items(friends, key = { it.id }) { friend ->
        PersonRow(
            name = friend.username,
            subtitle = stringResource(Res.string.friends_since, formatDate(friend.since)),
            avatar = { UserAvatar(friend.username, friend.avatarUrl?.let(::fileUrl)) },
            onClick = { onPick(friend) },
        )
    }
}

/** Step 2: the friend, the two card lists and how many copies of each card go into the offer. */
private fun LazyListScope.cards(friend: TradeUser, state: TradeBuilderUiState, viewModel: TradeBuilderViewModel, onChange: (() -> Unit)?) {
    item {
        PersonRow(
            name = stringResource(Res.string.trade_builder_with, friend.username),
            subtitle = stringResource(Res.string.trade_builder_hint),
            avatar = { UserAvatar(friend.username, friend.avatarUrl?.let(::fileUrl)) },
            trailing = if (onChange == null) null else {
                {
                    Text(
                        text = stringResource(Res.string.trade_builder_change),
                        style = CardwiseTheme.typography.labelStrong,
                        color = CardwiseTheme.colors.blue,
                        modifier = Modifier.clickable(onClick = onChange).padding(6.dp),
                    )
                }
            },
        )
    }
    item {
        SegmentedControl(
            options = listOf(
                stringResource(Res.string.trade_builder_mine, state.giveCount),
                stringResource(Res.string.trade_builder_theirs, state.getCount),
            ),
            selectedIndex = state.side.ordinal,
            onSelect = { viewModel.selectSide(BuilderSide.entries[it]) },
        )
    }
    val mine = state.side == BuilderSide.Mine
    if (mine) {
        items(state.mine, key = { it.id }) { entry ->
            PickRow(
                name = entry.card.data.name,
                meta = cardMeta(entry.card, entry.variant),
                available = entry.quantity,
                picked = state.give[entry.variant.id] ?: 0,
                onPick = { viewModel.setQuantity(entry.variant.id, it) },
                artwork = { CardThumbnail(entry.card) },
            )
        }
    } else {
        items(state.theirs, key = { it.id }) { entry ->
            PickRow(
                name = entry.card.data.name,
                meta = cardMeta(entry.card, entry.variant),
                available = entry.quantity,
                picked = state.get[entry.variant.id] ?: 0,
                onPick = { viewModel.setQuantity(entry.variant.id, it) },
                artwork = { CardThumbnail(entry.card) },
            )
        }
    }
    val loaded = if (mine) state.mine.size else state.theirs.size
    val endReached = if (mine) state.mineEndReached else state.theirsEndReached
    if (loaded == 0) {
        item {
            Text(
                text = stringResource(Res.string.trade_offer_no_cards),
                style = CardwiseTheme.typography.caption,
                color = CardwiseTheme.colors.muted,
            )
        }
    }
    // Loads the next page of the open list once its end comes into view.
    if (!endReached) {
        item(key = state.side.name) {
            Box(Modifier.fillMaxWidth().padding(vertical = 16.dp), contentAlignment = Alignment.Center) {
                if (state.moreFailed) {
                    CardwiseButton(
                        text = stringResource(Res.string.collection_retry),
                        onClick = viewModel::loadMore,
                        variant = ButtonVariant.Soft,
                    )
                } else {
                    LaunchedEffect(loaded) { viewModel.loadMore() }
                    CircularProgressIndicator(color = CardwiseTheme.colors.blue)
                }
            }
        }
    }
}

/** One card to pick from: the stepper goes from 0 to the copies the owner has. */
@Composable
private fun PickRow(name: String, meta: String, available: Int, picked: Int, onPick: (Int) -> Unit, artwork: @Composable () -> Unit) {
    CardRow(
        name = name,
        meta = meta + "\n" + stringResource(Res.string.trade_builder_available, available),
        artwork = artwork,
    ) {
        Stepper(value = picked, onValueChange = onPick, min = 0, max = available)
    }
}

/** The last step: how many cards go each way, the optional message and the send button. */
@Composable
private fun Summary(viewModel: TradeBuilderViewModel, counter: Boolean, onSend: () -> Unit) {
    BottomSheet(title = stringResource(Res.string.trade_builder_summary), onDismiss = viewModel::dismissReview) {
        // Read in here and not handed in: the sheet draws on its own, and a text that reaches the field late moves its cursor.
        val state = viewModel.state
        Row(Modifier.fillMaxWidth().padding(top = 16.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            StatCard(state.giveCount.toString(), stringResource(Res.string.trade_offer_you_give), Modifier.weight(1f))
            StatCard(state.getCount.toString(), stringResource(Res.string.trade_offer_you_get), Modifier.weight(1f))
        }
        CardwiseTextField(
            value = state.message,
            onValueChange = viewModel::onMessageChange,
            label = stringResource(Res.string.trade_builder_message),
            placeholder = stringResource(Res.string.trade_builder_message_placeholder),
            modifier = Modifier.padding(top = 16.dp),
        )
        state.failure?.let { failure ->
            Text(
                text = stringResource(
                    when {
                        failure == TradeFailure.Other -> Res.string.trade_offer_action_failed
                        counter -> Res.string.trade_builder_counter_refused
                        else -> Res.string.trade_builder_cards_missing
                    },
                ),
                style = CardwiseTheme.typography.caption,
                color = CardwiseTheme.colors.danger,
                modifier = Modifier.padding(top = 10.dp),
            )
        }
        CardwiseButton(
            text = stringResource(if (counter) Res.string.trade_builder_send_counter else Res.string.trade_builder_send),
            onClick = onSend,
            modifier = Modifier.fillMaxWidth().padding(top = 16.dp),
            enabled = !state.isSending,
        )
    }
}
