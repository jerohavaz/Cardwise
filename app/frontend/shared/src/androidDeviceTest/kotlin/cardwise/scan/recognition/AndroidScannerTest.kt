package cardwise.scan.recognition

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Typeface
import android.util.Log
import androidx.compose.ui.graphics.asImageBitmap
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import kotlin.time.measureTimedValue
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

/** Runs ONNX Runtime and ML Kit on an emulator or device. Timings go to logcat (tag CardScanner). */
@RunWith(AndroidJUnit4::class)
class AndroidScannerTest {
    private val platform = AndroidScannerPlatform(InstrumentationRegistry.getInstrumentation().targetContext)

    @Test
    fun encoderMatchesBundleGoldenVector() = runBlocking {
        assertEncoderGolden(platform, .9999)
    }

    @Test
    fun textRecognitionFindsNameAndNumber() = runBlocking {
        val (lines, time) = measureTimedValue { platform.readText(cardImage().asImageBitmap()) }
        Log.i("CardScanner", "read text: $time, lines: $lines")
        val ocr = extractFields(lines)
        assertEquals("Glurak", ocr.name)
        assertEquals("4/102", ocr.number)
    }

    /** A plain card-sized image with a name at the top and a collector number at the bottom. */
    private fun cardImage(): Bitmap {
        val bitmap = Bitmap.createBitmap(630, 880, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        canvas.drawColor(Color.WHITE)
        val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.BLACK; typeface = Typeface.DEFAULT_BOLD }
        paint.textSize = 52f
        canvas.drawText("Glurak", 60f, 95f, paint)
        paint.textSize = 30f
        canvas.drawText("4/102", 60f, 830f, paint)
        return bitmap
    }
}
