package cardwise.profile

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import cardwise.auth.AuthError
import cardwise.auth.AuthException
import cardwise.auth.AuthService
import cardwise.auth.CodeLength
import cardwise.auth.EmailChange
import cardwise.auth.isValidEmail
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

enum class EmailChangeStep { NewEmail, CurrentCode, NewCode }

data class EmailChangeUiState(
    val step: EmailChangeStep = EmailChangeStep.NewEmail,
    val newEmail: String = "",
    val code: String = "",
    /** A request is running; buttons are disabled. */
    val isBusy: Boolean = false,
    val error: AuthError? = null,
    /** Seconds until a code can be sent again. */
    val resendSeconds: Int = 0,
) {
    val canSend get() = !isBusy && resendSeconds == 0

    /** The new address must look like one and differ from the [current] one. */
    fun canSubmitEmail(current: String) = canSend && isValidEmail(newEmail) && !newEmail.trim().equals(current, ignoreCase = true)

    val canSubmitCode get() = !isBusy && code.length == CodeLength
}

/**
 * Changes the email address: new address → code sent to the current address → code sent to the new address.
 */
class EmailChangeViewModel(private val service: AuthService) : ViewModel() {

    var state by mutableStateOf(EmailChangeUiState())
        private set

    private var change: EmailChange? = null
    private var countdown: Job? = null

    /** Forgets a change begun earlier, so the page opens with the first step. */
    fun reset() {
        countdown?.cancel()
        change = null
        state = EmailChangeUiState()
    }

    fun onEmailChange(value: String) {
        state = state.copy(newEmail = value, error = null)
    }

    fun onCodeChange(value: String) {
        state = state.copy(code = value.filter { it.isDigit() }.take(CodeLength), error = null)
    }

    /** Starts the change: a code goes to the current address. Starting again replaces the change before. */
    fun start() {
        if (!state.canSend) return
        request {
            val started = service.requestEmailChange(state.newEmail.trim())
            change = started
            startCountdown(started.resendAfterSeconds)
            state = state.copy(step = EmailChangeStep.CurrentCode, code = "")
        }
    }

    /**
     * Confirms the code of the open step.
     * [onChanged] runs with the new address once it is the user's; all their sessions have ended then.
     */
    fun submitCode(onChanged: (String) -> Unit) {
        val running = change ?: return
        if (!state.canSubmitCode) return
        request {
            if (state.step == EmailChangeStep.CurrentCode) {
                val next = service.authorizeEmailChange(running, state.code)
                change = next
                startCountdown(next.resendAfterSeconds)
                state = state.copy(step = EmailChangeStep.NewCode, code = "")
            } else {
                service.confirmEmailChange(running, state.code)
                onChanged(state.newEmail.trim())
            }
        }
    }

    /** Sends the code of the open step again; the code before does not count any more. */
    fun resend() {
        val running = change
        // A new code for the current address is a new start of the change.
        if (state.step != EmailChangeStep.NewCode || running == null) return start()
        if (!state.canSend) return
        request {
            val next = service.resendEmailChange(running)
            change = next
            startCountdown(next.resendAfterSeconds)
            state = state.copy(code = "")
        }
    }

    /** Back from a code step to the address. */
    fun changeEmail() {
        state = state.copy(step = EmailChangeStep.NewEmail, code = "", error = null)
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
                state = state.copy(error = (e as? AuthException)?.error ?: AuthError.Unknown)
            } finally {
                state = state.copy(isBusy = false)
            }
        }
    }
}
