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
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import cardwise.PlatformBackHandler
import cardwise.auth.AuthError
import cardwise.auth.CodeForm
import cardwise.auth.EmailField
import cardwise.auth.ErrorText
import cardwise.auth.resendText
import cardwise.designsystem.components.BackHeader
import cardwise.designsystem.components.CardwiseButton
import cardwise.designsystem.components.InfoBanner
import cardwise.designsystem.components.NavBarSpace
import cardwise.designsystem.theme.CardwiseTheme
import cardwise.shared.generated.resources.Res
import cardwise.shared.generated.resources.auth_busy
import cardwise.shared.generated.resources.auth_code_resend_in
import cardwise.shared.generated.resources.auth_email_submit
import cardwise.shared.generated.resources.profile_email_current_code
import cardwise.shared.generated.resources.profile_email_hint
import cardwise.shared.generated.resources.profile_email_new_code
import cardwise.shared.generated.resources.profile_email_new_label
import cardwise.shared.generated.resources.profile_email_subtitle
import cardwise.shared.generated.resources.profile_email_title
import org.jetbrains.compose.resources.stringResource

/**
 * Changes the email address in three steps: the new address, the code sent to the current address
 * and the code sent to the new one.
 *
 * @param currentEmail the address the user has now
 * @param onChanged called with the new address once it is the user's; all their sessions have ended then
 */
@Composable
fun EmailChangeScreen(
    viewModel: EmailChangeViewModel,
    currentEmail: String,
    onBack: () -> Unit,
    onChanged: (String) -> Unit,
) {
    val state = viewModel.state
    // From a code the way back leads to the address first.
    val back = { if (state.step == EmailChangeStep.NewEmail) onBack() else viewModel.changeEmail() }
    val submitEmail = { if (state.canSubmitEmail(currentEmail)) viewModel.start() }
    val submitCode = { viewModel.submitCode(onChanged) }
    PlatformBackHandler(enabled = true, onBack = back)

    Column(
        Modifier.fillMaxSize().imePadding().verticalScroll(rememberScrollState()).padding(bottom = NavBarSpace),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        BackHeader(title = stringResource(Res.string.profile_email_title), onBack = back)
        when (state.step) {
            EmailChangeStep.NewEmail -> {
                Hint(stringResource(Res.string.profile_email_subtitle, currentEmail))
                EmailField(
                    value = state.newEmail,
                    onValueChange = viewModel::onEmailChange,
                    label = stringResource(Res.string.profile_email_new_label),
                    isError = state.error == AuthError.InvalidEmail,
                    onDone = submitEmail,
                )
                ErrorText(state.error)
                CardwiseButton(
                    text = when {
                        state.isBusy -> stringResource(Res.string.auth_busy)
                        // Set when the user came back from a code: the backend sends no new one before that.
                        state.resendSeconds > 0 -> stringResource(Res.string.auth_code_resend_in, state.resendSeconds)
                        else -> stringResource(Res.string.auth_email_submit)
                    },
                    onClick = submitEmail,
                    enabled = state.canSubmitEmail(currentEmail),
                    modifier = Modifier.fillMaxWidth(),
                )
                InfoBanner(stringResource(Res.string.profile_email_hint))
            }
            EmailChangeStep.CurrentCode -> {
                Hint(stringResource(Res.string.profile_email_current_code, currentEmail))
                CodeForm(
                    code = state.code,
                    onCodeChange = viewModel::onCodeChange,
                    error = state.error,
                    busy = state.isBusy,
                    canSubmit = state.canSubmitCode,
                    onSubmit = submitCode,
                    resendText = resendText(state.resendSeconds),
                    canResend = state.canSend,
                    onResend = viewModel::resend,
                )
            }
            EmailChangeStep.NewCode -> {
                Hint(stringResource(Res.string.profile_email_new_code, state.newEmail.trim()))
                CodeForm(
                    code = state.code,
                    onCodeChange = viewModel::onCodeChange,
                    error = state.error,
                    busy = state.isBusy,
                    canSubmit = state.canSubmitCode,
                    onSubmit = submitCode,
                    resendText = resendText(state.resendSeconds),
                    canResend = state.canSend,
                    onResend = viewModel::resend,
                )
            }
        }
    }
}

@Composable
private fun Hint(text: String) {
    Text(text, style = CardwiseTheme.typography.body, color = CardwiseTheme.colors.muted)
}
