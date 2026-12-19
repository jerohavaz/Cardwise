package cardwise.scan

import androidx.compose.ui.graphics.Canvas
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Paint
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntRect
import androidx.compose.ui.unit.IntSize
import kotlin.math.max
import kotlin.math.roundToInt

/**
 * The part of a photo inside the card frame. The photo fills the viewfinder like ContentScale.Crop
 * (centered, scaled to cover), and the frame sits in the middle of the viewfinder.
 */
internal fun frameRect(photo: IntSize, viewfinder: IntSize, frame: IntSize): IntRect {
    val scale = max(viewfinder.width.toFloat() / photo.width, viewfinder.height.toFloat() / photo.height)
    val width = (frame.width / scale).roundToInt().coerceIn(1, photo.width)
    val height = (frame.height / scale).roundToInt().coerceIn(1, photo.height)
    val left = (photo.width - width) / 2
    val top = (photo.height - height) / 2
    return IntRect(left, top, left + width, top + height)
}

/** Copy of the photo inside the card frame, so recognition sees only the card. */
internal fun ImageBitmap.cropToFrame(viewfinder: IntSize, frame: IntSize): ImageBitmap {
    val rect = frameRect(IntSize(width, height), viewfinder, frame)
    val cropped = ImageBitmap(rect.width, rect.height)
    Canvas(cropped).drawImageRect(
        image = this,
        srcOffset = IntOffset(rect.left, rect.top),
        srcSize = rect.size,
        dstOffset = IntOffset.Zero,
        dstSize = rect.size,
        paint = Paint(),
    )
    return cropped
}
