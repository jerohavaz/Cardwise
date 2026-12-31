package cardwise.profile

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Color
import android.media.ExifInterface
import androidx.compose.ui.graphics.asImageBitmap
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue
import org.junit.runner.RunWith

/** Checks on a device how a chosen picture is read, cut square and turned into the file for the upload. */
@RunWith(AndroidJUnit4::class)
class AndroidPhotoTest {

    /** A JPEG file that is blue with a red left quarter, as a phone stores it when it was held turned by [orientation]. */
    private fun photo(width: Int, height: Int, orientation: Int = ExifInterface.ORIENTATION_NORMAL): ByteArray {
        val bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        bitmap.eraseColor(Color.BLUE)
        for (x in 0 until width / 4) for (y in 0 until height) bitmap.setPixel(x, y, Color.RED)
        val file = File.createTempFile("photo", ".jpg", InstrumentationRegistry.getInstrumentation().targetContext.cacheDir)
        try {
            file.outputStream().use { bitmap.compress(Bitmap.CompressFormat.JPEG, 95, it) }
            ExifInterface(file.path).apply {
                setAttribute(ExifInterface.TAG_ORIENTATION, orientation.toString())
                saveAttributes()
            }
            return file.readBytes()
        } finally {
            file.delete()
        }
    }

    private fun Bitmap.isRedAt(x: Int, y: Int) = Color.red(getPixel(x, y)) > 200 && Color.blue(getPixel(x, y)) < 60

    @Test
    fun anUprightPictureKeepsItsSides() {
        val picture = assertNotNull(decodePicture(photo(800, 600)))
        assertEquals(800 to 600, picture.width to picture.height)
        assertTrue(picture.isRedAt(50, 300))
    }

    @Test
    fun aTurnedPictureIsSetUpright() {
        // The camera was held upright: the file lies on its side and says "turn me by 90 degrees".
        val picture = assertNotNull(decodePicture(photo(800, 600, ExifInterface.ORIENTATION_ROTATE_90)))
        assertEquals(600 to 800, picture.width to picture.height)
        // What was the left quarter is now the top quarter.
        assertTrue(picture.isRedAt(300, 50))
        assertTrue(!picture.isRedAt(300, 700))
    }

    @Test
    fun aPictureUpsideDownIsTurnedAround() {
        val picture = assertNotNull(decodePicture(photo(800, 600, ExifInterface.ORIENTATION_ROTATE_180)))
        assertEquals(800 to 600, picture.width to picture.height)
        assertTrue(picture.isRedAt(750, 300))
    }

    @Test
    fun aLargePhotoIsReadSmallerButNotSmallerThanTheUpload() {
        val picture = assertNotNull(decodePicture(photo(2400, 1800)))
        assertEquals(1200 to 900, picture.width to picture.height)
    }

    @Test
    fun aFileThatIsNoPictureIsRefused() = assertNull(decodePicture("no picture".encodeToByteArray()))

    @Test
    fun theUploadIsASquareJpegOfTheMiddle() {
        val picture = assertNotNull(decodePicture(photo(1600, 800)))
        val jpeg = picture.asImageBitmap().squared().toJpeg()
        val upload = BitmapFactory.decodeByteArray(jpeg, 0, jpeg.size)
        assertEquals(PhotoSide to PhotoSide, upload.width to upload.height)
        // The red quarter on the left is outside the middle square.
        assertTrue(!upload.isRedAt(60, 256))
        assertEquals(0xFF.toByte(), jpeg[0])
        assertEquals(0xD8.toByte(), jpeg[1])
        assertTrue(jpeg.size < 2 * 1024 * 1024)
    }
}
