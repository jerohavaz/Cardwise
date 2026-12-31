package cardwise.friends

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.unit.dp
import cardwise.api.fileUrl
import cardwise.api.generated.models.Profile
import cardwise.card.CardThumbnail
import cardwise.card.cardMeta
import cardwise.designsystem.components.Avatar
import cardwise.designsystem.components.BackHeader
import cardwise.designsystem.components.ButtonVariant
import cardwise.designsystem.components.CardQuantityRow
import cardwise.designsystem.components.CardwiseButton
import cardwise.designsystem.components.ConfirmSheet
import cardwise.designsystem.components.EmptyState
import cardwise.designsystem.components.NavBarSpace
import cardwise.designsystem.components.SearchField
import cardwise.designsystem.components.SectionHeader
import cardwise.designsystem.components.StatCard
import cardwise.designsystem.icons.CardwiseIcon
import cardwise.designsystem.theme.CardwiseTheme
import cardwise.shared.generated.resources.Res
import cardwise.shared.generated.resources.collection_count
import cardwise.shared.generated.resources.collection_error_message
import cardwise.shared.generated.resources.collection_retry
import cardwise.shared.generated.resources.collection_stat_unique
import cardwise.shared.generated.resources.collector_add
import cardwise.shared.generated.resources.collector_collection
import cardwise.shared.generated.resources.collector_empty_message
import cardwise.shared.generated.resources.collector_empty_title
import cardwise.shared.generated.resources.collector_error_title
import cardwise.shared.generated.resources.collector_following
import cardwise.shared.generated.resources.collector_offer
import cardwise.shared.generated.resources.collector_private_message
import cardwise.shared.generated.resources.collector_private_title
import cardwise.shared.generated.resources.collector_remove
import cardwise.shared.generated.resources.collector_remove_message
import cardwise.shared.generated.resources.collector_remove_title
import cardwise.shared.generated.resources.collector_stat_cards
import cardwise.shared.generated.resources.collector_title
import cardwise.shared.generated.resources.friends_accept
import cardwise.shared.generated.resources.friends_cancel
import cardwise.shared.generated.resources.friends_decline
import cardwise.shared.generated.resources.friends_request_sent
import cardwise.shared.generated.resources.manual_empty_message
import cardwise.shared.generated.resources.manual_search_failed
import cardwise.shared.generated.resources.pokedex_empty_title
import cardwise.shared.generated.resources.pokedex_search_placeholder
import cardwise.shared.generated.resources.profile_username
import org.jetbrains.compose.resources.stringResource

/** Another collector's profile: card counts, the friendship and, for a friend, the collection. */
@Composable
fun CollectorProfileScreen(viewModel: CollectorProfileViewModel, userId: String, onBack: () -> Unit, onOffer: () -> Unit) {
    val state = viewModel.state
    val profile = state.profile
    LaunchedEffect(userId) { viewModel.load(userId) }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(bottom = NavBarSpace),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        item { BackHeader(title = stringResource(Res.string.collector_title), onBack = onBack) }
        when {
            state.loadFailed -> item {
                EmptyState(
                    icon = CardwiseIcon.Users,
                    title = stringResource(Res.string.collector_error_title),
                    message = stringResource(Res.string.collection_error_message),
                    action = {
                        CardwiseButton(
                            text = stringResource(Res.string.collection_retry),
                            onClick = { viewModel.load(userId) },
                            variant = ButtonVariant.Soft,
                        )
                    },
                )
            }
            profile != null -> {
                item { ProfileHeader(profile) }
                item { ProfileStats(profile) }
                item { FriendshipActions(profile, state.busy, viewModel, onOffer) }
                if (profile.friendship == Profile.Friendship.FRIENDS) {
                    collection(profile, state, viewModel)
                } else {
                    item {
                        EmptyState(
                            icon = CardwiseIcon.Layers,
                            title = stringResource(Res.string.collector_private_title),
                            message = stringResource(Res.string.collector_private_message, profile.username),
                        )
                    }
                }
            }
        }
    }

    if (state.confirmRemoval && profile != null) {
        ConfirmSheet(
            title = stringResource(Res.string.collector_remove_title),
            message = stringResource(Res.string.collector_remove_message, profile.username),
            confirmText = stringResource(Res.string.collector_remove),
            onConfirm = viewModel::confirmRemoval,
            onDismiss = viewModel::dismissRemoval,
        )
    }
}

/** Banner with the avatar on its lower edge, then the name and the username. */
@Composable
private fun ProfileHeader(profile: Profile) {
    val colors = CardwiseTheme.colors
    Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
        Box(Modifier.fillMaxWidth()) {
            Box(
                Modifier
                    .fillMaxWidth()
                    .height(100.dp)
                    .background(Brush.linearGradient(listOf(colors.heroGradientStart, colors.heroGradientEnd)), CardwiseTheme.shapes.xl),
            )
            Avatar(
                initials = profile.username.take(2).uppercase(),
                size = 88.dp,
                imageUrl = profile.avatarUrl?.let(::fileUrl),
                modifier = Modifier.align(Alignment.TopCenter).padding(top = 56.dp),
            )
        }
        Text(
            profile.displayName ?: profile.username,
            style = CardwiseTheme.typography.title,
            color = colors.text,
            modifier = Modifier.padding(top = 13.dp),
        )
        // Without a display name the username is already the name above.
        if (profile.displayName != null) {
            Text(
                stringResource(Res.string.profile_username, profile.username),
                style = CardwiseTheme.typography.label,
                color = colors.muted,
                modifier = Modifier.padding(top = 4.dp),
            )
        }
    }
}

/** Total cards and unique cards. */
@Composable
private fun ProfileStats(profile: Profile) {
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        StatCard(
            value = profile.totalCards.toString(),
            label = stringResource(Res.string.collector_stat_cards),
            modifier = Modifier.weight(1f),
        )
        StatCard(
            value = profile.uniqueCards.toString(),
            label = stringResource(Res.string.collection_stat_unique),
            modifier = Modifier.weight(1f),
        )
    }
}

/** The buttons the friendship allows. */
@Composable
private fun FriendshipActions(profile: Profile, busy: Boolean, viewModel: CollectorProfileViewModel, onOffer: () -> Unit) {
    when (profile.friendship) {
        Profile.Friendship.FRIENDS -> Row(horizontalArrangement = Arrangement.spacedBy(9.dp)) {
            // Opens the offer builder with this friend.
            CardwiseButton(
                text = stringResource(Res.string.collector_offer),
                onClick = onOffer,
                icon = CardwiseIcon.Trade,
                modifier = Modifier.weight(2f),
            )
            // Shows the friendship; a tap offers to end it.
            CardwiseButton(
                text = stringResource(Res.string.collector_following),
                onClick = viewModel::askRemoval,
                variant = ButtonVariant.Neutral,
                enabled = !busy,
                modifier = Modifier.weight(1f),
            )
        }
        Profile.Friendship.REQUEST_SENT -> Row(horizontalArrangement = Arrangement.spacedBy(9.dp)) {
            CardwiseButton(
                text = stringResource(Res.string.friends_request_sent),
                onClick = {},
                variant = ButtonVariant.Soft,
                enabled = false,
                modifier = Modifier.weight(2f),
            )
            CardwiseButton(
                text = stringResource(Res.string.friends_cancel),
                onClick = viewModel::cancelRequest,
                variant = ButtonVariant.Neutral,
                enabled = !busy,
                modifier = Modifier.weight(1f),
            )
        }
        Profile.Friendship.REQUEST_RECEIVED -> Row(horizontalArrangement = Arrangement.spacedBy(9.dp)) {
            CardwiseButton(
                text = stringResource(Res.string.friends_accept),
                onClick = viewModel::accept,
                enabled = !busy,
                modifier = Modifier.weight(2f),
            )
            CardwiseButton(
                text = stringResource(Res.string.friends_decline),
                onClick = viewModel::decline,
                variant = ButtonVariant.Neutral,
                enabled = !busy,
                modifier = Modifier.weight(1f),
            )
        }
        Profile.Friendship.NONE -> CardwiseButton(
            text = stringResource(Res.string.collector_add),
            onClick = viewModel::sendRequest,
            icon = CardwiseIcon.Plus,
            enabled = !busy,
            modifier = Modifier.fillMaxWidth(),
        )
    }
}

/** The friend's cards with how many they have, with a search; more are loaded while scrolling. */
private fun LazyListScope.collection(profile: Profile, state: CollectorProfileUiState, viewModel: CollectorProfileViewModel) {
    item {
        SectionHeader(
            title = stringResource(Res.string.collector_collection),
            actionText = stringResource(Res.string.collection_count, profile.uniqueCards.toInt()),
        )
    }
    if (profile.uniqueCards == 0L) {
        item {
            EmptyState(
                icon = CardwiseIcon.Layers,
                title = stringResource(Res.string.collector_empty_title),
                message = stringResource(Res.string.collector_empty_message, profile.username),
            )
        }
        return
    }
    item {
        SearchField(
            value = state.query,
            onValueChange = viewModel::onQueryChange,
            placeholder = stringResource(Res.string.pokedex_search_placeholder),
        )
    }
    when {
        state.searchFailed -> {
            item {
                EmptyState(
                    icon = CardwiseIcon.Layers,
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
            return
        }
        state.entries.isEmpty() -> {
            if (!state.isSearching) {
                item {
                    EmptyState(
                        icon = CardwiseIcon.Search,
                        title = stringResource(Res.string.pokedex_empty_title),
                        message = stringResource(Res.string.manual_empty_message),
                    )
                }
            }
            return
        }
    }
    items(state.entries, key = { it.id }) { entry ->
        CardQuantityRow(
            name = entry.card.data.name,
            meta = cardMeta(entry.card, entry.variant),
            quantity = entry.quantity,
            artwork = { CardThumbnail(entry.card) },
        )
    }
    // Loads the next page once the end of the list comes into view.
    if (!state.endReached) {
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
