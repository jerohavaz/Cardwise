package cardwise.scan.recognition

import kotlin.math.roundToLong
import kotlin.test.Test
import kotlin.test.assertEquals

/**
 * Shows what the scoring suggests for text the OCR might read, without a photo (no visual hits).
 * The suggestions are printed to the test output; add your own examples to [examples].
 * Expected IDs come from the Python prototype with the same input.
 */
class ScoringDemoTest {
    private class Example(val name: String, val number: String, val expectedTop: List<String>)

    private val examples = listOf(
        // Base Set Charizard, read cleanly.
        Example("Glurak", "4/102", listOf("base1-4", "ex14-4")),
        // Old cards print a level after the name; it is ignored.
        Example("Glurak Lv.76", "4/102", listOf("base1-4", "ex14-4")),
        // Typical OCR mistakes: I instead of l, O instead of 0.
        Example("GIurak", "4/1O2", listOf("base1-4", "ex14-4")),
        Example("Pikachu", "58/102", listOf("base1-58", "ecard1-58")),
        // Header text around the name (HP, "ex") does not hurt the name match.
        Example("Glurak ex KP 330", "", listOf("2024sv-1", "30th-c-001", "base1-4", "bw11-19", "bw7-20")),
        // Name only: many printings tie, so the order is by card ID.
        Example("Pikachu", "", listOf("2017sm-5", "2018sm-4", "2019sm-6", "2021swsh-25", "2022swsh-7")),
        // Number only: by design no boost without name evidence, so all scores are 0.
        Example("", "4/102", listOf("2011bw-4", "2017sm-4", "2018sm-4", "2019sm-4", "2021swsh-4")),
    )

    @Test
    fun printSuggestionsForExampleOcrText() {
        val recognizer = CardRecognizer(Fixtures.catalogue, Fixtures.visualIndex, Fixtures.weights)
        for (example in examples) {
            val ocr = OcrText(example.name, example.number, nameConfidence = 0.9, numberConfidence = 0.9)
            val suggestions = recognizer.suggest(embedding = null, ocr = ocr)
            println("OCR name=\"${example.name}\" number=\"${example.number}\"")
            suggestions.forEachIndexed { index, suggestion ->
                val (name, number) = recognizer.describe(suggestion.cardId) ?: CardLabel("?", "?", "?")
                println(
                    "  ${index + 1}. ${suggestion.cardId.padEnd(12)} ${name.padEnd(18)} " +
                        "#${number.padEnd(5)} score ${rounded(suggestion.score)}",
                )
            }
            if (suggestions.isEmpty()) println("  (no suggestions)")
            println()
            assertEquals(example.expectedTop, suggestions.map { it.cardId }, "OCR \"${example.name}\" \"${example.number}\"")
        }
    }

    private fun rounded(score: Double) = ((score * 1_000_000).roundToLong() / 1_000_000.0).toString()
}
