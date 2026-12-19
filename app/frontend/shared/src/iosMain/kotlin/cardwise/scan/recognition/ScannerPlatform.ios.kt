package cardwise.scan.recognition

import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.graphics.ImageBitmap

@Composable
actual fun rememberScannerPlatform(): ScannerPlatform = remember { IosScannerPlatform() }

// ONNX Runtime and Vision follow in the iOS step of #35.
internal class IosScannerPlatform : ScannerPlatform {
    override suspend fun openEncoder(): CardEncoder =
        throw UnsupportedOperationException("Card recognition is not available on iOS yet")

    override suspend fun readText(image: ImageBitmap): List<OcrLine> = emptyList()
}
