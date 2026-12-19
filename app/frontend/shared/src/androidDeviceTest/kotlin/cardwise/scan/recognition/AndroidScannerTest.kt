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
import kotlin.math.abs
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
    fun encoderMatchesThePythonGoldenVector() = runBlocking {
        val (encoder, openTime) = measureTimedValue { platform.openEncoder() }
        encoder.use {
            // Same synthetic image as cardscan/deploy.py uses for the bundle's golden vectors.
            val width = 200
            val height = 280
            val pixels = IntArray(width * height) { i ->
                val x = i % width
                val y = i / width
                ((x * 3 + y) % 256 shl 16) or ((x + y * 2) % 256 shl 8) or ((x * 2 + y * 3) % 256)
            }
            val input = ImagePreprocessing.encoderInput(pixels, width, height)
            encoder.encode(input)
            val (embedding, encodeTime) = measureTimedValue { encoder.encode(input) }
            Log.i("CardScanner", "open encoder: $openTime, encode: $encodeTime")

            assertEquals(384, embedding.size)
            assertEquals(1.0, embedding.sumOf { it.toDouble() * it }, 1e-4)
            // Top hits of the Python golden embedding against the reference embeddings.
            val expected = listOf("sv06-211" to 0.4579204, "sv08.5-165" to 0.4481969, "sv06-215" to 0.4437174)
            val hits = CardRecognizer.load().visualIndex.search(embedding, k = 3)
            assertEquals(expected.map { it.first }, hits.map { it.cardId })
            for ((hit, reference) in hits.zip(expected)) {
                assertTrue("${hit.cardId}: ${hit.score}", abs(hit.score - reference.second) < 1e-4)
            }
        }
    }

    @Test
    fun textRecognitionFindsNameAndNumber() = runBlocking {
        val (lines, time) = measureTimedValue { platform.readText(cardImage().asImageBitmap()) }
        Log.i("CardScanner", "read text: $time, lines: $lines")
        val ocr = extractFields(lines)
        assertEquals("Glurak", ocr.name)
        assertEquals("4/102", ocr.number)
    }

    @Test
    fun scannerSuggestsTheCardFromItsText() = runBlocking {
        CardScanner.open(platform).use { scanner ->
            val result = scanner.scan(cardImage().asImageBitmap())
            Log.i("CardScanner", "scan: ${result.milliseconds} ms, ocr: ${result.ocr}, top: ${result.suggestions.map { it.cardId }}")
            assertEquals(null, result.imageError)
            assertEquals(null, result.textError)
            assertTrue(result.suggestions.map { it.cardId }.toString(), "base1-4" in result.suggestions.map { it.cardId })
        }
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
