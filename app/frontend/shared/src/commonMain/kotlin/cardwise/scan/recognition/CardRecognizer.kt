package cardwise.scan.recognition

import cardwise.shared.generated.resources.Res
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.IO
import kotlinx.coroutines.withContext

/** What the scanner knows about a card without asking the server. */
data class CardLabel(val name: String, val number: String, val setId: String)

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
    fun describe(cardId: String): CardLabel? = catalogue.cards[cardId]?.let { CardLabel(it.name, it.number, it.setId) }

    companion object {
        private const val VISUAL_HITS = 20
        private const val OCR_MATCHES = 30
        private const val DIRECTORY = "files/scanner"

        /** Loads the scanner bundle from the app resources (about 15 MB, takes a moment). */
        suspend fun load(): CardRecognizer = withContext(Dispatchers.IO) {
            val catalogue = Catalogue.parse(Res.readBytes("$DIRECTORY/tcgdex_catalogue.json").decodeToString())
            val index = VisualIndex.parse(
                Res.readBytes("$DIRECTORY/cards.json").decodeToString(),
                Res.readBytes("$DIRECTORY/card_embeddings.f16le"),
            )
            val weights = RankingWeights.parse(Res.readBytes("$DIRECTORY/ranking.json").decodeToString())
            CardRecognizer(catalogue, index, weights)
        }
    }
}
