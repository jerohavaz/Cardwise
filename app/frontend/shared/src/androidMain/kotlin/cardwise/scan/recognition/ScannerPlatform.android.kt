package cardwise.scan.recognition

import ai.onnxruntime.OnnxTensor
import ai.onnxruntime.OrtEnvironment
import ai.onnxruntime.OrtSession
import android.content.Context
import android.system.Os
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.platform.LocalContext
import cardwise.shared.generated.resources.Res
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.TextRecognizer
import com.google.mlkit.vision.text.latin.TextRecognizerOptions
import java.io.File
import java.nio.FloatBuffer
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext

private const val MODEL = "files/scanner/card_encoder.onnx"
private const val ASSET_PREFIX = "file:///android_asset/"

@Composable
internal actual fun rememberScannerPlatform(): ScannerPlatform {
    val context = LocalContext.current.applicationContext
    val platform = remember(context) { AndroidScannerPlatform(context) }
    DisposableEffect(platform) { onDispose { platform.close() } }
    return platform
}

/** ONNX Runtime for the image encoder, ML Kit (bundled Latin model, offline) for the text. */
internal class AndroidScannerPlatform(private val context: Context) : ScannerPlatform, AutoCloseable {
    private val textRecognizer: TextRecognizer by lazy { TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS) }

    override suspend fun openEncoder(spec: PreprocessSpec): CardEncoder = withContext(Dispatchers.IO) {
        OnnxCardEncoder(modelFile(context), spec)
    }

    override suspend fun readText(image: ImageBitmap): List<OcrLine> {
        val bitmap = image.asAndroidBitmap()
        val text = suspendCancellableCoroutine { continuation ->
            textRecognizer.process(InputImage.fromBitmap(bitmap, 0))
                .addOnSuccessListener { continuation.resume(it) }
                .addOnFailureListener { continuation.resumeWithException(it) }
        }
        val width = bitmap.width.toDouble()
        val height = bitmap.height.toDouble()
        return text.textBlocks.flatMap { it.lines }.mapNotNull { line ->
            // Center of the four corner points, like the RapidOCR boxes in the prototype.
            val corners = line.cornerPoints ?: return@mapNotNull null
            if (corners.isEmpty()) return@mapNotNull null
            OcrLine(
                text = line.text,
                confidence = line.confidence.toDouble(),
                centerX = corners.sumOf { it.x.toDouble() } / corners.size / width,
                centerY = corners.sumOf { it.y.toDouble() } / corners.size / height,
            )
        }
    }

    override fun close() = textRecognizer.close()
}

private class OnnxCardEncoder(model: File, private val spec: PreprocessSpec) : CardEncoder {
    private val environment = run {
        // ONNX Runtime sends usage telemetry to Microsoft unless this is set before it starts.
        Os.setenv("ORT_DISABLE_TELEMETRY", "1", true)
        OrtEnvironment.getEnvironment()
    }
    private val session: OrtSession = environment.createSession(model.absolutePath)

    override fun encode(pixelValues: FloatArray): FloatArray {
        val shape = spec.inputShape.map { it.toLong() }.toLongArray()
        OnnxTensor.createTensor(environment, FloatBuffer.wrap(pixelValues), shape).use { input ->
            session.run(mapOf(spec.inputName to input)).use { output ->
                @Suppress("UNCHECKED_CAST")
                return (output.get(spec.outputName).get().value as Array<FloatArray>)[0]
            }
        }
    }

    override fun close() = session.close()
}

/**
 * ONNX Runtime needs a file path. The model ships in the app assets, so it is copied to app storage
 * once per installed app version (reading 90 MB into memory instead could exceed the heap limit).
 */
private fun modelFile(context: Context): File {
    val version = context.packageManager.getPackageInfo(context.packageName, 0).lastUpdateTime
    val directory = File(context.noBackupFilesDir, "scanner").apply { mkdirs() }
    val target = File(directory, "card_encoder-$version.onnx")
    if (target.isFile) return target

    directory.listFiles()?.forEach { it.delete() }
    val asset = Res.getUri(MODEL).removePrefix(ASSET_PREFIX)
    val partial = File(directory, "${target.name}.partial")
    context.assets.open(asset).use { input -> partial.outputStream().use { input.copyTo(it, 1 shl 20) } }
    check(partial.renameTo(target)) { "Cannot store the scanner model" }
    return target
}
