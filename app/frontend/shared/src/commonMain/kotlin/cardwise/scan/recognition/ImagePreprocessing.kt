package cardwise.scan.recognition

import androidx.compose.ui.graphics.Canvas
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Paint
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.IntOffset

/** Platform-backed Compose resampling, followed by the exported RGB/NCHW normalization. */
internal fun encoderInput(photo: ImageBitmap, spec: PreprocessSpec): FloatArray {
    val size = spec.size
    val scaled = ImageBitmap(size, size)
    Canvas(scaled).drawImageRect(
        image = photo,
        srcOffset = IntOffset.Zero,
        dstOffset = IntOffset.Zero,
        srcSize = IntSize(photo.width, photo.height),
        dstSize = IntSize(size, size),
        paint = Paint().apply { filterQuality = FilterQuality.High },
    )
    val pixels = IntArray(size * size)
    scaled.readPixels(pixels)
    return normalizePixels(pixels, spec)
}

internal fun normalizePixels(pixels: IntArray, spec: PreprocessSpec): FloatArray {
    require(pixels.size == spec.size * spec.size)
    val plane = pixels.size
    return FloatArray(3 * plane) { index ->
        val channel = index / plane
        val pixel = pixels[index % plane]
        val value = ((pixel shr (16 - 8 * channel)) and 255) / 255f
        (value - spec.mean[channel]) / spec.std[channel]
    }
}
