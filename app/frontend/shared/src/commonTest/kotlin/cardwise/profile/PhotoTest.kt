package cardwise.profile

import androidx.compose.ui.unit.IntRect
import androidx.compose.ui.unit.IntSize
import kotlin.test.Test
import kotlin.test.assertEquals

class PhotoTest {

    @Test
    fun aWidePictureLosesItsSides() = assertEquals(IntRect(500, 0, 3500, 3000), squareRect(IntSize(4000, 3000)))

    @Test
    fun aTallPictureLosesTopAndBottom() = assertEquals(IntRect(0, 500, 3000, 3500), squareRect(IntSize(3000, 4000)))

    @Test
    fun aSquarePictureStaysWhole() = assertEquals(IntRect(0, 0, 512, 512), squareRect(IntSize(512, 512)))
}
