package cardwise

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewmodel.compose.viewModel
import cardwise.auth.ApiAuthService
import cardwise.auth.AuthLoadingScreen
import cardwise.auth.AuthStep
import cardwise.auth.AuthViewModel
import cardwise.auth.CodeScreen
import cardwise.auth.EmailScreen
import cardwise.auth.TokenStore
import cardwise.auth.UsernameScreen
import cardwise.designsystem.components.ButtonVariant
import cardwise.designsystem.components.CardwiseButton
import cardwise.designsystem.theme.CardwiseTheme
import cardwise.shared.generated.resources.Res
import cardwise.shared.generated.resources.action_logout
import cardwise.shared.generated.resources.home_placeholder
import cardwise.shared.generated.resources.home_signed_in_as
import org.jetbrains.compose.resources.stringResource

/**
 * Entry point of the app.
 *
 * @param store keeps the session tokens; each platform passes its own.
 */
@Composable
fun App(store: TokenStore) {
    CardwiseTheme {
        val auth = viewModel { AuthViewModel(ApiAuthService(ApiBaseUrl, store)) }
        val state = auth.state
        AnimatedContent(
            targetState = state.step,
            // The old screen fades out before the new one fades in, so the two never overlap.
            transitionSpec = { fadeIn(tween(200, delayMillis = 100)) togetherWith fadeOut(tween(100)) },
        ) { step ->
            when (step) {
                AuthStep.Loading -> AuthLoadingScreen()
                AuthStep.Email -> EmailScreen(state, auth::onEmailChange, auth::submitEmail)
                AuthStep.Code -> CodeScreen(state, auth::onCodeChange, auth::submitCode, auth::resendCode, auth::changeEmail)
                AuthStep.Username -> UsernameScreen(state, auth::onUsernameChange, auth::submitUsername)
                AuthStep.SignedIn -> HomePlaceholder(state.signedInAs.orEmpty(), onLogout = auth::logout)
            }
        }
    }
}

/** Stand-in for the home screen until the main tabs exist. */
@Composable
private fun HomePlaceholder(username: String, onLogout: () -> Unit) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(CardwiseTheme.colors.screen)
            .safeDrawingPadding()
            .padding(20.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp, Alignment.CenterVertically),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text(
            stringResource(Res.string.home_signed_in_as, username),
            style = CardwiseTheme.typography.title,
            color = CardwiseTheme.colors.text,
        )
        Text(
            stringResource(Res.string.home_placeholder),
            style = CardwiseTheme.typography.body,
            color = CardwiseTheme.colors.muted,
            textAlign = TextAlign.Center,
        )
        CardwiseButton(
            text = stringResource(Res.string.action_logout),
            onClick = onLogout,
            variant = ButtonVariant.Danger,
            modifier = Modifier.fillMaxWidth(),
        )
    }
}
