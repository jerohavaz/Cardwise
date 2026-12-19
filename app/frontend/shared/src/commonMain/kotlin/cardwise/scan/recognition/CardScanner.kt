package cardwise.scan.recognition

import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.ImageBitmap
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withContext
import kotlin.time.TimeSource

/** The image encoder (ONNX model), run on the device. */
interface CardEncoder : AutoCloseable {
    /** Embedding [384] (L2-normalized) for the encoder input `pixel_values` [1, 3, 224, 224]. */
    fun encode(pixelValues: FloatArray): FloatArray
}

/** Device-specific parts of the scanner. */
interface ScannerPlatform {
    /** Loads the image encoder. Slow (the model has 90 MB), call it once. */
    suspend fun openEncoder(): CardEncoder

    /** Text lines with their positions relative to [image]. */
    suspend fun readText(image: ImageBitmap): List<OcrLine>
}

@Composable
expect fun rememberScannerPlatform(): ScannerPlatform

/** Suggestions for one photo, plus what was read, for display and debugging. */
data class ScanResult(
    val suggestions: List<Suggestion>,
    val ocr: OcrText,
    val milliseconds: Long,
    /** Set if the image encoder failed; the suggestions then come from the text only. */
    val imageError: Throwable? = null,
    /** Set if the text recognition failed; the suggestions then come from the image only. */
    val textError: Throwable? = null,
)

/**
 * The whole recognition for a photo of a card: image encoder and OCR on the device,
 * matching and scoring in shared code. The photo should show only the card.
 */
class CardScanner private constructor(
    val recognizer: CardRecognizer,
    private val encoder: CardEncoder,
    private val platform: ScannerPlatform,
) : AutoCloseable {
    suspend fun scan(photo: ImageBitmap): ScanResult = coroutineScope {
        val start = TimeSource.Monotonic.markNow()
        val embedding = async(Dispatchers.Default) {
            // The image and text are independent signals: one failing must not block the other.
            catching { encoder.encode(encoderInput(photo)) }
        }
        val lines = catching { platform.readText(photo) }
        val ocr = extractFields(lines.getOrNull().orEmpty())
        val vector = embedding.await()
        val suggestions = withContext(Dispatchers.Default) { recognizer.suggest(vector.getOrNull(), ocr) }
        ScanResult(
            suggestions = suggestions,
            ocr = ocr,
            milliseconds = start.elapsedNow().inWholeMilliseconds,
            imageError = vector.exceptionOrNull(),
            textError = lines.exceptionOrNull(),
        )
    }

    override fun close() = encoder.close()

    companion object {
        /** Loads the scanner data and the image encoder (a few seconds, the first time longer). */
        suspend fun open(platform: ScannerPlatform): CardScanner = coroutineScope {
            val recognizer = async { CardRecognizer.load() }
            val encoder = platform.openEncoder()
            try {
                CardScanner(recognizer.await(), encoder, platform)
            } catch (failure: Throwable) {
                encoder.close()
                throw failure
            }
        }

        /** Encoder input for a photo, read row by row so large photos fit in memory. */
        fun encoderInput(photo: ImageBitmap): FloatArray =
            ImagePreprocessing.encoderInput(photo.width, photo.height) { y, row ->
                photo.readPixels(row, startX = 0, startY = y, width = photo.width, height = 1)
            }
    }
}

/** Like runCatching, but keeps coroutine cancellation working. */
private inline fun <T> catching(block: () -> T): Result<T> = try {
    Result.success(block())
} catch (cancelled: CancellationException) {
    throw cancelled
} catch (failure: Exception) {
    Result.failure(failure)
}
