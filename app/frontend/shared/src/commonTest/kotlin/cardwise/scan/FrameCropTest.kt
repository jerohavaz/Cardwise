package cardwise.scan

import androidx.compose.ui.unit.IntRect
import androidx.compose.ui.unit.IntSize
import kotlin.test.Test
import kotlin.test.assertEquals

class FrameCropTest {
    @Test
    fun portraitPhotoIsScaledToCoverTheViewfinder() {
        // 3000x4000 photo in a 1000x1200 viewfinder: scaled by 1/3 to 1000x1333, top and bottom cut off.
        val rect = frameRect(IntSize(3000, 4000), viewfinder = IntSize(1000, 1200), frame = IntSize(500, 700))
        assertEquals(IntRect(750, 950, 2250, 3050), rect)
    }

    @Test
    fun wideViewfinderCutsTopAndBottom() {
        // 4000x3000 photo in a 1000x500 viewfinder: scaled by 1/4 to 1000x750.
        val rect = frameRect(IntSize(4000, 3000), viewfinder = IntSize(1000, 500), frame = IntSize(200, 280))
        assertEquals(IntRect(1600, 940, 2400, 2060), rect)
    }

    @Test
    fun frameLargerThanThePhotoIsClamped() {
        val rect = frameRect(IntSize(100, 100), viewfinder = IntSize(100, 100), frame = IntSize(300, 300))
        assertEquals(IntRect(0, 0, 100, 100), rect)
    }
}
