package cardwise.profile

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import cardwise.PlatformBackHandler
import cardwise.api.fileUrl
import cardwise.api.generated.models.GetMeOutputBody
import cardwise.designsystem.components.Avatar
import cardwise.designsystem.components.AvatarGradients
import cardwise.designsystem.components.BackHeader
import cardwise.designsystem.components.BottomSheet
import cardwise.designsystem.components.ButtonVariant
import cardwise.designsystem.components.CardwiseButton
import cardwise.designsystem.components.ConfirmSheet
import cardwise.designsystem.components.EmptyState
import cardwise.designsystem.components.NavBarSpace
import cardwise.designsystem.components.Panel
import cardwise.designsystem.icons.CardwiseIcon
import cardwise.designsystem.theme.CardwiseTheme
import cardwise.scan.CameraError
import cardwise.scan.CameraPreview
import cardwise.shared.generated.resources.Res
import cardwise.shared.generated.resources.action_cancel
import cardwise.shared.generated.resources.collection_retry
import cardwise.shared.generated.resources.profile_photo_busy
import cardwise.shared.generated.resources.profile_photo_capture_failed
import cardwise.shared.generated.resources.profile_photo_change
import cardwise.shared.generated.resources.profile_photo_denied_message
import cardwise.shared.generated.resources.profile_photo_failed
import cardwise.shared.generated.resources.profile_photo_gallery
import cardwise.shared.generated.resources.profile_photo_remove
import cardwise.shared.generated.resources.profile_photo_remove_confirm
import cardwise.shared.generated.resources.profile_photo_remove_message
import cardwise.shared.generated.resources.profile_photo_remove_title
import cardwise.shared.generated.resources.profile_photo_take
import cardwise.shared.generated.resources.profile_photo_title
import cardwise.shared.generated.resources.profile_photo_unavailable_message
import cardwise.shared.generated.resources.profile_photo_unreadable
import cardwise.shared.generated.resources.scan_denied_title
import cardwise.shared.generated.resources.scan_unavailable_title
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import org.jetbrains.compose.resources.stringResource

/**
 * The profile picture in large, with the ways to change it: a picture from the gallery, a photo
 * taken now, or none, which shows the initials again.
 *
 * @param me the user as the backend has them
 */
@Composable
fun ProfilePhotoScreen(viewModel: ProfileViewModel, me: GetMeOutputBody, onBack: () -> Unit) {
    val state = viewModel.state
    val scope = rememberCoroutineScope()
    var camera by rememberSaveable { mutableStateOf(false) }
    var choosing by remember { mutableStateOf(false) }
    var confirmRemoval by remember { mutableStateOf(false) }
    // The chosen file is no picture the device can read.
    var unreadable by remember { mutableStateOf(false) }
    // The chosen picture is being cut to size; the upload follows right away.
    var preparing by remember { mutableStateOf(false) }
    val busy = preparing || state.isChangingPhoto

    // Cuts the picture to the square that gets uploaded and sends it.
    fun upload(picture: ImageBitmap?) {
        unreadable = picture == null
        if (picture == null) return
        preparing = true
        scope.launch {
            try {
                viewModel.uploadPhoto(withContext(Dispatchers.Default) { picture.squared().toJpeg() })
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                unreadable = true
            } finally {
                preparing = false
            }
        }
    }
    val openGallery = rememberGalleryPicker(::upload)
    PlatformBackHandler(enabled = true) { if (camera) camera = false else onBack() }

    if (camera) {
        PhotoCamera(
            onPhoto = {
                camera = false
                upload(it)
            },
            onBack = { camera = false },
        )
        return
    }

    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(bottom = NavBarSpace),
        verticalArrangement = Arrangement.spacedBy(9.dp),
    ) {
        BackHeader(title = stringResource(Res.string.profile_photo_title), onBack = onBack)
        Box(Modifier.fillMaxWidth().padding(vertical = 40.dp), contentAlignment = Alignment.Center) {
            Avatar(
                initials = me.shownName.take(2).uppercase(),
                size = PictureSize,
                gradient = AvatarGradients.Blue,
                imageUrl = me.avatarUrl?.let(::fileUrl),
            )
            if (busy) {
                Box(Modifier.size(PictureSize).clip(CircleShape).background(Color.Black.copy(alpha = 0.4f)), contentAlignment = Alignment.Center) {
                    CircularProgressIndicator(color = Color.White)
                }
            }
        }
        when {
            busy -> Notice(stringResource(Res.string.profile_photo_busy), CardwiseTheme.colors.muted)
            state.photoFailed -> {
                Notice(stringResource(Res.string.profile_photo_failed), CardwiseTheme.colors.danger)
                CardwiseButton(
                    text = stringResource(Res.string.collection_retry),
                    onClick = viewModel::retryPhoto,
                    variant = ButtonVariant.Soft,
                    modifier = Modifier.fillMaxWidth(),
                )
            }
            unreadable -> Notice(stringResource(Res.string.profile_photo_unreadable), CardwiseTheme.colors.danger)
        }
        CardwiseButton(
            text = stringResource(Res.string.profile_photo_change),
            onClick = { choosing = true },
            icon = CardwiseIcon.Camera,
            enabled = !busy,
            modifier = Modifier.fillMaxWidth(),
        )
        if (me.avatarUrl != null) {
            CardwiseButton(
                text = stringResource(Res.string.profile_photo_remove),
                onClick = { confirmRemoval = true },
                variant = ButtonVariant.Neutral,
                enabled = !busy,
                modifier = Modifier.fillMaxWidth(),
            )
        }
    }

    if (choosing) {
        BottomSheet(title = stringResource(Res.string.profile_photo_change), onDismiss = { choosing = false }) {
            CardwiseButton(
                text = stringResource(Res.string.profile_photo_gallery),
                onClick = {
                    choosing = false
                    openGallery()
                },
                modifier = Modifier.fillMaxWidth().padding(top = 18.dp),
            )
            CardwiseButton(
                text = stringResource(Res.string.profile_photo_take),
                onClick = {
                    choosing = false
                    unreadable = false
                    camera = true
                },
                variant = ButtonVariant.Soft,
                icon = CardwiseIcon.Camera,
                modifier = Modifier.fillMaxWidth().padding(top = 9.dp),
            )
        }
    }
    if (confirmRemoval) {
        ConfirmSheet(
            title = stringResource(Res.string.profile_photo_remove_title),
            message = stringResource(Res.string.profile_photo_remove_message),
            confirmText = stringResource(Res.string.profile_photo_remove_confirm),
            onConfirm = {
                confirmRemoval = false
                unreadable = false
                viewModel.removePhoto()
            },
            onDismiss = { confirmRemoval = false },
        )
    }
}

private val PictureSize = 240.dp

/** How long the camera may take for one photo before the app gives up. */
private const val CaptureTimeout = 10_000L

@Composable
private fun Notice(text: String, color: Color) {
    Text(text, style = CardwiseTheme.typography.label, color = color, textAlign = TextAlign.Center, modifier = Modifier.fillMaxWidth())
}

/** The camera with a square viewfinder, or why it cannot be used. */
@Composable
private fun PhotoCamera(onPhoto: (ImageBitmap) -> Unit, onBack: () -> Unit) {
    var takePhoto by remember { mutableStateOf<(suspend () -> ImageBitmap)?>(null) }
    var capturing by remember { mutableStateOf(false) }
    var failed by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<CameraError?>(null) }
    val scope = rememberCoroutineScope()

    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(bottom = NavBarSpace),
        verticalArrangement = Arrangement.spacedBy(9.dp),
    ) {
        BackHeader(title = stringResource(Res.string.profile_photo_take), onBack = onBack)
        when (val problem = error) {
            null -> {
                // Square like the uploaded picture, so the user sees what will be on it.
                Box(
                    Modifier
                        .padding(top = 12.dp, bottom = 9.dp)
                        .fillMaxWidth()
                        .aspectRatio(1f)
                        .clip(CardwiseTheme.shapes.hero)
                        .background(Color.Black),
                ) {
                    CameraPreview(onReady = { takePhoto = it }, onError = { error = it }, modifier = Modifier.fillMaxSize())
                }
                CardwiseButton(
                    text = stringResource(Res.string.profile_photo_take),
                    onClick = {
                        val take = takePhoto ?: return@CardwiseButton
                        capturing = true
                        failed = false
                        scope.launch {
                            val photo = try {
                                // A camera that never answers must not keep the button waiting forever.
                                withTimeoutOrNull(CaptureTimeout) { take() }
                            } catch (e: CancellationException) {
                                throw e
                            } catch (_: Exception) {
                                null
                            } finally {
                                capturing = false
                            }
                            if (photo == null) failed = true else onPhoto(photo)
                        }
                    },
                    icon = CardwiseIcon.Camera,
                    enabled = takePhoto != null && !capturing,
                    modifier = Modifier.fillMaxWidth(),
                )
                if (failed) Notice(stringResource(Res.string.profile_photo_capture_failed), CardwiseTheme.colors.danger)
            }
            else -> Panel(Modifier.padding(top = 12.dp, bottom = 9.dp)) {
                val denied = problem == CameraError.Denied
                EmptyState(
                    icon = CardwiseIcon.Camera,
                    title = stringResource(if (denied) Res.string.scan_denied_title else Res.string.scan_unavailable_title),
                    message = stringResource(
                        if (denied) Res.string.profile_photo_denied_message else Res.string.profile_photo_unavailable_message,
                    ),
                )
            }
        }
        CardwiseButton(
            text = stringResource(Res.string.action_cancel),
            onClick = onBack,
            variant = ButtonVariant.Neutral,
            modifier = Modifier.fillMaxWidth(),
        )
    }
}
