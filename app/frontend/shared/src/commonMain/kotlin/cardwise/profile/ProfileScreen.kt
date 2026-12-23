package cardwise.profile

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import cardwise.designsystem.components.Avatar
import cardwise.designsystem.components.AvatarGradients
import cardwise.designsystem.components.ButtonVariant
import cardwise.designsystem.components.CardwiseButton
import cardwise.designsystem.components.ConfirmSheet
import cardwise.designsystem.components.NavBarSpace
import cardwise.designsystem.components.ScreenHeader
import cardwise.designsystem.theme.CardwiseTheme
import cardwise.shared.generated.resources.Res
import cardwise.shared.generated.resources.action_logout
import cardwise.shared.generated.resources.nav_profile
import cardwise.shared.generated.resources.profile_eyebrow
import cardwise.shared.generated.resources.profile_logout_message
import cardwise.shared.generated.resources.profile_logout_title
import cardwise.shared.generated.resources.profile_username
import org.jetbrains.compose.resources.stringResource

/** The profile tab: who is signed in, and signing out after a confirmation. */
@Composable
fun ProfileScreen(username: String, email: String, onLogout: () -> Unit) {
    val colors = CardwiseTheme.colors
    var confirmLogout by remember { mutableStateOf(false) }

    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(bottom = NavBarSpace)) {
        ScreenHeader(
            eyebrow = stringResource(Res.string.profile_eyebrow),
            title = stringResource(Res.string.nav_profile),
        )
        Column(
            modifier = Modifier.fillMaxWidth().padding(top = 32.dp, bottom = 32.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Avatar(initials = username.take(2).uppercase(), size = 88.dp, gradient = AvatarGradients.Blue)
            Text(
                stringResource(Res.string.profile_username, username),
                style = CardwiseTheme.typography.title,
                color = colors.text,
                modifier = Modifier.padding(top = 13.dp),
            )
            Text(email, style = CardwiseTheme.typography.label, color = colors.muted, modifier = Modifier.padding(top = 6.dp))
        }
        CardwiseButton(
            text = stringResource(Res.string.action_logout),
            onClick = { confirmLogout = true },
            variant = ButtonVariant.Danger,
            modifier = Modifier.fillMaxWidth(),
        )
    }

    if (confirmLogout) {
        ConfirmSheet(
            title = stringResource(Res.string.profile_logout_title),
            message = stringResource(Res.string.profile_logout_message),
            confirmText = stringResource(Res.string.action_logout),
            onConfirm = {
                confirmLogout = false
                onLogout()
            },
            onDismiss = { confirmLogout = false },
        )
    }
}
