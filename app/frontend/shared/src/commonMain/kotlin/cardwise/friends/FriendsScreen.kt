package cardwise.friends

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import cardwise.api.generated.models.FriendRequest
import cardwise.api.generated.models.SearchResult
import cardwise.designsystem.components.Avatar
import cardwise.designsystem.components.ButtonVariant
import cardwise.designsystem.components.CardwiseBadge
import cardwise.designsystem.components.CardwiseButton
import cardwise.designsystem.components.CircleIconButton
import cardwise.designsystem.components.EmptyState
import cardwise.designsystem.components.NavBarSpace
import cardwise.designsystem.components.PersonRow
import cardwise.designsystem.components.ScreenHeader
import cardwise.designsystem.components.SearchField
import cardwise.designsystem.components.SectionHeader
import cardwise.designsystem.components.SegmentedControl
import cardwise.designsystem.icons.CardwiseIcon
import cardwise.format.formatDate
import cardwise.shared.generated.resources.Res
import cardwise.shared.generated.resources.collection_error_message
import cardwise.shared.generated.resources.collection_retry
import cardwise.shared.generated.resources.friends_accept
import cardwise.shared.generated.resources.friends_are_friends
import cardwise.shared.generated.resources.friends_cancel
import cardwise.shared.generated.resources.friends_decline
import cardwise.shared.generated.resources.friends_empty_message
import cardwise.shared.generated.resources.friends_empty_title
import cardwise.shared.generated.resources.friends_error_title
import cardwise.shared.generated.resources.friends_eyebrow
import cardwise.shared.generated.resources.friends_no_requests_message
import cardwise.shared.generated.resources.friends_no_requests_title
import cardwise.shared.generated.resources.friends_none_message
import cardwise.shared.generated.resources.friends_none_title
import cardwise.shared.generated.resources.friends_others
import cardwise.shared.generated.resources.friends_request_received
import cardwise.shared.generated.resources.friends_request_sent
import cardwise.shared.generated.resources.friends_requests
import cardwise.shared.generated.resources.friends_search_placeholder
import cardwise.shared.generated.resources.friends_send
import cardwise.shared.generated.resources.friends_since
import cardwise.shared.generated.resources.friends_subtitle
import cardwise.shared.generated.resources.friends_view_friends
import cardwise.shared.generated.resources.friends_view_mine
import cardwise.shared.generated.resources.nav_friends
import org.jetbrains.compose.resources.stringResource

/** The friends tab: friends and other users in "Friends", open requests in "Requests". Each row opens the user's profile. */
@Composable
fun FriendsScreen(viewModel: FriendsViewModel, onOpenProfile: (userId: String) -> Unit) {
    val state = viewModel.state
    LaunchedEffect(Unit) { viewModel.refresh() }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(bottom = NavBarSpace),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        item {
            ScreenHeader(
                eyebrow = stringResource(Res.string.friends_eyebrow),
                title = stringResource(Res.string.nav_friends),
                subtitle = stringResource(Res.string.friends_subtitle),
            )
        }
        item {
            SearchField(
                value = state.query,
                onValueChange = viewModel::onQueryChange,
                placeholder = stringResource(Res.string.friends_search_placeholder),
                modifier = Modifier.padding(top = 4.dp),
            )
        }
        item {
            SegmentedControl(
                options = listOf(
                    stringResource(Res.string.friends_view_friends, state.friends.size),
                    stringResource(Res.string.friends_requests, state.incoming.size + state.outgoing.size),
                ),
                selectedIndex = state.view.ordinal,
                onSelect = { viewModel.selectView(FriendsView.entries[it]) },
            )
        }
        when (state.view) {
            FriendsView.Friends -> friends(state, viewModel, onOpenProfile)
            FriendsView.Requests -> requests(state, viewModel, onOpenProfile)
        }
    }
}

/** The friends; while searching, the other users the query finds follow below. */
private fun LazyListScope.friends(state: FriendsUiState, viewModel: FriendsViewModel, onOpen: (String) -> Unit) {
    val query = state.query.trim()
    val friends = state.friends.filter { it.username.contains(query, ignoreCase = true) }
    val others = state.results.filter { it.friendship != SearchResult.Friendship.FRIENDS }
    when {
        state.loadFailed -> item { ErrorState(stringResource(Res.string.friends_error_title), viewModel::refresh) }
        state.isLoading && state.friends.isEmpty() -> Unit
        friends.isEmpty() && others.isEmpty() -> when {
            query.isEmpty() -> item {
                EmptyState(CardwiseIcon.Users, stringResource(Res.string.friends_none_title), stringResource(Res.string.friends_none_message))
            }
            state.isSearching -> Unit
            else -> item { NoMatches() }
        }
        else -> {
            // The friends only get a heading when other users follow them.
            if (friends.isNotEmpty() && others.isNotEmpty()) {
                item { SectionHeader(stringResource(Res.string.friends_view_mine)) }
            }
            items(friends, key = { it.id }) { friend ->
                PersonRow(
                    name = friend.username,
                    subtitle = stringResource(Res.string.friends_since, formatDate(friend.since)),
                    avatar = { UserAvatar(friend.username) },
                    onClick = { onOpen(friend.id) },
                )
            }
            if (others.isNotEmpty()) {
                item { SectionHeader(stringResource(Res.string.friends_others)) }
                items(others, key = { it.id }) { result ->
                    // An action on a result is tracked by the user or, for an open request, by the request.
                    SearchRow(result, busy = result.id in state.busy || result.requestId?.let { it in state.busy } == true, viewModel, onOpen)
                }
            }
        }
    }
}

/** Received requests, then sent ones; the search field filters both by username. */
private fun LazyListScope.requests(state: FriendsUiState, viewModel: FriendsViewModel, onOpen: (String) -> Unit) {
    val query = state.query.trim()
    val incoming = state.incoming.filter { it.user.username.contains(query, ignoreCase = true) }
    val outgoing = state.outgoing.filter { it.user.username.contains(query, ignoreCase = true) }
    when {
        state.loadFailed -> item { ErrorState(stringResource(Res.string.friends_error_title), viewModel::refresh) }
        state.isLoading && state.incoming.isEmpty() && state.outgoing.isEmpty() -> Unit
        incoming.isEmpty() && outgoing.isEmpty() -> item {
            if (query.isEmpty()) {
                EmptyState(CardwiseIcon.Users, stringResource(Res.string.friends_no_requests_title), stringResource(Res.string.friends_no_requests_message))
            } else {
                NoMatches()
            }
        }
        else -> {
            items(incoming, key = { it.id }) { request -> IncomingRow(request, request.id in state.busy, viewModel, onOpen) }
            items(outgoing, key = { it.id }) { request -> OutgoingRow(request, request.id in state.busy, viewModel, onOpen) }
        }
    }
}

@Composable
private fun IncomingRow(request: FriendRequest, busy: Boolean, viewModel: FriendsViewModel, onOpen: (String) -> Unit) {
    PersonRow(
        name = request.user.username,
        subtitle = stringResource(Res.string.friends_request_received),
        avatar = { UserAvatar(request.user.username) },
        onClick = { onOpen(request.user.id) },
        trailing = {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                CircleIconButton(
                    icon = CardwiseIcon.Close,
                    onClick = { viewModel.decline(request.id) },
                    contentDescription = stringResource(Res.string.friends_decline),
                )
                CardwiseButton(
                    text = stringResource(Res.string.friends_accept),
                    onClick = { viewModel.accept(request.id) },
                    variant = ButtonVariant.Soft,
                    enabled = !busy,
                )
            }
        },
    )
}

@Composable
private fun OutgoingRow(request: FriendRequest, busy: Boolean, viewModel: FriendsViewModel, onOpen: (String) -> Unit) {
    PersonRow(
        name = request.user.username,
        subtitle = stringResource(Res.string.friends_request_sent),
        avatar = { UserAvatar(request.user.username) },
        onClick = { onOpen(request.user.id) },
        trailing = {
            CardwiseButton(
                text = stringResource(Res.string.friends_cancel),
                onClick = { viewModel.cancel(request.id) },
                variant = ButtonVariant.Neutral,
                enabled = !busy,
            )
        },
    )
}

@Composable
private fun SearchRow(result: SearchResult, busy: Boolean, viewModel: FriendsViewModel, onOpen: (String) -> Unit) {
    val requestId = result.requestId
    PersonRow(
        name = result.username,
        subtitle = when (result.friendship) {
            SearchResult.Friendship.REQUEST_SENT -> stringResource(Res.string.friends_request_sent)
            SearchResult.Friendship.REQUEST_RECEIVED -> stringResource(Res.string.friends_request_received)
            else -> null
        },
        avatar = { UserAvatar(result.username) },
        onClick = { onOpen(result.id) },
        trailing = {
            when {
                result.friendship == SearchResult.Friendship.FRIENDS -> CardwiseBadge(stringResource(Res.string.friends_are_friends))
                result.friendship == SearchResult.Friendship.REQUEST_SENT && requestId != null -> CardwiseButton(
                    text = stringResource(Res.string.friends_cancel),
                    onClick = { viewModel.cancel(requestId) },
                    variant = ButtonVariant.Neutral,
                    enabled = !busy,
                )
                result.friendship == SearchResult.Friendship.REQUEST_RECEIVED && requestId != null -> CardwiseButton(
                    text = stringResource(Res.string.friends_accept),
                    onClick = { viewModel.accept(requestId) },
                    variant = ButtonVariant.Soft,
                    enabled = !busy,
                )
                else -> CardwiseButton(
                    text = stringResource(Res.string.friends_send),
                    onClick = { viewModel.sendRequest(result.id) },
                    variant = ButtonVariant.Soft,
                    icon = CardwiseIcon.Plus,
                    enabled = !busy,
                )
            }
        },
    )
}

/** Initials until users can upload a profile picture. */
@Composable
private fun UserAvatar(username: String) {
    Avatar(initials = username.take(2).uppercase())
}

@Composable
private fun NoMatches() {
    EmptyState(CardwiseIcon.Search, stringResource(Res.string.friends_empty_title), stringResource(Res.string.friends_empty_message))
}

@Composable
private fun ErrorState(title: String, onRetry: () -> Unit) {
    EmptyState(
        icon = CardwiseIcon.Users,
        title = title,
        message = stringResource(Res.string.collection_error_message),
        action = {
            CardwiseButton(
                text = stringResource(Res.string.collection_retry),
                onClick = onRetry,
                variant = ButtonVariant.Soft,
            )
        },
    )
}
