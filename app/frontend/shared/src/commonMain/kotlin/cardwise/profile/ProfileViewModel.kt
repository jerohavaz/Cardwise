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
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

data class ProfileUiState(
    /** The signed-in user; null until the first answer of the backend. */
    val me: GetMeOutputBody? = null,
    val loadFailed: Boolean = false,
    /** The changed profile is on its way to the backend. */
    val isSaving: Boolean = false,
    val saveFailed: Boolean = false,
    /** The backend has just confirmed the saving; the profile says so for a moment. */
    val saved: Boolean = false,
    /** A new profile picture is on its way to the backend, or the picture is being removed. */
    val isChangingPhoto: Boolean = false,
    val photoFailed: Boolean = false,
)

/** The longest display name and bio the backend takes. */
const val MaxDisplayNameLength = 40
const val MaxBioLength = 180

/** How long the profile says that it was saved. */
private const val SavedNoticeMillis = 3000L

/** Cuts [text] to [max] characters without splitting a character that needs two, like an emoji. */
fun limited(text: String, max: Int): String {
    val cut = text.take(max)
    return if (cut.lastOrNull()?.isHighSurrogate() == true) cut.dropLast(1) else cut
}

/** The name shown for the user: the display name, or the username if there is none. */
val GetMeOutputBody.shownName: String get() = displayName ?: username.orEmpty()

/** Loads the signed-in user for the profile tab and saves what they change about themselves. */
class ProfileViewModel(private val api: Api) : ViewModel() {
    var state by mutableStateOf(ProfileUiState())
        private set

    private var loading: Job? = null
    private var saving: Job? = null

    /** The last change of the profile picture, kept to try it again. */
    private var photoChange: (suspend () -> GetMeOutputBody)? = null

    /** Loads the profile. While a loaded one is on screen it stays there, also if loading again fails. */
    fun load() {
        loading?.cancel()
        state = state.copy(loadFailed = false, saveFailed = false, photoFailed = false)
        loading = viewModelScope.launch {
            try {
                state = state.copy(me = api.me())
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                if (state.me == null) state = state.copy(loadFailed = true)
            }
        }
    }

    /**
     * Saves the display name and the bio; an empty text removes it.
     * [onSaved] runs once the backend has confirmed it, not before.
     */
    fun save(displayName: String, bio: String, onSaved: () -> Unit) {
        if (state.isSaving) return
        // An answer to an older request must not replace what gets saved now.
        loading?.cancel()
        // The notice of an earlier saving ends here.
        saving?.cancel()
        state = state.copy(isSaving = true, saveFailed = false, saved = false)
        saving = viewModelScope.launch {
            try {
                state = state.copy(me = api.updateProfile(displayName.trim(), bio.trim()), isSaving = false, saved = true)
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                state = state.copy(isSaving = false, saveFailed = true)
                return@launch
            }
            onSaved()
            delay(SavedNoticeMillis)
            state = state.copy(saved = false)
        }
    }

    /** Uploads a JPEG file as the new profile picture. */
    fun uploadPhoto(jpeg: ByteArray) = changePhoto { api.uploadAvatar(jpeg) }

    /** Removes the profile picture, so the initials show again. */
    fun removePhoto() = changePhoto {
        api.removeAvatar()
        // The backend answers without the user.
        checkNotNull(state.me).copy(avatarUrl = null)
    }

    /** Tries the last change of the profile picture again after it failed. */
    fun retryPhoto() {
        photoChange?.let(::changePhoto)
    }

    private fun changePhoto(change: suspend () -> GetMeOutputBody) {
        if (state.isChangingPhoto) return
        photoChange = change
        // An answer to an older request must not bring the picture before back.
        loading?.cancel()
        state = state.copy(isChangingPhoto = true, photoFailed = false)
        viewModelScope.launch {
            try {
                val me = change()
                state = state.copy(me = me, isChangingPhoto = false)
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                state = state.copy(isChangingPhoto = false, photoFailed = true)
            }
        }
    }
}
