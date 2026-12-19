package cardwise.scan.recognition

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive

// Port of retrieve() in CardHubAI cardscan/evaluation.py for a single query.

/** Reference-art embeddings (fp16, L2-normalized), searched by cosine similarity. */
internal class VisualIndex(private val ids: List<String>, private val embeddings: FloatArray, val dimension: Int = 384) {
    init {
        require(embeddings.size == ids.size * dimension) { "Embedding count does not match reference IDs" }
    }

    /** Best [k] references for an L2-normalized [query], highest similarity first. */
    fun search(query: FloatArray, k: Int = 20): List<VisualMatch> {
        require(query.size == dimension) { "Query has ${query.size} values, expected $dimension" }
        val count = minOf(k, ids.size)
        val scores = FloatArray(ids.size)
        for (row in ids.indices) {
            var sum = 0f
            val offset = row * dimension
            for (i in 0 until dimension) sum += embeddings[offset + i] * query[i]
            scores[row] = sum
        }
        // Partial selection keeps this cheap: ~15k rows, top 20.
        val best = IntArray(count) { -1 }
        for (row in scores.indices) {
            val score = scores[row]
            var position = count
            while (position > 0 && (best[position - 1] < 0 || scores[best[position - 1]] < score)) position--
            if (position >= count) continue
            for (j in count - 1 downTo position + 1) best[j] = best[j - 1]
            best[position] = row
        }
        return best.map { VisualMatch(ids[it], scores[it].toDouble()) }
    }

    companion object {
        /** Reads `cards.json` (reference order) and `card_embeddings.f16le` from the scanner bundle. */
        fun parse(cardsJson: String, embeddings: ByteArray, dimension: Int = 384): VisualIndex {
            val ids = Json.parseToJsonElement(cardsJson).jsonArray.map { it.jsonObject.getValue("id").jsonPrimitive.content }
            require(embeddings.size % 2 == 0) { "Truncated fp16 embeddings" }
            val values = FloatArray(embeddings.size / 2) { i ->
                val bits = (embeddings[2 * i].toInt() and 0xFF) or ((embeddings[2 * i + 1].toInt() and 0xFF) shl 8)
                halfToFloat(bits)
            }
            return VisualIndex(ids, values, dimension)
        }

        /** IEEE 754 binary16 to binary32 (exact). */
        fun halfToFloat(bits: Int): Float {
            val sign = (bits and 0x8000) shl 16
            val exponent = (bits shr 10) and 0x1F
            val mantissa = bits and 0x3FF
            val result = when {
                exponent == 0x1F -> sign or 0x7F800000 or (mantissa shl 13)
                exponent != 0 -> sign or ((exponent + 112) shl 23) or (mantissa shl 13)
                mantissa == 0 -> sign
                else -> {
                    // Subnormal half: normalize the mantissa.
                    var e = 113
                    var m = mantissa
                    while (m and 0x400 == 0) {
                        m = m shl 1
                        e--
                    }
                    sign or (e shl 23) or ((m and 0x3FF) shl 13)
                }
            }
            return Float.fromBits(result)
        }
    }
}
