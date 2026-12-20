@file:OptIn(ExperimentalForeignApi::class, BetaInteropApi::class)

package cardwise.scan.recognition

import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.graphics.ImageBitmap
import cardwise.shared.generated.resources.Res
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException
import kotlinx.cinterop.BetaInteropApi
import kotlinx.cinterop.CPointer
import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.cinterop.ObjCObjectVar
import kotlinx.cinterop.addressOf
import kotlinx.cinterop.alloc
import kotlinx.cinterop.memScoped
import kotlinx.cinterop.ptr
import kotlinx.cinterop.useContents
import kotlinx.cinterop.usePinned
import kotlinx.cinterop.value
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import platform.CoreGraphics.CGBitmapContextCreate
import platform.CoreGraphics.CGBitmapContextCreateImage
import platform.CoreGraphics.CGColorSpaceCreateDeviceRGB
import platform.CoreGraphics.CGColorSpaceRelease
import platform.CoreGraphics.CGContextRelease
import platform.CoreGraphics.CGImageAlphaInfo
import platform.CoreGraphics.CGImageRef
import platform.CoreGraphics.CGImageRelease
import platform.CoreGraphics.kCGBitmapByteOrder32Little
import platform.CoreML.MLComputeUnitsAll
import platform.CoreML.MLDictionaryFeatureProvider
import platform.CoreML.MLFeatureValue
import platform.CoreML.MLModel
import platform.CoreML.MLModelConfiguration
import platform.CoreML.MLMultiArray
import platform.CoreML.MLMultiArrayDataTypeFloat32
import platform.CoreML.compileModelAtURL
import platform.CoreML.create
import platform.CoreML.objectAtIndexedSubscript
import platform.Foundation.NSApplicationSupportDirectory
import platform.Foundation.NSData
import platform.Foundation.NSError
import platform.Foundation.NSFileManager
import platform.Foundation.NSNumber
import platform.Foundation.NSURL
import platform.Foundation.NSUserDomainMask
import platform.Foundation.dataWithContentsOfURL
import platform.Vision.VNImageRequestHandler
import platform.Vision.VNRecognizeTextRequest
import platform.Vision.VNRecognizedText
import platform.Vision.VNRecognizedTextObservation
import platform.Vision.VNRequestTextRecognitionLevelAccurate

private const val MODEL = "files/scanner/card_encoder.mlpackage"

@Composable
internal actual fun rememberScannerPlatform(): ScannerPlatform = remember { IosScannerPlatform() }

/**
 * Core ML for the image encoder and Vision for the text, both part of iOS. The Core ML model is
 * converted from the same checkpoint as the ONNX model on Android and gives the same embeddings.
 */
internal class IosScannerPlatform(private val modelPackage: suspend () -> NSURL = ::bundledModel) : ScannerPlatform {
    override suspend fun openEncoder(spec: PreprocessSpec): CardEncoder = withContext(Dispatchers.Default) {
        val configuration = MLModelConfiguration().apply { computeUnits = MLComputeUnitsAll }
        val model = orThrow { MLModel.modelWithContentsOfURL(compiledModel(modelPackage()), configuration, it) }
        CoreMlCardEncoder(model, spec)
    }

    override suspend fun readText(image: ImageBitmap): List<OcrLine> = withContext(Dispatchers.Default) {
        recognizeText(image)
    }
}

private class CoreMlCardEncoder(private val model: MLModel, private val spec: PreprocessSpec) : CardEncoder {
    override fun encode(pixelValues: FloatArray): FloatArray = pixelValues.usePinned { pinned ->
        val size = spec.size
        val input = orThrow {
            MLMultiArray.create(
                dataPointer = pinned.addressOf(0),
                shape = spec.inputShape.map { NSNumber(int = it) },
                dataType = MLMultiArrayDataTypeFloat32,
                strides = listOf(3 * size * size, size * size, size, 1).map { NSNumber(int = it) },
                deallocator = null,
                error = it,
            )
        }
        val features = orThrow {
            MLDictionaryFeatureProvider(mapOf<Any?, Any>(spec.inputName to MLFeatureValue.featureValueWithMultiArray(input)), it)
        }
        val output = orThrow { model.predictionFromFeatures(features, it) }
        val embedding = output.featureValueForName(spec.outputName)?.multiArrayValue ?: error("The model returned no embedding")
        FloatArray(embedding.count.toInt()) { i -> embedding.objectAtIndexedSubscript(i.toLong()).floatValue }
    }

    override fun close() = Unit
}

private suspend fun bundledModel(): NSURL {
    val path = NSURL(string = Res.getUri(MODEL)).path ?: error("Cannot find the scanner model")
    return NSURL.fileURLWithPath(path)
}

/**
 * Core ML runs compiled models. The model is compiled on the device once and kept in Application
 * Support; the key changes with every conversion because the manifest holds new identifiers.
 */
private suspend fun compiledModel(modelPackage: NSURL): NSURL {
    val files = NSFileManager.defaultManager
    val manifest = NSData.dataWithContentsOfURL(modelPackage.URLByAppendingPathComponent("Manifest.json")!!)
        ?: error("Cannot read the scanner model")
    val key = manifest.toByteArray().contentHashCode().toUInt().toString(16)
    val support = orThrow { files.URLForDirectory(NSApplicationSupportDirectory, NSUserDomainMask, null, true, it) }
    val directory = support.URLByAppendingPathComponent("scanner")!!
    val target = directory.URLByAppendingPathComponent("card_encoder-$key.mlmodelc")!!
    if (files.fileExistsAtPath(target.path!!)) return target

    files.removeItemAtURL(directory, null)
    check(orThrow { files.createDirectoryAtURL(directory, true, null, it) }) { "Cannot store the scanner model" }
    val compiled = suspendCancellableCoroutine { continuation ->
        MLModel.compileModelAtURL(modelPackage) { url: NSURL?, error: NSError? ->
            if (url != null) continuation.resume(url)
            else continuation.resumeWithException(IllegalStateException(error?.localizedDescription ?: "Cannot compile the scanner model"))
        }
    }
    check(orThrow { files.moveItemAtURL(compiled, target, it) }) { "Cannot store the scanner model" }
    return target
}

/** Vision line boxes are normalized with the origin at the bottom left; OcrLine expects top left. */
private fun recognizeText(image: ImageBitmap): List<OcrLine> = image.withCGImage { cgImage ->
    val request = VNRecognizeTextRequest().apply {
        recognitionLevel = VNRequestTextRecognitionLevelAccurate
        usesLanguageCorrection = false // Pokémon names are not dictionary words.
        recognitionLanguages = listOf("de-DE", "en-US")
    }
    val handler = VNImageRequestHandler(cGImage = cgImage, options = emptyMap<Any?, Any>())
    check(orThrow { handler.performRequests(listOf(request), it) }) { "Text recognition failed" }
    request.results.orEmpty().mapNotNull { result ->
        val observation = result as? VNRecognizedTextObservation ?: return@mapNotNull null
        val text = observation.topCandidates(1u).firstOrNull() as? VNRecognizedText ?: return@mapNotNull null
        observation.boundingBox.useContents {
            OcrLine(
                text = text.string,
                confidence = text.confidence.toDouble(),
                centerX = origin.x + size.width / 2,
                centerY = 1 - (origin.y + size.height / 2),
            )
        }
    }
}

/** The image as a CGImage, valid only inside [block] because it shares the pixel buffer. */
internal fun <T> ImageBitmap.withCGImage(block: (CGImageRef?) -> T): T {
    val pixels = IntArray(width * height)
    readPixels(pixels)
    // ARGB ints are BGRA bytes in memory.
    return pixels.usePinned { pinned ->
        val colorSpace = CGColorSpaceCreateDeviceRGB()
        val context = CGBitmapContextCreate(
            pinned.addressOf(0), width.toULong(), height.toULong(), 8u, (width * 4).toULong(), colorSpace,
            CGImageAlphaInfo.kCGImageAlphaNoneSkipFirst.value or kCGBitmapByteOrder32Little,
        )
        val cgImage = CGBitmapContextCreateImage(context)
        try {
            block(cgImage)
        } finally {
            CGImageRelease(cgImage)
            CGContextRelease(context)
            CGColorSpaceRelease(colorSpace)
        }
    }
}

/** Calls an Objective-C method with an NSError out parameter and turns a failure into an exception. */
private inline fun <T : Any> orThrow(call: (CPointer<ObjCObjectVar<NSError?>>) -> T?): T = memScoped {
    val error = alloc<ObjCObjectVar<NSError?>>()
    val result = call(error.ptr)
    if (result == null || result == false) {
        throw IllegalStateException(error.value?.localizedDescription ?: "Unknown error")
    }
    result
}

private fun NSData.toByteArray(): ByteArray {
    val bytes = ByteArray(length.toInt())
    if (bytes.isNotEmpty()) bytes.usePinned { platform.posix.memcpy(it.addressOf(0), this.bytes, length) }
    return bytes
}
