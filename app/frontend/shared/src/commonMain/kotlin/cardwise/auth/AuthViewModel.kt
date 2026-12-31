package cardwise.auth

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

enum class AuthStep { Loading, Email, Code, Username, SignedIn }

data class AuthUiState(
    val step: AuthStep = AuthStep.Loading,
    val email: String = "",
    val code: String = "",
    val username: String = "",
    /** A request is running; buttons are disabled. */
    val isBusy: Boolean = false,
    val error: AuthError? = null,
    /** Seconds until "resend code" is possible again. */
    val resendSeconds: Int = 0,
    val signedInAs: String? = null,
    /** Signing out on all devices did not work; the user is still signed in. */
    val logoutFailed: Boolean = false,
    /** The user changed their email address and signs in with the new one now. */
    val emailChanged: Boolean = false,
) {
    val canSubmitEmail get() = !isBusy && isValidEmail(email)
    val canSubmitCode get() = !isBusy && code.length == CodeLength
    val canResendCode get() = !isBusy && resendSeconds == 0
    val canSubmitUsername get() = !isBusy && isValidUsername(username)
}

/**
 * Sign-in flow: email → code → username (only if onboarding is required) → home.
 * On start it asks the backend who is signed in and jumps to the right step.
 */
class AuthViewModel(private val service: AuthService) : ViewModel() {

    var state by mutableStateOf(AuthUiState())
        private set

    private var challengeId: String? = null
    private var countdown: Job? = null

    init {
        viewModelScope.launch {
            try {
                routeTo(service.currentUser())
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                state = state.copy(step = AuthStep.Email, error = e.toAuthError())
            }
        }
    }

    fun onEmailChange(value: String) {
        state = state.copy(email = value, error = null)
    }

    fun submitEmail() {
        if (!state.canSubmitEmail) return
        request {
            sendCode()
            state = state.copy(step = AuthStep.Code)
        }
    }

    fun onCodeChange(value: String) {
        val code = value.filter { it.isDigit() }.take(CodeLength)
        state = state.copy(code = code, error = null)
    }

    fun submitCode() {
        val id = challengeId ?: return
        if (!state.canSubmitCode) return
        request {
            val needsUsername = service.verify(id, state.code)
            if (needsUsername) {
                state = state.copy(step = AuthStep.Username)
            } else {
                routeTo(service.currentUser())
            }
        }
    }

    fun resendCode() {
        if (!state.canResendCode) return
        request {
            sendCode()
            state = state.copy(code = "")
        }
    }

    /** Back from the code screen to change the email address. */
    fun changeEmail() {
        state = state.copy(step = AuthStep.Email, code = "", error = null)
    }

    fun onUsernameChange(value: String) {
        state = state.copy(username = value.trim(), error = null)
    }

    fun submitUsername() {
        if (!state.canSubmitUsername) return
        request {
            service.setUsername(state.username)
            state = state.copy(step = AuthStep.SignedIn, signedInAs = state.username)
        }
    }

    /** Signs out. Even if the backend call fails, the user ends up on the sign-in screen. */
    fun logout() {
        if (state.isBusy) return
        state = state.copy(isBusy = true)
        viewModelScope.launch {
            try {
                service.logout()
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                // The local tokens are cleared anyway.
            }
            showSignIn()
        }
    }

    /**
     * Signs out on all devices. Unlike [logout] it needs the backend's answer:
     * without it the other devices would stay signed in while the user thinks they are not.
     */
    fun logoutEverywhere() {
        if (state.isBusy) return
        state = state.copy(isBusy = true, logoutFailed = false)
        viewModelScope.launch {
            try {
                service.logoutAll()
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                state = state.copy(isBusy = false, logoutFailed = true)
                return@launch
            }
            showSignIn()
        }
    }

    /** Shows the sign-in again after the user changed their email address, which ended all their sessions. */
    fun emailChanged(newEmail: String) {
        showSignIn()
        state = state.copy(email = newEmail, emailChanged = true)
    }

    private fun showSignIn() {
        countdown?.cancel()
        challengeId = null
        state = AuthUiState(step = AuthStep.Email)
    }

    private suspend fun sendCode() {
        val challenge = service.requestCode(state.email.trim())
        challengeId = challenge.challengeId
        startCountdown(challenge.resendAfterSeconds)
    }

    private fun routeTo(user: AuthUser?) {
        state = when {
            user == null -> state.copy(step = AuthStep.Email)
            user.onboardingRequired -> state.copy(step = AuthStep.Username, email = user.email)
            else -> state.copy(step = AuthStep.SignedIn, signedInAs = user.username, email = user.email)
        }
    }

    private fun startCountdown(seconds: Int) {
        countdown?.cancel()
        state = state.copy(resendSeconds = seconds)
        countdown = viewModelScope.launch {
            while (state.resendSeconds > 0) {
                delay(1_000)
                state = state.copy(resendSeconds = state.resendSeconds - 1)
            }
        }
    }

    /** Runs a backend call: blocks the buttons while it runs and shows its error. */
    private fun request(action: suspend () -> Unit) {
        state = state.copy(isBusy = true, error = null)
        viewModelScope.launch {
            try {
                action()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                state = state.copy(error = e.toAuthError())
            } finally {
                state = state.copy(isBusy = false)
            }
        }
    }

    private fun Exception.toAuthError() = (this as? AuthException)?.error ?: AuthError.Unknown
}
