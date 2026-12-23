package cardwise.friends

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import cardwise.designsystem.components.EmptyState
import cardwise.designsystem.components.NavBarSpace
import cardwise.designsystem.components.ScreenHeader
import cardwise.designsystem.components.SearchField
import cardwise.designsystem.components.SegmentedControl
import cardwise.designsystem.icons.CardwiseIcon
import cardwise.shared.generated.resources.Res
import cardwise.shared.generated.resources.friends_empty_message
import cardwise.shared.generated.resources.friends_empty_title
import cardwise.shared.generated.resources.friends_eyebrow
import cardwise.shared.generated.resources.friends_search_placeholder
import cardwise.shared.generated.resources.friends_subtitle
import cardwise.shared.generated.resources.friends_view_discover
import cardwise.shared.generated.resources.friends_view_mine
import cardwise.shared.generated.resources.nav_friends
import org.jetbrains.compose.resources.stringResource

/**
 * The friends tab: search with the views "My friends" and "Discover".
 * Until the backend has the friends endpoints, both views show the empty state.
 */
@Composable
fun FriendsScreen() {
    var query by rememberSaveable { mutableStateOf("") }
    var view by rememberSaveable { mutableIntStateOf(0) }

    Column(
        modifier = Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(bottom = NavBarSpace),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        ScreenHeader(
            eyebrow = stringResource(Res.string.friends_eyebrow),
            title = stringResource(Res.string.nav_friends),
            subtitle = stringResource(Res.string.friends_subtitle),
        )
        SearchField(
            value = query,
            onValueChange = { query = it },
            placeholder = stringResource(Res.string.friends_search_placeholder),
        )
        SegmentedControl(
            options = listOf(
                stringResource(Res.string.friends_view_mine),
                stringResource(Res.string.friends_view_discover),
            ),
            selectedIndex = view,
            onSelect = { view = it },
        )
        EmptyState(
            icon = CardwiseIcon.Users,
            title = stringResource(Res.string.friends_empty_title),
            message = stringResource(Res.string.friends_empty_message),
        )
    }
}
