package cardwise.scan

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.ImageBitmap

/** Why the camera preview cannot be shown. */
enum class CameraError {
    /** The user did not allow camera access. */
    Denied,

    /** The device has no camera, e.g. the iOS simulator. */
    Unavailable,
}

/**
 * Live camera preview. Asks for the camera permission first.
 *
 * @param onReady gets the function that takes a still photo, once the preview runs.
 *   The photo stays in memory only; it is never saved or uploaded.
 * @param onError called if the preview cannot be shown
 */
@Composable
expect fun CameraPreview(
    onReady: (takePhoto: suspend () -> ImageBitmap) -> Unit,
    onError: (CameraError) -> Unit,
    modifier: Modifier = Modifier,
)
