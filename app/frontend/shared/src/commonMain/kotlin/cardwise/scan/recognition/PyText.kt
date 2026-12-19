package cardwise.scan.recognition

/**
 * Python `str` behaviour where Kotlin differs. The scanner scoring is a port of the
 * CardHubAI Python code and must give identical results for the same input.
 */
internal object PyText {
    /** Characters for which Python's `str.isspace()` is true. */
    fun isSpace(c: Char): Boolean = c in '\t'..'\r' || c in '\u001C'..'\u001F' || c == ' ' ||
        c == '\u0085' || c == '\u00A0' || c == '\u1680' || c in '\u2000'..'\u200A' ||
        c == '\u2028' || c == '\u2029' || c == '\u202F' || c == '\u205F' || c == '\u3000'

    /** Python's `\s` as regex character class content (literal characters, no escapes). */
    const val SPACE_CLASS = "\t\n\u000B\u000C\r\u001C-\u001F \u0085\u00A0\u1680\u2000-\u200A\u2028\u2029\u202F\u205F\u3000"

    /** Python's `\w` as regex character class content. */
    const val WORD_CLASS = "\\p{L}\\p{N}_"

    /** `str.strip()` */
    fun strip(value: String): String = value.trim(::isSpace)

    /** `str.split()` without arguments. */
    fun split(value: String): List<String> {
        val words = ArrayList<String>()
        var start = -1
        for (i in value.indices) {
            if (isSpace(value[i])) {
                if (start >= 0) words.add(value.substring(start, i))
                start = -1
            } else if (start < 0) {
                start = i
            }
        }
        if (start >= 0) words.add(value.substring(start))
        return words
    }

    /** `len(str)`: Python counts code points, not UTF-16 units. */
    fun length(value: String): Int {
        var count = 0
        forEachCodePoint(value) { count++ }
        return count
    }

    /** `str.isdigit()` for one code point. */
    fun isDigit(codePoint: Int): Boolean =
        (codePoint <= 0xFFFF && codePoint.toChar().isDigit()) ||
            indexIn(UnicodeTables.extraDigits, codePoint) >= 0

    /** Index of [value] in the ascending [sorted] array, or -1 (IntArray.binarySearch is JVM-only). */
    fun indexIn(sorted: IntArray, value: Int): Int {
        var low = 0
        var high = sorted.size - 1
        while (low <= high) {
            val middle = (low + high) ushr 1
            val current = sorted[middle]
            when {
                current < value -> low = middle + 1
                current > value -> high = middle - 1
                else -> return middle
            }
        }
        return -1
    }

    inline fun forEachCodePoint(value: String, action: (Int) -> Unit) {
        var i = 0
        while (i < value.length) {
            val high = value[i]
            if (high.isHighSurrogate() && i + 1 < value.length && value[i + 1].isLowSurrogate()) {
                action(((high.code - 0xD800) shl 10) + (value[i + 1].code - 0xDC00) + 0x10000)
                i += 2
            } else {
                action(high.code)
                i++
            }
        }
    }

    fun StringBuilder.appendCodePoint(codePoint: Int): StringBuilder {
        if (codePoint <= 0xFFFF) {
            append(codePoint.toChar())
        } else {
            val offset = codePoint - 0x10000
            append((0xD800 + (offset shr 10)).toChar())
            append((0xDC00 + (offset and 0x3FF)).toChar())
        }
        return this
    }
}
