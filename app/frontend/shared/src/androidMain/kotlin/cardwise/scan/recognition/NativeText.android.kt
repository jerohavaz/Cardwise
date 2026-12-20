package cardwise.scan.recognition

internal actual fun compatibilityDecompose(value: String): String =
    java.text.Normalizer.normalize(value, java.text.Normalizer.Form.NFKD)
