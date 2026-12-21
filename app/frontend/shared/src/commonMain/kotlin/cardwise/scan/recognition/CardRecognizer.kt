package cardwise.scan.recognition

/** What the scanner knows about a card without asking the server. */
data class CardLabel(val id: String, val name: String, val number: String, val setId: String)

/**
 * Combines reference-art similarity and OCR into card suggestions, like the CardHubAI prototype.
 * The image encoder and OCR run on the platform; this class only does the matching and scoring.
 */
class CardRecognizer internal constructor(
    internal val catalogue: Catalogue,
    internal val visualIndex: VisualIndex,
    internal val weights: RankingWeights,
) {
    /**
     * Best [count] suggestions. [embedding] is the encoder output for the card photo (null if the
     * encoder failed), [ocr] the fields read from the card. Same parameters as the Python evaluation:
     * top 20 visual hits, top 30 OCR catalogue matches.
     */
    fun suggest(embedding: FloatArray?, ocr: OcrText, count: Int = 5): List<Suggestion> {
        val visual = embedding?.let { visualIndex.search(it, VISUAL_HITS) }.orEmpty()
        val matches = catalogue.ocrCandidates(ocr, OCR_MATCHES)
        return rankSuggestions(catalogue, visual, ocr, matches, weights, limit = count)
    }

    /** Name, collector number and set of a catalogue card, e.g. for the suggestion list. */
    fun describe(cardId: String): CardLabel? = catalogue.cards[cardId]?.let { CardLabel(it.cardId, it.name, it.number, it.setId) }

    companion object {
        private const val VISUAL_HITS = 20
        private const val OCR_MATCHES = 30
    }
}
