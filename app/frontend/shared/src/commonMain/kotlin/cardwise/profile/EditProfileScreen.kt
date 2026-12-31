package cardwise.profile

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import cardwise.PlatformBackHandler
import cardwise.api.generated.models.GetMeOutputBody
import cardwise.designsystem.components.BackHeader
import cardwise.designsystem.components.CardwiseButton
import cardwise.designsystem.components.CardwiseTextArea
import cardwise.designsystem.components.CardwiseTextField
import cardwise.designsystem.components.ConfirmSheet
import cardwise.designsystem.components.NavBarSpace
import cardwise.designsystem.theme.CardwiseTheme
import cardwise.shared.generated.resources.Res
import cardwise.shared.generated.resources.auth_busy
import cardwise.shared.generated.resources.profile_bio
import cardwise.shared.generated.resources.profile_bio_placeholder
import cardwise.shared.generated.resources.profile_discard_confirm
import cardwise.shared.generated.resources.profile_discard_message
import cardwise.shared.generated.resources.profile_discard_title
import cardwise.shared.generated.resources.profile_display_name
import cardwise.shared.generated.resources.profile_display_name_placeholder
import cardwise.shared.generated.resources.profile_edit
import cardwise.shared.generated.resources.profile_save
import cardwise.shared.generated.resources.profile_save_failed
import cardwise.shared.generated.resources.profile_username_hint
import org.jetbrains.compose.resources.stringResource

/**
 * Form for the display name and the bio. Leaving it with unsaved changes asks first.
 *
 * @param me the user as the backend has them; the form starts with their values
 * @param onBack called to leave the form, also after the backend confirmed the saving
 */
@Composable
fun EditProfileScreen(viewModel: ProfileViewModel, me: GetMeOutputBody, onBack: () -> Unit) {
    val state = viewModel.state
    var displayName by rememberSaveable { mutableStateOf(me.displayName.orEmpty()) }
    var bio by rememberSaveable { mutableStateOf(me.bio.orEmpty()) }
    var confirmDiscard by rememberSaveable { mutableStateOf(false) }
    val changed = displayName.trim() != me.displayName.orEmpty() || bio.trim() != me.bio.orEmpty()
    val back = { if (changed) confirmDiscard = true else onBack() }
    PlatformBackHandler(enabled = true, onBack = back)

    Column(
        Modifier.fillMaxSize().imePadding().verticalScroll(rememberScrollState()).padding(bottom = NavBarSpace),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        BackHeader(title = stringResource(Res.string.profile_edit), onBack = back)
        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            CardwiseTextField(
                value = displayName,
                // The backend takes the name on one line only; a pasted text may bring line breaks.
                onValueChange = { displayName = limited(it.lines().joinToString(" "), MaxDisplayNameLength) },
                label = stringResource(Res.string.profile_display_name),
                placeholder = stringResource(Res.string.profile_display_name_placeholder),
            )
            // The form changes the display name only; the username stays the one friends search for.
            Text(
                stringResource(Res.string.profile_username_hint, me.username.orEmpty()),
                style = CardwiseTheme.typography.caption,
                color = CardwiseTheme.colors.muted,
            )
        }
        CardwiseTextArea(
            value = bio,
            onValueChange = { bio = limited(it, MaxBioLength) },
            label = stringResource(Res.string.profile_bio),
            maxLength = MaxBioLength,
            placeholder = stringResource(Res.string.profile_bio_placeholder),
        )
        if (state.saveFailed) {
            Text(
                stringResource(Res.string.profile_save_failed),
                style = CardwiseTheme.typography.label,
                color = CardwiseTheme.colors.danger,
            )
        }
        CardwiseButton(
            text = stringResource(if (state.isSaving) Res.string.auth_busy else Res.string.profile_save),
            onClick = { viewModel.save(displayName, bio, onBack) },
            enabled = changed && !state.isSaving,
            modifier = Modifier.fillMaxWidth(),
        )
    }

    if (confirmDiscard) {
        ConfirmSheet(
            title = stringResource(Res.string.profile_discard_title),
            message = stringResource(Res.string.profile_discard_message),
            confirmText = stringResource(Res.string.profile_discard_confirm),
            onConfirm = {
                confirmDiscard = false
                onBack()
            },
            onDismiss = { confirmDiscard = false },
        )
    }
}
