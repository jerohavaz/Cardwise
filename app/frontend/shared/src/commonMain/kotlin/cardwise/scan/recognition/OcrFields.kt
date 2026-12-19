package cardwise.scan.recognition

import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

// Port of extract_fields in CardHubAI cardscan/neural_ocr.py.

/** One recognized text line. Centers are relative to the card image (0..1, y grows downwards). */
data class OcrLine(val text: String, val confidence: Double, val centerX: Double, val centerY: Double)

private const val S = PyText.SPACE_CLASS
private const val W = PyText.WORD_CLASS

// Python `\b`, spelled out because the platform regex engines define word characters differently.
private const val BOUNDARY = "(?:(?<=[$W])(?![$W])|(?<![$W])(?=[$W]))"

// Evolution and HP labels are not Pokémon names.
private val HEADER_LABEL = Regex(
    "$BOUNDARY(?:entsteht|entwickelt|phase[$S]*[12il]?|basis|hp|kp)$BOUNDARY",
    RegexOption.IGNORE_CASE,
)

private class HeaderEntry(val rank: Double, val text: String, val confidence: Double)
private class FooterEntry(val confidence: Double, val token: String)

/** Picks the card name from the top-left area and the collector number from the bottom edge. */
fun extractFields(lines: List<OcrLine>): OcrText {
    val header = ArrayList<HeaderEntry>()
    val footer = ArrayList<FooterEntry>()
    for (line in lines) {
        val text = PyText.strip(line.text)
        if (text.isEmpty()) continue
        val confidence = min(1.0, max(0.0, line.confidence))
        val x = line.centerX
        val y = line.centerY
        if (y <= .23 && x <= .81 && text.count { it.isLetter() } >= 3 && !HEADER_LABEL.containsMatchIn(text)) {
            val proximity = 1 - abs(y - .11)
            header.add(HeaderEntry(confidence + .3 * proximity - .001 * PyText.length(text), text, confidence))
        }
        // Collector numbers sit along the lower card edge, in either corner.
        if (y >= .76) {
            val token = extractCollectorToken(text)
            if (token.isNotEmpty()) footer.add(FooterEntry(confidence, token))
        }
    }
    // Stable sorts, like Python's list.sort: equal entries keep their reading order.
    val bestHeader = header.sortedByDescending { it.rank }.firstOrNull()
    val bestFooter = footer.sortedByDescending { it.confidence }.firstOrNull()
    return OcrText(
        name = bestHeader?.let { stripPrintedLevel(it.text) }.orEmpty(),
        number = bestFooter?.token.orEmpty(),
        nameConfidence = bestHeader?.confidence ?: 0.0,
        numberConfidence = bestFooter?.confidence ?: 0.0,
    )
}
