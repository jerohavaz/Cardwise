package cardwise.scan.recognition

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonElement

/** Reads a file relative to the `shared` module directory. */
internal expect fun readModuleFile(path: String): ByteArray

/**
 * Parity fixtures generated from the CardHubAI Python code (src/commonTest/resources/scanner)
 * and the scanner bundle in the app resources.
 */
internal object Fixtures {
    private const val FIXTURES = "src/commonTest/resources/scanner"
    private const val BUNDLE = "build/generated/scannerResources/commonMain/files/scanner"

    fun json(name: String): JsonElement = Json.parseToJsonElement(readModuleFile("$FIXTURES/$name").decodeToString())

    fun bytes(name: String): ByteArray = readModuleFile("$FIXTURES/$name")

    fun floats(name: String): FloatArray {
        val bytes = bytes(name)
        return FloatArray(bytes.size / 4) { i ->
            var bits = 0
            for (b in 3 downTo 0) bits = (bits shl 8) or (bytes[i * 4 + b].toInt() and 0xFF)
            Float.fromBits(bits)
        }
    }

    val catalogue: Catalogue by lazy {
        Catalogue.parse(readModuleFile("$BUNDLE/tcgdex_catalogue.json").decodeToString())
    }

    val weights: RankingWeights by lazy {
        RankingWeights.parse(readModuleFile("$BUNDLE/ranking.json").decodeToString())
    }

    val visualIndex: VisualIndex by lazy {
        VisualIndex.parse(
            readModuleFile("$BUNDLE/cards.json").decodeToString(),
            readModuleFile("$BUNDLE/card_embeddings.f16le"),
        )
    }
}

/** For tests that need the host fixture files: not run on Android devices, only on the JVM and the iOS simulator. */
@OptIn(ExperimentalMultiplatform::class)
@OptionalExpectation
expect annotation class HostOnly()
