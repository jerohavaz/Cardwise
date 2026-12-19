package cardwise.scan.recognition

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonObject
import kotlin.math.max
import kotlin.math.min

// Port of rank_suggestions in CardHubAI cardscan/hybrid_ranking.py.
// Scores are ranking signals, not probabilities. Suggestions always need user confirmation.

internal data class RankingWeights(
    val visual: Double = 1.0,
    val ocrName: Double = 0.55,
    val ocrNumber: Double = 1.4,
    val ocrFraction: Double = 0.9,
) {
    init {
        for (value in listOf(visual, ocrName, ocrNumber, ocrFraction)) {
            require(value.isFinite() && value >= 0) { "Ranking weights must be nonnegative finite numbers" }
        }
    }

    companion object {
        /** Reads `ranking.json` from the scanner bundle. */
        fun parse(json: String): RankingWeights {
            val payload = Json.parseToJsonElement(json).jsonObject
            val values = payload["weights"] as? JsonObject ?: payload
            fun weight(key: String, default: Double) =
                (values[key] as? JsonPrimitive)?.takeIf { !it.isString }?.doubleOrNull ?: default
            val version = (values["version"] as? JsonPrimitive)?.intOrNull ?: 1
            require(version == 1) { "Unsupported ranking profile version: $version" }
            return RankingWeights(
                visual = weight("visual", 1.0),
                ocrName = weight("ocr_name", 0.55),
                ocrNumber = weight("ocr_number", 1.4),
                ocrFraction = weight("ocr_fraction", 0.9),
            )
        }
    }
}

/** A reference-art hit: cosine similarity, not a probability. */
internal data class VisualMatch(val cardId: String, val score: Double)

enum class SuggestionSource { Vision, Ocr, VisionAndOcr }

/** One suggested catalogue card. [score] is unrounded; Python rounds to 6 places only for output. */
data class Suggestion(
    val cardId: String,
    val score: Double,
    val visualRank: Int?,
    val visualSimilarity: Double?,
    val ocrNameSimilarity: Double?,
    val ocrNumberMatch: Boolean,
    val ocrFractionMatch: Boolean,
    val source: SuggestionSource,
)

/** Distinct exact card IDs sorted by joint visual and OCR evidence. Visual hits must be similarity-sorted. */
internal fun rankSuggestions(
    catalogue: Catalogue,
    visual: List<VisualMatch>,
    ocr: OcrText,
    ocrMatches: List<OcrMatch>? = null,
    weights: RankingWeights = RankingWeights(),
    limit: Int = 20,
): List<Suggestion> {
    require(limit >= 1) { "Suggestion limit must be positive" }
    val matches = ocrMatches ?: catalogue.ocrCandidates(ocr)
    val items = LinkedHashMap<String, Suggestion>()
    visual.forEachIndexed { i, match ->
        if (match.cardId !in catalogue.cards || match.cardId in items) return@forEachIndexed
        items[match.cardId] = Suggestion(
            cardId = match.cardId,
            score = weights.visual / (1 + .20 * i),
            visualRank = i + 1,
            visualSimilarity = match.score,
            ocrNameSimilarity = null,
            ocrNumberMatch = false,
            ocrFractionMatch = false,
            source = SuggestionSource.Vision,
        )
    }
    val fraction = collectorDenominator(ocr.number)
    val hasName = ocr.name.isNotEmpty()
    // Low OCR confidence softens evidence; it never blocks all matches.
    val confidence = (min(1.0, max(0.0, ocr.nameConfidence)) + min(1.0, max(0.0, ocr.numberConfidence))) / 2
    val reliability = .5 + .5 * confidence
    for ((card, similarity, numberMatch) in matches) {
        if (card.cardId !in catalogue.cards) continue
        val item = items.getOrPut(card.cardId) {
            Suggestion(card.cardId, 0.0, null, null, null, false, false, SuggestionSource.Ocr)
        }
        val strongName = similarity >= .75 && hasName
        // A matching number alone is ambiguous across sets; it needs name evidence for a real boost.
        val namePart = if (hasName) weights.ocrName * similarity else 0.0
        val numberPart = if (numberMatch && strongName) weights.ocrNumber * max(0.0, similarity) else 0.0
        val official = catalogue.setOfficialCounts[card.setId]
        val fractionOk = fraction != null && official == fraction && numberMatch
        val fractionPart = if (fractionOk && strongName) weights.ocrFraction * similarity else 0.0
        items[card.cardId] = item.copy(
            score = item.score + reliability * (namePart + numberPart + fractionPart),
            ocrNameSimilarity = similarity,
            ocrNumberMatch = numberMatch,
            ocrFractionMatch = fractionOk,
            source = if (item.visualRank != null) SuggestionSource.VisionAndOcr else item.source,
        )
    }
    return items.values.sortedWith(
        compareBy<Suggestion>(
            { -it.score },
            { it.visualRank == null },
            { it.visualRank ?: 1_000_000_000 },
            { it.cardId },
        ),
    ).take(limit)
}
