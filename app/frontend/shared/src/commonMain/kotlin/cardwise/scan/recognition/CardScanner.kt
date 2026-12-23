package cardwise.scan.recognition

import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.ImageBitmap
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withContext
import kotlinx.coroutines.IO
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlin.time.TimeSource

/** The platform image encoder, run on the device. */
internal interface CardEncoder : AutoCloseable {
    /** L2-normalized embedding for the model input defined by preprocess.json. */
    fun encode(pixelValues: FloatArray): FloatArray
}

/** Device-specific parts of the scanner. */
internal interface ScannerPlatform {
    /** Loads the image encoder for the exported tensor contract. */
    suspend fun openEncoder(spec: PreprocessSpec): CardEncoder

    /** Text lines with their positions relative to [image]. */
    suspend fun readText(image: ImageBitmap): List<OcrLine>
}

@Composable
internal expect fun rememberScannerPlatform(): ScannerPlatform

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
internal class CardScanner private constructor(
    val recognizer: CardRecognizer,
    private val encoder: CardEncoder?,
    private val spec: PreprocessSpec,
    private val openError: Throwable?,
    private val platform: ScannerPlatform,
) {
    private val lock = Mutex()
    private var closed = false
    suspend fun scan(photo: ImageBitmap): ScanResult = lock.withLock {
        check(!closed)
        coroutineScope {
            val start = TimeSource.Monotonic.markNow()
            val embedding = async(Dispatchers.Default) {
                // The image and text are independent signals: one failing must not block the other.
                catching {
                    val model = encoder ?: throw checkNotNull(openError)
                    model.encode(encoderInput(photo, spec)).also {
                        require(it.size == spec.dimensions && it.all { value -> value.isFinite() })
                        require(it.any { value -> value != 0f })
                    }
                }
            }
            val lines = catching { platform.readText(photo) }
            val ocr = extractFields(lines.getOrNull().orEmpty())
            val vector = embedding.await()
            val suggestions = withContext(Dispatchers.Default) { recognizer.suggest(vector.getOrNull(), ocr) }
            if (vector.isFailure && lines.isFailure) throw IllegalStateException("Both scanner signals failed", vector.exceptionOrNull())
            ScanResult(
                suggestions = suggestions,
                ocr = ocr,
                milliseconds = start.elapsedNow().inWholeMilliseconds,
                imageError = vector.exceptionOrNull(),
                textError = lines.exceptionOrNull(),
            )
        }
    }

    suspend fun close() = lock.withLock {
        if (!closed) {
            closed = true
            encoder?.close()
        }
    }

    companion object {
        suspend fun open(platform: ScannerPlatform): CardScanner {
            val bundle = withContext(Dispatchers.IO) { ScannerBundle.load() }
            val model = withContext(NonCancellable) { catching { platform.openEncoder(bundle.preprocess) } }
            try {
                currentCoroutineContext().ensureActive()
                return CardScanner(bundle.recognizer, model.getOrNull(), bundle.preprocess, model.exceptionOrNull(), platform)
            } catch (cancelled: CancellationException) {
                model.getOrNull()?.close()
                throw cancelled
            }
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
