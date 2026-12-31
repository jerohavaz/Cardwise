package cardwise.profile

import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Canvas
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Paint
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntRect
import androidx.compose.ui.unit.IntSize
import kotlin.math.min

/** Side of the profile picture the app uploads, in pixels. Small enough for the backend's limit of 2 MB. */
const val PhotoSide = 512

/** The largest square in the middle of a picture of [size]. */
internal fun squareRect(size: IntSize): IntRect {
    val side = min(size.width, size.height)
    val left = (size.width - side) / 2
    val top = (size.height - side) / 2
    return IntRect(left, top, left + side, top + side)
}

/** The middle of the picture as a square of [PhotoSide] pixels: what gets uploaded as the profile picture. */
fun ImageBitmap.squared(): ImageBitmap {
    val rect = squareRect(IntSize(width, height))
    val square = ImageBitmap(PhotoSide, PhotoSide)
    Canvas(square).drawImageRect(
        image = this,
        srcOffset = IntOffset(rect.left, rect.top),
        srcSize = rect.size,
        dstOffset = IntOffset.Zero,
        dstSize = IntSize(PhotoSide, PhotoSide),
        paint = Paint().apply { filterQuality = FilterQuality.Medium },
    )
    return square
}

/** The picture as a JPEG file. */
expect fun ImageBitmap.toJpeg(): ByteArray

/**
 * Lets the user choose a picture with the photo picker of the system, which needs no permission.
 *
 * @param onPicked gets the chosen picture, upright, or null if it cannot be read. Not called if the user chooses none.
 * @return opens the picker
 */
@Composable
expect fun rememberGalleryPicker(onPicked: (ImageBitmap?) -> Unit): () -> Unit
