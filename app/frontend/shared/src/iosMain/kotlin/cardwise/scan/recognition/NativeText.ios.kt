package cardwise.scan.recognition

import platform.Foundation.*

@Suppress("CAST_NEVER_SUCCEEDS")
internal actual fun compatibilityDecompose(value: String): String =
    (value as NSString).decomposedStringWithCompatibilityMapping
