package cardwise.scan.recognition

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import kotlinx.coroutines.test.runTest

class ScannerTest {
    private val hash = "a".repeat(64)
    private val spec = PreprocessSpec("pixel_values", "embedding", listOf(1, 3, 1, 1),
        listOf(1, 2), "float32", "float32", "RGB", "NCHW", "direct-square-bicubic",
        "divide_by_255", listOf(0.5f, 0f, 0f), listOf(0.5f, 1f, 1f), true, 17, hash)
    private val index = IndexManifest("cardscan-index-v1", "de", hash, 1, 2, "float16-le", "row-major", 1)
    private val manifest = ScannerManifest("cardscan-scanner-bundle-v1", "de", hash, 17, 1, 2, 2, "ranking.json")

    @Test fun exportedContractControlsSizeNormalizationAndRejectsMismatches() {
        validateContract(manifest, index, spec)
        assertEquals(listOf(1f, 0f, 1f), normalizePixels(intArrayOf(0xFFFF00FF.toInt()), spec).toList())
        assertFailsWith<IllegalArgumentException> { validateContract(manifest, index.copy(checkpoint = "b".repeat(64)), spec) }
        assertFailsWith<IllegalArgumentException> { validateContract(manifest, index, spec.copy(outputShape = listOf(1, 3))) }
    }

    @Test fun bundleUsesTypedMetadataAndExportedWeights() = runTest {
        val files = mapOf(
            "scanner_manifest.json" to scannerJson.encodeToString(ScannerManifest.serializer(), manifest).encodeToByteArray(),
            "index_manifest.json" to scannerJson.encodeToString(IndexManifest.serializer(), index).encodeToByteArray(),
            "preprocess.json" to scannerJson.encodeToString(PreprocessSpec.serializer(), spec).encodeToByteArray(),
            "cards.json" to """[{"id":"a-4","name":"Glurak"}]""".encodeToByteArray(),
            "tcgdex_catalogue.json" to """{"format":"cardscan-tcgdex-catalogue-v1","language":"de","cards":[{"id":"a-4","name":"Glurak","number":"4","set_id":"a"},{"id":"b-4","name":"Glurak","number":"4","set_id":"b","has_image":false}],"set_official_counts":{"a":100,"b":102}}""".encodeToByteArray(),
            "ranking.json" to """{"weights":{"visual":1.0,"ocr_name":0.55,"ocr_number":1.4,"ocr_fraction":0.9,"version":1}}""".encodeToByteArray(),
            "card_embeddings.f16le" to byteArrayOf(0, 0x3c, 0, 0),
        )
        val recognizer = ScannerBundle.load { files.getValue(it) }.recognizer
        val ocr = OcrText("Glurak", "4/102", nameConfidence = 1.0, numberConfidence = 1.0)
        val suggestions = recognizer.suggest(floatArrayOf(1f, 0f), ocr)
        assertEquals(listOf("b-4", "a-4"), suggestions.map { it.cardId })
        // Expected scores generated using CardHubAI hybrid_ranking.rank_suggestions.
        assertEquals(2.85, suggestions.first().score, 1e-8)
        assertEquals(1.55, suggestions.last().score, 1e-8)
        assertEquals(SuggestionSource.Ocr, suggestions.first().source)
        assertFalse(suggestions.last().ocrNumberMatch)
        assertEquals("a-4", recognizer.suggest(floatArrayOf(1f, 0f), OcrText()).single().cardId)
        assertEquals("b-4", recognizer.suggest(null, ocr).first().cardId)
        val changedWeights = ScannerBundle.load { name ->
            if (name == "ranking.json") """{"weights":{"visual":4.0,"ocr_name":0.0,"ocr_number":0.0,"ocr_fraction":0.0,"version":1}}""".encodeToByteArray()
            else files.getValue(name)
        }.recognizer
        assertEquals("a-4", changedWeights.suggest(floatArrayOf(1f, 0f), ocr).first().cardId)
    }

    @Test fun nativeTextAndFieldExtraction() {
        assertEquals("pokemon porygon2", normalizedName("Pokémon Porygon²"))
        assertEquals("Glurak", stripPrintedLevel("Glurak Lv. 76"))
        assertEquals(1.0, ocrNameSimilarity("7 Glurak ex YS", "Glurak-ex"))
        val fields = extractFields(listOf(
            OcrLine("BASIS", 1.0, .1, .02),
            OcrLine("Glurak Lv.76", .9, .3, .11),
            OcrLine("120", 1.0, .5, .82),
            OcrLine("Nr. 04/1O2", .8, .2, .95),
        ))
        assertEquals("Glurak", fields.name)
        assertEquals("04/1O2", fields.number)
        assertEquals("4", normalizedNumber(fields.number))
        assertEquals(102, collectorDenominator(fields.number))
        assertEquals("SWSH170", extractCollectorToken("SWSH 170"))
        assertEquals("", extractCollectorToken("120"))
    }

    @Test fun visualIndexDecodesHalfAndRejectsCorruptData() {
        val visual = VisualIndex.decode(listOf("a", "b"), byteArrayOf(0, 0x3c, 0, 0, 0, 0, 0, 0x3c), 2)
        assertEquals(listOf("b", "a"), visual.search(floatArrayOf(0f, 1f), 2).map { it.cardId })
        assertFailsWith<IllegalArgumentException> { VisualIndex.decode(listOf("a"), byteArrayOf(0), 2) }
        assertFailsWith<IllegalArgumentException> { VisualIndex.decode(listOf("a"), byteArrayOf(0, 0x7c), 1) }
        assertTrue(visual.search(floatArrayOf(1f, 0f), 1).first().score == 1.0)
    }
}
