package cardwise.scan.recognition

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

@Serializable
internal data class CatalogueCard(@SerialName("id") val cardId: String, val name: String, val number: String, @SerialName("set_id") val setId: String)

/** Name and collector number read from the card. [setId] is only set if read reliably. */
data class OcrText(
    val name: String = "",
    val number: String = "",
    val setId: String = "",
    val nameConfidence: Double = 0.0,
    val numberConfidence: Double = 0.0,
)

internal data class OcrMatch(val card: CatalogueCard, val similarity: Double, val numberMatch: Boolean)

/** The full German TCGdex catalogue, including cards without reference artwork. */
internal class Catalogue(cards: List<CatalogueCard>, setOfficialCounts: Map<String, Int>) {
    /** Printed set totals (the "102" in "60/102"), from TCGdex set metadata. */
    val setOfficialCounts: Map<String, Int> = setOfficialCounts.filterValues { it > 0 }
    val cards: Map<String, CatalogueCard> = cards.associateBy { it.cardId }
    private val byNumber = LinkedHashMap<String, MutableList<CatalogueCard>>()
    private val byName = LinkedHashMap<String, MutableList<CatalogueCard>>()
    private val nameBigrams = HashMap<String, Set<String>>()
    private val namesByBigram = HashMap<String, MutableSet<String>>()

    init {
        require(cards.all { it.cardId.isNotBlank() && it.setId.isNotBlank() })
        require(this.cards.size == cards.size) { "Duplicate catalogue IDs" }
        for (card in cards) {
            val key = normalizedNumber(card.number)
            if (key.isNotEmpty()) byNumber.getOrPut(key) { ArrayList() }.add(card)
            byName.getOrPut(normalizedName(card.name)) { ArrayList() }.add(card)
        }
        for (key in byName.keys) {
            val grams = bigrams(key)
            nameBigrams[key] = grams
            for (gram in grams) namesByBigram.getOrPut(gram) { HashSet() }.add(key)
        }
    }

    /** Shortlists names by shared letter pairs, so only few names need the expensive comparison. */
    private fun candidateNames(observed: String, maxNames: Int = 160): List<String> {
        val words = observed.split(" ").take(14)
        val spans = HashSet<String>()
        for (width in 1..minOf(5, words.size)) {
            for (i in 0..words.size - width) spans.add(words.subList(i, i + width).joinToString(" "))
        }
        val ranked = HashMap<String, Double>()
        for (span in spans) {
            val grams = bigrams(span)
            if (grams.isEmpty()) continue
            val shared = HashMap<String, Int>()
            for (gram in grams) {
                for (name in namesByBigram[gram].orEmpty()) shared[name] = (shared[name] ?: 0) + 1
            }
            for ((name, overlap) in shared) {
                val score = overlap.toDouble() / maxOf(grams.size, nameBigrams.getValue(name).size)
                if (score > (ranked[name] ?: 0.0)) ranked[name] = score
            }
        }
        return ranked.keys.sortedWith(compareBy<String>({ -ranked.getValue(it) }, { it })).take(maxNames)
    }

    /** Catalogue cards matching the OCR name and number, best first. */
    fun ocrCandidates(ocr: OcrText, limit: Int = 10): List<OcrMatch> {
        val name = normalizedName(stripPrintedLevel(ocr.name))
        var number = normalizedNumber(ocr.number)
        if (name.isEmpty() && number.isEmpty()) return emptyList()
        // Malformed fractions must not silently degrade into bare local IDs.
        val denominator = collectorDenominator(ocr.number)
        if ('/' in ocr.number && denominator == null) number = ""
        val setId = ocr.setId.lowercase()

        fun allowed(card: CatalogueCard) = setId.isEmpty() || card.setId.lowercase() == setId

        val candidates: List<CatalogueCard> = if (number.isNotEmpty()) byNumber[number].orEmpty() else emptyList()
        val matches = ArrayList<OcrMatch>()
        if (candidates.isNotEmpty()) {
            for (card in candidates) {
                if (!allowed(card)) continue
                val score = if (name.isNotEmpty()) ocrNameSimilarity(name, normalizedName(card.name)) else 0.0
                if (name.isNotEmpty() && score < 0.55) continue
                // A contradictory printed set total is kept, but not as a number match.
                val official = setOfficialCounts[card.setId]
                val validNumber = number.isNotEmpty() && (denominator == null || official == null || official == denominator)
                matches.add(OcrMatch(card, score, validNumber))
            }
        } else if (name.isEmpty()) {
            return emptyList()
        }

        // No usable number match: search by name, without claiming a number match.
        if (matches.isEmpty() && name.isNotEmpty()) {
            val minimum = if (number.isNotEmpty() && candidates.isNotEmpty()) 0.70 else 0.55
            for (indexedName in candidateNames(name)) {
                val similarity = ocrNameSimilarity(name, indexedName)
                if (similarity < minimum) continue
                for (card in byName.getValue(indexedName)) {
                    if (allowed(card)) matches.add(OcrMatch(card, similarity, false))
                }
            }
        }
        return matches.sortedWith(
            compareBy<OcrMatch>(
                // A printed fraction with the official set total outranks the same number in other sets.
                { if (denominator != null && setOfficialCounts[it.card.setId] == denominator) 0 else 1 },
                { if (it.numberMatch) 0 else 1 },
                { -it.similarity },
                { it.card.cardId },
            ),
        ).take(limit)
    }

}
