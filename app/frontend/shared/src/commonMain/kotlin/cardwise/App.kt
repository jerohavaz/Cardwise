package cardwise

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.lifecycle.viewmodel.compose.viewModel
import cardwise.api.Api
import cardwise.auth.ApiAuthService
import cardwise.auth.AuthLoadingScreen
import cardwise.auth.AuthStep
import cardwise.auth.AuthViewModel
import cardwise.auth.CodeScreen
import cardwise.auth.EmailScreen
import cardwise.auth.TokenStore
import cardwise.auth.UsernameScreen
import cardwise.designsystem.theme.CardwiseTheme

/**
 * Entry point of the app.
 *
 * @param store keeps the session tokens; each platform passes its own.
 */
@Composable
fun App(store: TokenStore) {
    CardwiseTheme {
        // One client for the whole app, so the tokens are refreshed in one place only.
        val api = remember { Api(ApiBaseUrl, store) }
        val service = remember { ApiAuthService(api, store) }
        val auth = viewModel { AuthViewModel(service) }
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
                AuthStep.SignedIn -> {
                    // Logout clears the state while this screen still fades out, so it keeps who was signed in.
                    val username = remember { state.signedInAs.orEmpty() }
                    MainScreen(
                        api = api,
                        authService = service,
                        username = username,
                        logoutFailed = state.logoutFailed,
                        onLogout = auth::logout,
                        onLogoutEverywhere = auth::logoutEverywhere,
                        onEmailChanged = auth::emailChanged,
                    )
                }
            }
        }
    }
}
