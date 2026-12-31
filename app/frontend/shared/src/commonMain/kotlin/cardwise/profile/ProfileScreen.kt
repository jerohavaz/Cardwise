package cardwise.profile

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.CircularProgressIndicator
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import cardwise.api.fileUrl
import cardwise.api.generated.models.GetMeOutputBody
import cardwise.designsystem.components.Avatar
import cardwise.designsystem.components.AvatarGradients
import cardwise.designsystem.components.BottomSheet
import cardwise.designsystem.components.ButtonVariant
import cardwise.designsystem.components.CardwiseButton
import cardwise.designsystem.components.ErrorState
import cardwise.designsystem.components.InfoBanner
import cardwise.designsystem.components.NavBarSpace
import cardwise.designsystem.components.Panel
import cardwise.designsystem.components.ScreenHeader
import cardwise.designsystem.components.SettingsRow
import cardwise.designsystem.components.StatCard
import cardwise.designsystem.icons.CardwiseIcon
import cardwise.designsystem.theme.CardwiseTheme
import cardwise.shared.generated.resources.Res
import cardwise.shared.generated.resources.action_logout
import cardwise.shared.generated.resources.collection_stat_unique
import cardwise.shared.generated.resources.collector_error_title
import cardwise.shared.generated.resources.collector_stat_cards
import cardwise.shared.generated.resources.nav_friends
import cardwise.shared.generated.resources.nav_profile
import cardwise.shared.generated.resources.profile_edit
import cardwise.shared.generated.resources.profile_email_title
import cardwise.shared.generated.resources.profile_eyebrow
import cardwise.shared.generated.resources.profile_logout_everywhere
import cardwise.shared.generated.resources.profile_logout_everywhere_failed
import cardwise.shared.generated.resources.profile_logout_message
import cardwise.shared.generated.resources.profile_logout_title
import cardwise.shared.generated.resources.profile_photo_title
import cardwise.shared.generated.resources.profile_saved
import cardwise.shared.generated.resources.profile_username
import org.jetbrains.compose.resources.stringResource

/**
 * The profile tab: who is signed in, their numbers, the way to change the profile, the picture and the email address,
 * and signing out on this device or on all devices.
 *
 * @param logoutFailed signing out on all devices did not work, so the user is still signed in
 */
@Composable
fun ProfileScreen(
    viewModel: ProfileViewModel,
    logoutFailed: Boolean,
    onOpenPhoto: () -> Unit,
    onEdit: () -> Unit,
    onChangeEmail: () -> Unit,
    onLogout: () -> Unit,
    onLogoutEverywhere: () -> Unit,
) {
    val state = viewModel.state
    val me = state.me
    var confirmLogout by remember { mutableStateOf(false) }
    // Every visit loads anew, so the numbers follow what happened in the other tabs.
    LaunchedEffect(Unit) { viewModel.load() }

    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(bottom = NavBarSpace)) {
        ScreenHeader(
            eyebrow = stringResource(Res.string.profile_eyebrow),
            title = stringResource(Res.string.nav_profile),
        )
        when {
            state.loadFailed -> ErrorState(CardwiseIcon.User, stringResource(Res.string.collector_error_title), viewModel::load)
            me == null -> Box(Modifier.fillMaxWidth().padding(top = 64.dp), contentAlignment = Alignment.Center) {
                CircularProgressIndicator(color = CardwiseTheme.colors.blue)
            }
            else -> {
                AnimatedVisibility(state.saved) {
                    InfoBanner(stringResource(Res.string.profile_saved), Modifier.padding(top = 16.dp))
                }
                Header(me, onOpenPhoto)
                Stats(me)
                Panel(Modifier.padding(top = 20.dp), contentPadding = 0.dp) {
                    SettingsRow(stringResource(Res.string.profile_edit), CardwiseIcon.Pencil, onEdit)
                    HorizontalDivider(color = CardwiseTheme.colors.line)
                    SettingsRow(stringResource(Res.string.profile_photo_title), CardwiseIcon.Camera, onOpenPhoto)
                    HorizontalDivider(color = CardwiseTheme.colors.line)
                    SettingsRow(stringResource(Res.string.profile_email_title), CardwiseIcon.Mail, onChangeEmail, detail = me.email)
                }
                CardwiseButton(
                    text = stringResource(Res.string.action_logout),
                    onClick = { confirmLogout = true },
                    variant = ButtonVariant.Danger,
                    modifier = Modifier.fillMaxWidth().padding(top = 24.dp),
                )
                if (logoutFailed) {
                    Text(
                        stringResource(Res.string.profile_logout_everywhere_failed),
                        style = CardwiseTheme.typography.caption,
                        color = CardwiseTheme.colors.danger,
                        modifier = Modifier.padding(top = 10.dp),
                    )
                }
            }
        }
    }

    if (confirmLogout) {
        LogoutSheet(
            onLogout = {
                confirmLogout = false
                onLogout()
            },
            onLogoutEverywhere = {
                confirmLogout = false
                onLogoutEverywhere()
            },
            onDismiss = { confirmLogout = false },
        )
    }
}

/** Profile picture, name, username and bio. A tap on the picture opens it in large. */
@Composable
private fun Header(me: GetMeOutputBody, onOpenPhoto: () -> Unit) {
    val colors = CardwiseTheme.colors
    Column(Modifier.fillMaxWidth().padding(top = 32.dp, bottom = 21.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Avatar(
            initials = me.shownName.take(2).uppercase(),
            size = 88.dp,
            gradient = AvatarGradients.Blue,
            imageUrl = me.avatarUrl?.let(::fileUrl),
            modifier = Modifier.clip(CircleShape).clickable(
                onClickLabel = stringResource(Res.string.profile_photo_title),
                role = Role.Button,
                onClick = onOpenPhoto,
            ),
        )
        Text(me.shownName, style = CardwiseTheme.typography.title, color = colors.text, modifier = Modifier.padding(top = 13.dp))
        // Without a display name the username is already the name above.
        if (me.displayName != null) {
            Text(
                stringResource(Res.string.profile_username, me.username.orEmpty()),
                style = CardwiseTheme.typography.label,
                color = colors.muted,
                modifier = Modifier.padding(top = 4.dp),
            )
        }
        me.bio?.let {
            Text(
                it,
                style = CardwiseTheme.typography.label,
                color = colors.text,
                textAlign = TextAlign.Center,
                modifier = Modifier.padding(top = 13.dp),
            )
        }
    }
}

/** Total cards, unique cards and friends. */
@Composable
private fun Stats(me: GetMeOutputBody) {
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        StatCard(me.totalCards.toString(), stringResource(Res.string.collector_stat_cards), Modifier.weight(1f))
        StatCard(me.uniqueCards.toString(), stringResource(Res.string.collection_stat_unique), Modifier.weight(1f))
        StatCard(me.friendCount.toString(), stringResource(Res.string.nav_friends), Modifier.weight(1f))
    }
}

/** Asks before signing out, and where: on this device only or on all of them. */
@Composable
private fun LogoutSheet(onLogout: () -> Unit, onLogoutEverywhere: () -> Unit, onDismiss: () -> Unit) {
    BottomSheet(title = stringResource(Res.string.profile_logout_title), onDismiss = onDismiss) {
        Text(
            stringResource(Res.string.profile_logout_message),
            style = CardwiseTheme.typography.caption,
            color = CardwiseTheme.colors.muted,
            modifier = Modifier.padding(top = 16.dp),
        )
        CardwiseButton(
            text = stringResource(Res.string.action_logout),
            onClick = onLogout,
            variant = ButtonVariant.Danger,
            modifier = Modifier.fillMaxWidth().padding(top = 18.dp),
        )
        CardwiseButton(
            text = stringResource(Res.string.profile_logout_everywhere),
            onClick = onLogoutEverywhere,
            variant = ButtonVariant.Neutral,
            modifier = Modifier.fillMaxWidth().padding(top = 9.dp),
        )
    }
}
