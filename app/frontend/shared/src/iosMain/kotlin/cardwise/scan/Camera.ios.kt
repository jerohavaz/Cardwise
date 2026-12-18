package cardwise.scan

import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.toComposeImageBitmap
import androidx.compose.ui.viewinterop.UIKitView
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException
import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.cinterop.addressOf
import kotlinx.cinterop.useContents
import kotlinx.cinterop.usePinned
import kotlinx.coroutines.suspendCancellableCoroutine
import org.jetbrains.skia.Image
import platform.AVFoundation.AVAuthorizationStatusAuthorized
import platform.AVFoundation.AVAuthorizationStatusNotDetermined
import platform.AVFoundation.AVCaptureDevice
import platform.AVFoundation.AVCaptureDeviceInput
import platform.AVFoundation.AVCaptureOutput
import platform.AVFoundation.AVCapturePhoto
import platform.AVFoundation.AVCapturePhotoCaptureDelegateProtocol
import platform.AVFoundation.AVCapturePhotoOutput
import platform.AVFoundation.AVCapturePhotoSettings
import platform.AVFoundation.AVCaptureSession
import platform.AVFoundation.AVCaptureSessionPresetPhoto
import platform.AVFoundation.AVCaptureVideoPreviewLayer
import platform.AVFoundation.AVLayerVideoGravityResizeAspectFill
import platform.AVFoundation.AVMediaTypeVideo
import platform.AVFoundation.authorizationStatusForMediaType
import platform.AVFoundation.fileDataRepresentation
import platform.AVFoundation.requestAccessForMediaType
import platform.CoreGraphics.CGRectMake
import platform.Foundation.NSData
import platform.Foundation.NSError
import platform.QuartzCore.CATransaction
import platform.UIKit.UIGraphicsImageRenderer
import platform.UIKit.UIGraphicsImageRendererFormat
import platform.UIKit.UIImage
import platform.UIKit.UIImageJPEGRepresentation
import platform.UIKit.UIView
import platform.darwin.NSObject
import platform.darwin.dispatch_async
import platform.darwin.dispatch_get_main_queue
import platform.darwin.dispatch_queue_create
import platform.posix.memcpy

/** AVFoundation preview with photo capture. */
@OptIn(ExperimentalForeignApi::class)
@Composable
actual fun CameraPreview(
    onReady: (takePhoto: suspend () -> ImageBitmap) -> Unit,
    onError: (CameraError) -> Unit,
    modifier: Modifier,
) {
    var camera by remember { mutableStateOf<Camera?>(null) }
    LaunchedEffect(Unit) {
        // The simulator has no camera.
        val device = AVCaptureDevice.defaultDeviceWithMediaType(AVMediaTypeVideo)
        when {
            device == null -> onError(CameraError.Unavailable)
            !cameraAccess() -> onError(CameraError.Denied)
            else -> camera = Camera.open(device) ?: run {
                onError(CameraError.Unavailable)
                null
            }
        }
    }
    val current = camera ?: return

    DisposableEffect(current) {
        current.start()
        onReady(current::takePhoto)
        onDispose { current.stop() }
    }
    UIKitView(factory = { PreviewView(current.session) }, modifier = modifier)
}

/** Asks for camera access the first time; afterwards returns the user's earlier choice. */
private suspend fun cameraAccess(): Boolean =
    when (AVCaptureDevice.authorizationStatusForMediaType(AVMediaTypeVideo)) {
        AVAuthorizationStatusAuthorized -> true
        AVAuthorizationStatusNotDetermined -> suspendCancellableCoroutine { continuation ->
            AVCaptureDevice.requestAccessForMediaType(AVMediaTypeVideo) { granted -> continuation.resume(granted) }
        }
        else -> false
    }

@OptIn(ExperimentalForeignApi::class)
private class Camera private constructor(val session: AVCaptureSession, private val output: AVCapturePhotoOutput) {

    private val queue = dispatch_queue_create("cardwise.camera", null)

    private val captures = mutableSetOf<PhotoCapture>()

    fun start() = dispatch_async(queue) { session.startRunning() }

    fun stop() = dispatch_async(queue) { session.stopRunning() }

    /** Takes a photo into memory (no file) and turns it upright. */
    suspend fun takePhoto(): ImageBitmap = suspendCancellableCoroutine { continuation ->
        // Portrait, like the preview; the photo stores this as its orientation.
        output.connectionWithMediaType(AVMediaTypeVideo)?.let {
            if (it.isVideoRotationAngleSupported(90.0)) it.videoRotationAngle = 90.0
        }
        lateinit var capture: PhotoCapture
        capture = PhotoCapture { result ->
            dispatch_async(dispatch_get_main_queue()) { captures.remove(capture) }
            result.fold(continuation::resume, continuation::resumeWithException)
        }
        captures += capture
        output.capturePhotoWithSettings(AVCapturePhotoSettings.photoSettings(), capture)
    }

    companion object {
        /** Connects the camera to a new session, or returns null if that fails. */
        fun open(device: AVCaptureDevice): Camera? {
            val input = AVCaptureDeviceInput.deviceInputWithDevice(device, null) ?: return null
            val session = AVCaptureSession()
            val output = AVCapturePhotoOutput()
            session.beginConfiguration()
            session.sessionPreset = AVCaptureSessionPresetPhoto
            val connected = session.canAddInput(input) && session.canAddOutput(output)
            if (connected) {
                session.addInput(input)
                session.addOutput(output)
            }
            session.commitConfiguration()
            return if (connected) Camera(session, output) else null
        }
    }
}

private class PhotoCapture(private val onDone: (Result<ImageBitmap>) -> Unit) :
    NSObject(), AVCapturePhotoCaptureDelegateProtocol {

    override fun captureOutput(output: AVCapturePhotoOutput, didFinishProcessingPhoto: AVCapturePhoto, error: NSError?) {
        val data = didFinishProcessingPhoto.fileDataRepresentation()
        onDone(
            if (error != null || data == null) {
                Result.failure(IllegalStateException(error?.localizedDescription ?: "No photo data"))
            } else {
                runCatching { data.toUprightBitmap() }
            },
        )
    }
}

/** Draws the photo in its stored orientation, so the pixels themselves are upright. */
@OptIn(ExperimentalForeignApi::class)
private fun NSData.toUprightBitmap(): ImageBitmap {
    val photo = UIImage.imageWithData(this) ?: error("Unreadable photo")
    val format = UIGraphicsImageRendererFormat.defaultFormat().apply { scale = 1.0 }
    val upright = UIGraphicsImageRenderer(size = photo.size, format = format).imageWithActions {
        photo.size.useContents { photo.drawInRect(CGRectMake(0.0, 0.0, width, height)) }
    }
    val jpeg = UIImageJPEGRepresentation(upright, 0.9) ?: error("Photo could not be encoded")
    return Image.makeFromEncoded(jpeg.toByteArray()).toComposeImageBitmap()
}

@OptIn(ExperimentalForeignApi::class)
private fun NSData.toByteArray(): ByteArray = ByteArray(length.toInt()).apply {
    if (isNotEmpty()) usePinned { memcpy(it.addressOf(0), bytes, length) }
}

/** Shows the live camera image, filling the view. */
@OptIn(ExperimentalForeignApi::class)
private class PreviewView(session: AVCaptureSession) : UIView(frame = CGRectMake(0.0, 0.0, 0.0, 0.0)) {
    private val preview = AVCaptureVideoPreviewLayer(session = session).apply {
        videoGravity = AVLayerVideoGravityResizeAspectFill
    }

    init {
        layer.addSublayer(preview)
    }

    override fun layoutSubviews() {
        super.layoutSubviews()
        CATransaction.begin()
        CATransaction.setDisableActions(true)
        preview.frame = bounds
        CATransaction.commit()
    }
}
