package cardwise.profile

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asSkiaBitmap
import cardwise.scan.toUprightBitmap
import org.jetbrains.skia.EncodedImageFormat
import org.jetbrains.skia.Image
import platform.PhotosUI.PHPickerConfiguration
import platform.PhotosUI.PHPickerFilter
import platform.PhotosUI.PHPickerResult
import platform.PhotosUI.PHPickerViewController
import platform.PhotosUI.PHPickerViewControllerDelegateProtocol
import platform.UIKit.UIApplication
import platform.darwin.NSObject
import platform.darwin.dispatch_async
import platform.darwin.dispatch_get_main_queue

private const val JpegQuality = 85

actual fun ImageBitmap.toJpeg(): ByteArray =
    checkNotNull(Image.makeFromBitmap(asSkiaBitmap()).encodeToData(EncodedImageFormat.JPEG, JpegQuality)).bytes

/** The photo picker of iOS. */
@Composable
actual fun rememberGalleryPicker(onPicked: (ImageBitmap?) -> Unit): () -> Unit {
    val current by rememberUpdatedState(onPicked)
    // The picker keeps its delegate only weakly, so it has to live here.
    val delegate = remember { PickerDelegate { current(it) } }
    return {
        val picker = PHPickerViewController(PHPickerConfiguration().apply { filter = PHPickerFilter.imagesFilter })
        picker.delegate = delegate
        UIApplication.sharedApplication.keyWindow?.rootViewController?.presentViewController(picker, animated = true, completion = null)
    }
}

private class PickerDelegate(private val onPicked: (ImageBitmap?) -> Unit) : NSObject(), PHPickerViewControllerDelegateProtocol {

    override fun picker(picker: PHPickerViewController, didFinishPicking: List<*>) {
        picker.dismissViewControllerAnimated(true, completion = null)
        // Empty if the user closed the picker without a picture.
        val chosen = (didFinishPicking.firstOrNull() as? PHPickerResult)?.itemProvider ?: return
        chosen.loadDataRepresentationForTypeIdentifier("public.image") { data, _ ->
            val picture = try {
                data?.toUprightBitmap()
            } catch (_: Exception) {
                null
            }
            dispatch_async(dispatch_get_main_queue()) { onPicked(picture) }
        }
    }
}
