package cardwise.scan.recognition

import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.toComposeImageBitmap
import kotlin.math.abs
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlin.time.measureTimedValue
import kotlinx.coroutines.runBlocking
import org.jetbrains.skia.Color
import org.jetbrains.skia.Font
import org.jetbrains.skia.FontMgr
import org.jetbrains.skia.FontStyle
import org.jetbrains.skia.Paint
import org.jetbrains.skia.Surface

/**
 * Runs Core ML and Vision in the simulator. Vision finds no text in the simulator (it does on
 * devices and on macOS), so the text recognition is checked in the app on an iPhone.
 */
class IosScannerTest {
    private val platform = IosScannerPlatform()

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
            println("open encoder: $openTime, encode: $encodeTime")

            assertEquals(384, embedding.size)
            assertEquals(1.0, embedding.sumOf { it.toDouble() * it }, 1e-4)
            // Top hits of the Python golden embedding against the reference embeddings.
            val expected = listOf("sv06-211" to 0.4579204, "sv08.5-165" to 0.4481969, "sv06-215" to 0.4437174)
            val hits = CardRecognizer.load().visualIndex.search(embedding, k = 3)
            assertEquals(expected.map { it.first }, hits.map { it.cardId })
            for ((hit, reference) in hits.zip(expected)) {
                assertTrue(abs(hit.score - reference.second) < 1e-4, "${hit.cardId}: ${hit.score}")
            }
        }
    }

    @Test
    fun scannerRunsTheEncoderAndTextRecognition() = runBlocking {
        CardScanner.open(platform).use { scanner ->
            val result = scanner.scan(cardImage())
            println("scan: ${result.milliseconds} ms, ocr: ${result.ocr}, top: ${result.suggestions.map { it.cardId }}")
            assertNull(result.imageError)
            assertNull(result.textError)
            assertEquals(5, result.suggestions.size)
        }
    }

    /** A plain card-sized image with a name at the top and a collector number at the bottom. */
    private fun cardImage(): ImageBitmap {
        val surface = Surface.makeRasterN32Premul(630, 880)
        val canvas = surface.canvas
        canvas.clear(Color.WHITE)
        val typeface = FontMgr.default.matchFamilyStyle("Helvetica", FontStyle.BOLD)
        val paint = Paint().apply { color = Color.BLACK; isAntiAlias = true }
        canvas.drawString("Glurak", 60f, 95f, Font(typeface, 52f), paint)
        canvas.drawString("4/102", 60f, 830f, Font(typeface, 30f), paint)
        return surface.makeImageSnapshot().toComposeImageBitmap()
    }
}
