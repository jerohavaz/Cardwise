package cardwise.profile

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import cardwise.api.Api
import cardwise.api.generated.models.GetMeOutputBody
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

data class ProfileUiState(
    /** The signed-in user; null until the first answer of the backend. */
    val me: GetMeOutputBody? = null,
    val loadFailed: Boolean = false,
)

/** The name shown for the user: the display name, or the username if there is none. */
val GetMeOutputBody.shownName: String get() = displayName ?: username.orEmpty()

/** Loads the signed-in user for the profile tab. */
class ProfileViewModel(private val api: Api) : ViewModel() {
    var state by mutableStateOf(ProfileUiState())
        private set

    private var loading: Job? = null

    /** Loads the profile. While a loaded one is on screen it stays there, also if loading again fails. */
    fun load() {
        loading?.cancel()
        state = state.copy(loadFailed = false)
        loading = viewModelScope.launch {
            try {
                state = ProfileUiState(me = api.me())
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                if (state.me == null) state = state.copy(loadFailed = true)
            }
        }
    }
}
