package cardwise.scan.recognition

import java.io.File

// Gradle runs host tests in the module directory.
internal actual fun readModuleFile(path: String): ByteArray = File(path).readBytes()
