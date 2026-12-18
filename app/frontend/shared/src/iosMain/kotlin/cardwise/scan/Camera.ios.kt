package cardwise.scan

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.ImageBitmap

// Placeholder until the iOS camera (AVFoundation) is added; until then the scanner shows "camera not available".
// That change also needs NSCameraUsageDescription in iosApp/iosApp/Info.plist.

@Composable
actual fun CameraPreview(
    onReady: (takePhoto: suspend () -> ImageBitmap) -> Unit,
    onError: (CameraError) -> Unit,
    modifier: Modifier,
) {
    LaunchedEffect(Unit) { onError(CameraError.Unavailable) }
}
