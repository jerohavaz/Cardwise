package cardwise.scan.recognition

import cardwise.scan.recognition.PyText.appendCodePoint
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

// Port of the text helpers in CardHubAI cardscan/hybrid_core.py and neural_ocr.py.

private const val S = PyText.SPACE_CLASS
private const val W = PyText.WORD_CLASS

// Old cards print a level after the name ("Milotic Lv.49"); OCR often misreads the "L".
// `(?=\n?\z)` is Python's `$`.
private val PRINTED_LEVEL = Regex(
    "(?:(?:[$S]+(?:lv|[wtα]?v|[wt]))|(?:[wtα]?v|[wt]))?[$S]*\\.[$S]*\\p{Nd}{1,3}[$S]*(?=\n?\\z)",
    RegexOption.IGNORE_CASE,
)
private val ASCII_WORDS = Regex("[a-z0-9]+")
private val FULL_FRACTION = Regex("[$S]*[0-9OIl]{1,4}[$S]*/[$S]*([0-9OIl]{1,4})[$S]*", RegexOption.IGNORE_CASE)
private val FRACTION_TOKEN = Regex(
    "(?<![$W])([0-9OIl]{1,4}[$S]*/[$S]*[0-9OIl]{1,4})(?![$W])",
    RegexOption.IGNORE_CASE,
)
private val PROMO_TOKEN = Regex(
    "(?<![$W])((?:SWSH|SM|XY|BW|SVP)[$S]*[- ]?[$S]*[0-9]{1,4})(?![$W])",
    RegexOption.IGNORE_CASE,
)

/** Removes an old-card printed level, but keeps names that would become too short. */
internal fun stripPrintedLevel(value: String): String {
    val cleaned = PyText.strip(PRINTED_LEVEL.replace(value, ""))
    return if (PyText.length(cleaned) >= 3 && cleaned.any { it.isLetter() }) cleaned else PyText.strip(value)
}

/** Lowercase ASCII words: accents removed (NFKD), everything else separates words. */
internal fun normalizedName(value: String): String {
    val lower = value.lowercase().replace("ß", "ss")
    val folded = StringBuilder(lower.length)
    PyText.forEachCodePoint(lower) { codePoint ->
        when {
            codePoint < 0x80 -> folded.append(codePoint.toChar())
            PyText.indexIn(UnicodeTables.removed, codePoint) >= 0 -> Unit
            else -> {
                val index = PyText.indexIn(UnicodeTables.mappedFrom, codePoint)
                if (index >= 0) folded.append(UnicodeTables.mappedTo[index]) else folded.appendCodePoint(codePoint)
            }
        }
    }
    return ASCII_WORDS.findAll(folded).joinToString(" ") { it.value }
}

/** Normalized Levenshtein similarity (not a calibrated confidence). */
internal fun nameSimilarity(a: String, b: String): Double {
    if (a == b) return 1.0
    if (a.isEmpty() || b.isEmpty()) return 0.0
    var previous = IntArray(b.length + 1) { it }
    for (index in a.indices) {
        val current = IntArray(b.length + 1)
        current[0] = index + 1
        for (j in b.indices) {
            current[j + 1] = min(
                min(current[j] + 1, previous[j + 1] + 1),
                previous[j] + if (a[index] != b[j]) 1 else 0,
            )
        }
        previous = current
    }
    return 1.0 - previous[b.length].toDouble() / max(a.length, b.length)
}

internal fun bigrams(value: String): Set<String> {
    val compact = value.replace(" ", "")
    return (0 until max(0, compact.length - 1)).mapTo(HashSet()) { compact.substring(it, it + 2) }
}

/** Finds a printed card name inside a noisy OCR line, comparing short word spans too. */
internal fun ocrNameSimilarity(observedText: String, expectedText: String): Double {
    val observed = normalizedName(observedText)
    val expected = normalizedName(expectedText)
    if (expected.isEmpty() || observed.isEmpty()) return 0.0
    var whole = nameSimilarity(observed, expected)
    val words = PyText.split(observed).take(14)
    val count = PyText.split(expected).size
    if (words.size == 1) return whole
    for (width in setOf(max(1, count - 1), count, count + 1).sorted()) {
        if (width > words.size) continue
        for (start in 0..words.size - width) {
            val candidate = words.subList(start, start + width).joinToString(" ")
            if (candidate.length < 3 || expected.length < 3) continue
            val maxLength = max(candidate.length, expected.length)
            if (1 - abs(candidate.length - expected.length).toDouble() / maxLength <= whole) continue
            whole = max(whole, nameSimilarity(candidate, expected))
        }
    }
    return whole
}

/** Collector number without total: "6O/102" becomes "60"; promo prefixes are kept. */
internal fun normalizedNumber(value: String): String {
    var part = PyText.strip(PyText.strip(value).split('/')[0]).lowercase()
    var hasDigit = false
    PyText.forEachCodePoint(part) { if (PyText.isDigit(it)) hasDigit = true }
    if (hasDigit) part = part.replace('o', '0').replace('i', '1').replace('l', '1')
    part = part.filter { it in 'a'..'z' || it in '0'..'9' }
    return if (part.isNotEmpty() && part.all { it in '0'..'9' }) part.trimStart('0').ifEmpty { "0" } else part
}

/** Total of a printed "N/T" fraction; promo codes have none. */
internal fun collectorDenominator(value: String): Int? {
    val match = FULL_FRACTION.matchEntire(value) ?: return null
    val digits = match.groupValues[1].lowercase().replace('o', '0').replace('i', '1').replace('l', '1')
    val total = digits.toIntOrNull() ?: return null
    return if (total in 1..9999) total else null
}

/** Collector fraction or promo ID in an OCR line, never a lone attack damage value. */
internal fun extractCollectorToken(text: String): String {
    for (pattern in listOf(FRACTION_TOKEN, PROMO_TOKEN)) {
        val match = pattern.find(text) ?: continue
        return match.groupValues[1].filterNot(PyText::isSpace)
    }
    return ""
}
