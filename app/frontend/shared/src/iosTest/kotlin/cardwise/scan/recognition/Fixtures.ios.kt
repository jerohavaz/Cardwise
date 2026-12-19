package cardwise.scan.recognition

import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.cinterop.addressOf
import kotlinx.cinterop.toKString
import kotlinx.cinterop.usePinned
import platform.Foundation.NSData
import platform.Foundation.dataWithContentsOfFile
import platform.posix.getenv
import platform.posix.memcpy

// The simulator can read host files; build.gradle.kts passes the module directory.
@OptIn(ExperimentalForeignApi::class)
internal actual fun readModuleFile(path: String): ByteArray {
    val root = getenv("CARDWISE_SHARED_DIR")?.toKString() ?: error("CARDWISE_SHARED_DIR is not set")
    val data = NSData.dataWithContentsOfFile("$root/$path") ?: error("Cannot read $root/$path")
    val bytes = ByteArray(data.length.toInt())
    if (bytes.isNotEmpty()) bytes.usePinned { memcpy(it.addressOf(0), data.bytes, data.length) }
    return bytes
}
