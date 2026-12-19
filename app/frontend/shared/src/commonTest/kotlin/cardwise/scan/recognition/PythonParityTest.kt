package cardwise.scan.recognition

import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.boolean
import kotlinx.serialization.json.double
import kotlinx.serialization.json.int
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlin.math.abs
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import kotlin.test.fail

/**
 * Compares the Kotlin port with outputs of the CardHubAI Python code on the same inputs:
 * real validation/test scans plus synthetic OCR noise. Regenerate the fixtures with the bundle.
 */
class PythonParityTest {
    private val JsonElement.text get() = jsonPrimitive.content

    private fun ocrText(ocr: JsonObject) = OcrText(
        name = ocr.getValue("name").text,
        number = ocr.getValue("number").text,
        setId = ocr["set_id"]?.text.orEmpty(),
        nameConfidence = ocr.getValue("name_confidence").jsonPrimitive.double,
        numberConfidence = ocr.getValue("number_confidence").jsonPrimitive.double,
    )

    private fun report(what: String, total: Int, failures: List<String>) {
        if (failures.isNotEmpty()) {
            fail("$what: ${failures.size} of $total differ from Python, e.g.\n" + failures.take(10).joinToString("\n"))
        }
    }

    @Test
    @HostOnly
    fun textHelpersMatchPython() {
        val strings = Fixtures.json("text_cases.json").jsonObject.getValue("strings").jsonArray
        val failures = ArrayList<String>()
        for (element in strings) {
            val case = element.jsonObject
            val s = case.getValue("s").text
            val denominator = case.getValue("denominator").let { if (it is JsonNull) null else it.jsonPrimitive.int }
            val expected = listOf(
                case.getValue("normalized_name").text,
                case.getValue("strip_level").text,
                case.getValue("normalized_number").text,
                denominator,
                case.getValue("collector_token").text,
            )
            val actual = listOf(
                normalizedName(s), stripPrintedLevel(s), normalizedNumber(s), collectorDenominator(s), extractCollectorToken(s),
            )
            if (actual != expected) failures.add("${s.debug()}: expected $expected, got $actual")
        }
        report("Text helpers", strings.size, failures)
    }

    @Test
    @HostOnly
    fun nameSimilarityMatchesPython() {
        val pairs = Fixtures.json("text_cases.json").jsonObject.getValue("similarity").jsonArray
        val failures = ArrayList<String>()
        for (element in pairs) {
            val (observed, expected, value) = element.jsonArray
            val actual = ocrNameSimilarity(observed.text, expected.text)
            if (actual != value.jsonPrimitive.double) {
                failures.add("${observed.text.debug()} vs ${expected.text}: expected $value, got $actual")
            }
        }
        report("OCR name similarity", pairs.size, failures)
    }

    @Test
    @HostOnly
    fun catalogueCandidatesAndSuggestionsMatchPython() {
        val cases = Fixtures.json("ranking_cases.json").jsonArray
        val catalogue = Fixtures.catalogue
        val candidateFailures = ArrayList<String>()
        val suggestionFailures = ArrayList<String>()
        for ((index, element) in cases.withIndex()) {
            val case = element.jsonObject
            val ocr = ocrText(case.getValue("ocr").jsonObject)

            val matches = catalogue.ocrCandidates(ocr, limit = 30)
            val expectedMatches = case.getValue("candidates").jsonArray.map {
                val (id, similarity, numberMatch) = it.jsonArray
                Triple(id.text, similarity.jsonPrimitive.double, numberMatch.jsonPrimitive.boolean)
            }
            val actualMatches = matches.map { Triple(it.card.cardId, it.similarity, it.numberMatch) }
            if (actualMatches != expectedMatches) {
                candidateFailures.add("#$index $ocr:\n  expected ${expectedMatches.take(5)}\n  got      ${actualMatches.take(5)}")
            }

            val visual = case.getValue("visual").jsonArray.map {
                val (id, score) = it.jsonArray
                VisualMatch(id.text, score.jsonPrimitive.double)
            }
            val suggestions = rankSuggestions(
                catalogue, visual, ocr, matches, Fixtures.weights, limit = maxOf(5, visual.size + matches.size),
            )
            val expected = case.getValue("suggestions").jsonArray.map {
                val (id, score) = it.jsonArray
                id.text to score.jsonPrimitive.double
            }
            val sameOrder = suggestions.map { it.cardId } == expected.map { it.first }
            // Python rounds the output scores to 6 decimal places.
            val sameScores = sameOrder && suggestions.zip(expected).all { (s, e) -> abs(s.score - e.second) <= 5.000001e-7 }
            if (!sameScores) {
                suggestionFailures.add(
                    "#$index $ocr:\n  expected ${expected.take(5)}\n  got      ${suggestions.take(5).map { it.cardId to it.score }}",
                )
            }
        }
        report("OCR catalogue candidates", cases.size, candidateFailures)
        report("Suggestions", cases.size, suggestionFailures)
    }

    @Test
    @HostOnly
    fun ocrFieldExtractionMatchesPython() {
        val cases = Fixtures.json("ocr_field_cases.json").jsonArray
        val failures = ArrayList<String>()
        for ((index, element) in cases.withIndex()) {
            val case = element.jsonObject
            val lines = case.getValue("lines").jsonArray.map {
                val (text, score, x, y) = it.jsonArray
                OcrLine(text.text, score.jsonPrimitive.double, x.jsonPrimitive.double, y.jsonPrimitive.double)
            }
            val actual = extractFields(lines)
            val expected = OcrText(
                name = case.getValue("name").text,
                number = case.getValue("number").text,
                nameConfidence = case.getValue("name_confidence").jsonPrimitive.double,
                numberConfidence = case.getValue("number_confidence").jsonPrimitive.double,
            )
            if (actual != expected) failures.add("#$index ${lines.map { it.text.debug() }}: expected $expected, got $actual")
        }
        report("OCR field extraction", cases.size, failures)
    }

    @Test
    @HostOnly
    fun visualSearchMatchesNumpy() {
        val expected = Fixtures.json("visual_golden.json").jsonArray.map {
            val (id, score) = it.jsonArray
            id.text to score.jsonPrimitive.double
        }
        val actual = Fixtures.visualIndex.search(Fixtures.floats("golden_embedding.f32le"), k = 20)
        assertEquals(expected.map { it.first }, actual.map { it.cardId })
        for ((hit, reference) in actual.zip(expected)) {
            assertTrue(abs(hit.score - reference.second) < 1e-5, "${hit.cardId}: ${hit.score} vs ${reference.second}")
        }
    }

    @Test
    @HostOnly
    fun bicubicResizeMatchesPillow() {
        val width = 1200
        val height = 1600
        val pixels = IntArray(width * height) { i ->
            val x = i % width
            val y = i / width
            val r = (x * 7 + y * 3) % 251
            val g = (x * 5 + y * 11) % 241
            val b = (x * 13 + y * 2) % 239
            (0xFF shl 24) or (r shl 16) or (g shl 8) or b
        }
        val actual = ImagePreprocessing.resizeBicubic(pixels, width, height, 224, 224)
        val expected = Fixtures.bytes("resize_1200x1600.u8")
        val differing = actual.indices.count { actual[it] != expected[it] }
        assertEquals(0, differing, "bytes differing from Pillow")
    }

    @Test
    @HostOnly
    fun encoderInputMatchesGoldenInput() {
        // Same synthetic image as cardscan/deploy.py uses for the bundle's golden vectors.
        val width = 200
        val height = 280
        val pixels = IntArray(width * height) { i ->
            val x = i % width
            val y = i / width
            ((x * 3 + y) % 256 shl 16) or ((x + y * 2) % 256 shl 8) or ((x * 2 + y * 3) % 256)
        }
        val actual = ImagePreprocessing.encoderInput(pixels, width, height)
        val expected = Fixtures.floats("golden_input.f32le")
        assertEquals(expected.size, actual.size)
        val maxDiff = actual.indices.maxOf { abs(actual[it] - expected[it]) }
        assertEquals(0f, maxDiff, "largest difference from Python preprocess")
    }

    private fun String.debug() = buildString {
        append('"')
        for (c in this@debug) if (c.code in 0x20..0x7E) append(c) else append("\\u" + c.code.toString(16).padStart(4, '0'))
        append('"')
    }
}
