package cardwise.auth

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.autofill.ContentType
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import cardwise.designsystem.components.BackHeader
import cardwise.designsystem.components.ButtonVariant
import cardwise.designsystem.components.CardwiseButton
import cardwise.designsystem.components.CardwiseTextField
import cardwise.designsystem.components.InfoBanner
import cardwise.designsystem.icons.CardwiseIcon
import cardwise.designsystem.icons.IconImage
import cardwise.designsystem.theme.CardwiseTheme
import cardwise.shared.generated.resources.*
import org.jetbrains.compose.resources.StringResource
import org.jetbrains.compose.resources.stringResource

/** Shown while the app checks on start whether someone is signed in. */
@Composable
fun AuthLoadingScreen() {
    Box(
        Modifier.fillMaxSize().background(CardwiseTheme.colors.screen),
        contentAlignment = Alignment.Center,
    ) {
        CircularProgressIndicator(color = CardwiseTheme.colors.blue)
    }
}

/** Step 1: enter the email address and request a code. Sign-in and sign-up are the same. */
@Composable
fun EmailScreen(
    state: AuthUiState,
    onEmailChange: (String) -> Unit,
    onSubmit: () -> Unit,
) = AuthLayout {
    AuthHead(
        title = stringResource(Res.string.auth_email_title),
        subtitle = stringResource(Res.string.auth_email_subtitle),
    )
    EmailField(
        value = state.email,
        onValueChange = onEmailChange,
        label = stringResource(Res.string.auth_email_label),
        isError = state.error == AuthError.InvalidEmail,
        onDone = onSubmit,
    )
    ErrorText(state.error)
    SubmitButton(Res.string.auth_email_submit, busy = state.isBusy, enabled = state.canSubmitEmail, onClick = onSubmit)
    InfoBanner(stringResource(if (state.emailChanged) Res.string.auth_email_changed else Res.string.auth_email_hint))
}

/** Field for an email address. */
@Composable
internal fun EmailField(value: String, onValueChange: (String) -> Unit, label: String, isError: Boolean, onDone: () -> Unit) {
    CardwiseTextField(
        value = value,
        onValueChange = onValueChange,
        label = label,
        placeholder = stringResource(Res.string.auth_email_placeholder),
        // Autocorrect off, so the keyboard suggests email addresses instead of ordinary words.
        keyboardOptions = KeyboardOptions(
            autoCorrectEnabled = false,
            keyboardType = KeyboardType.Email,
            imeAction = ImeAction.Done,
        ),
        isError = isError,
        contentType = ContentType.EmailAddress,
        onDone = onDone,
    )
}

/** Step 2: enter the 6-digit code and confirm it. */
@Composable
fun CodeScreen(
    state: AuthUiState,
    onCodeChange: (String) -> Unit,
    onSubmit: () -> Unit,
    onResend: () -> Unit,
    onBack: () -> Unit,
) = AuthLayout {
    BackHeader(title = stringResource(Res.string.auth_code_title), onBack = onBack)
    Text(
        text = stringResource(Res.string.auth_code_subtitle, state.email.trim()),
        style = CardwiseTheme.typography.body,
        color = CardwiseTheme.colors.muted,
    )
    CodeForm(
        code = state.code,
        onCodeChange = onCodeChange,
        error = state.error,
        busy = state.isBusy,
        canSubmit = state.canSubmitCode,
        onSubmit = onSubmit,
        resendText = resendText(state.resendSeconds),
        canResend = state.canResendCode,
        onResend = onResend,
    )
}

/** The field for a 6-digit code with its error, the button that confirms it and the one that asks for a new code. */
@Composable
internal fun CodeForm(
    code: String,
    onCodeChange: (String) -> Unit,
    error: AuthError?,
    busy: Boolean,
    canSubmit: Boolean,
    onSubmit: () -> Unit,
    resendText: String,
    canResend: Boolean,
    onResend: () -> Unit,
) {
    CardwiseTextField(
        value = code,
        onValueChange = onCodeChange,
        label = stringResource(Res.string.auth_code_label),
        placeholder = stringResource(Res.string.auth_code_placeholder),
        modifier = Modifier.focusOnStart(),
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number, imeAction = ImeAction.Done),
        isError = error == AuthError.WrongCode,
        onDone = onSubmit,
    )
    ErrorText(error)
    SubmitButton(Res.string.auth_code_submit, busy = busy, enabled = canSubmit, onClick = onSubmit)
    CardwiseButton(text = resendText, onClick = onResend, variant = ButtonVariant.Soft, enabled = canResend, modifier = Modifier.fillMaxWidth())
}

/** "Send the code again", with the seconds to wait while it is not possible yet. */
@Composable
internal fun resendText(seconds: Int): String =
    if (seconds > 0) stringResource(Res.string.auth_code_resend_in, seconds) else stringResource(Res.string.auth_code_resend)

/** Step 3 (only for new accounts): choose a username. */
@Composable
fun UsernameScreen(
    state: AuthUiState,
    onUsernameChange: (String) -> Unit,
    onSubmit: () -> Unit,
) = AuthLayout {
    AuthHead(
        title = stringResource(Res.string.auth_username_title),
        subtitle = stringResource(Res.string.auth_username_subtitle),
    )
    CardwiseTextField(
        value = state.username,
        onValueChange = onUsernameChange,
        label = stringResource(Res.string.auth_username_label),
        placeholder = stringResource(Res.string.auth_username_placeholder),
        modifier = Modifier.focusOnStart(),
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Ascii, imeAction = ImeAction.Done),
        isError = state.error == AuthError.UsernameTaken || state.error == AuthError.InvalidUsername,
        onDone = onSubmit,
    )
    Text(
        text = stringResource(Res.string.auth_username_hint),
        style = CardwiseTheme.typography.caption,
        color = CardwiseTheme.colors.muted,
    )
    ErrorText(state.error)
    SubmitButton(Res.string.auth_username_submit, busy = state.isBusy, enabled = state.canSubmitUsername, onClick = onSubmit)
}

/** Puts the cursor into the field when the screen appears, so the keyboard stays open from step to step. */
@Composable
private fun Modifier.focusOnStart(): Modifier {
    val requester = remember { FocusRequester() }
    LaunchedEffect(Unit) { requester.requestFocus() }
    return focusRequester(requester)
}

@Composable
private fun AuthLayout(content: @Composable ColumnScope.() -> Unit) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(CardwiseTheme.colors.screen)
            .safeDrawingPadding()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 20.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
        content = content,
    )
}

/** Logo, title and subtitle, centered. */
@Composable
private fun AuthHead(title: String, subtitle: String) {
    val colors = CardwiseTheme.colors
    Column(
        modifier = Modifier.fillMaxWidth().padding(top = 56.dp, bottom = 16.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Box(
            modifier = Modifier
                .padding(bottom = 11.dp)
                .size(66.dp)
                .background(Brush.linearGradient(listOf(colors.blue, colors.blue.copy(alpha = 0.55f))), RoundedCornerShape(20.dp)),
            contentAlignment = Alignment.Center,
        ) {
            IconImage(CardwiseIcon.Layers, tint = Color.White, size = 34.dp)
        }
        Text(title, style = CardwiseTheme.typography.display, color = colors.text, textAlign = TextAlign.Center)
        Text(subtitle, style = CardwiseTheme.typography.bodySmall, color = colors.muted, textAlign = TextAlign.Center)
    }
}

@Composable
private fun SubmitButton(text: StringResource, busy: Boolean, enabled: Boolean, onClick: () -> Unit) {
    CardwiseButton(
        text = stringResource(if (busy) Res.string.auth_busy else text),
        onClick = onClick,
        enabled = enabled,
        modifier = Modifier.fillMaxWidth(),
    )
}

@Composable
internal fun ErrorText(error: AuthError?) {
    if (error == null) return
    Text(
        text = stringResource(error.message),
        style = CardwiseTheme.typography.label,
        color = CardwiseTheme.colors.danger,
    )
}

private val AuthError.message: StringResource
    get() = when (this) {
        AuthError.InvalidEmail -> Res.string.auth_error_invalid_email
        AuthError.WrongCode -> Res.string.auth_error_wrong_code
        AuthError.TooManyRequests -> Res.string.auth_error_too_many_requests
        AuthError.UsernameTaken -> Res.string.auth_error_username_taken
        AuthError.InvalidUsername -> Res.string.auth_error_invalid_username
        AuthError.EmailChangeRefused -> Res.string.auth_error_email_change_refused
        AuthError.Network -> Res.string.auth_error_network
        AuthError.Unknown -> Res.string.auth_error_unknown
    }

@Preview
@Composable
private fun EmailScreenPreview() = CardwiseTheme {
    EmailScreen(AuthUiState(step = AuthStep.Email, email = "alex@cardwise.app"), onEmailChange = {}, onSubmit = {})
}

@Preview
@Composable
private fun CodeScreenPreview() = CardwiseTheme {
    CodeScreen(
        AuthUiState(step = AuthStep.Code, email = "alex@cardwise.app", code = "123455", error = AuthError.WrongCode, resendSeconds = 42),
        onCodeChange = {}, onSubmit = {}, onResend = {}, onBack = {},
    )
}

@Preview
@Composable
private fun UsernameScreenPreview() = CardwiseTheme {
    UsernameScreen(
        AuthUiState(step = AuthStep.Username, username = "taken", error = AuthError.UsernameTaken),
        onUsernameChange = {}, onSubmit = {},
    )
}
