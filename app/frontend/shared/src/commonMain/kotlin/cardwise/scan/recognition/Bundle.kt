package cardwise.scan.recognition

import cardwise.shared.generated.resources.Res
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

internal const val SCANNER_DIRECTORY = "files/scanner"
internal val scannerJson = Json { ignoreUnknownKeys = true }

@Serializable
internal data class ScannerManifest(
    val format: String, val language: String,
    @SerialName("model_sha256") val checkpoint: String,
    @SerialName("onnx_opset") val opset: Int,
    @SerialName("reference_count") val references: Int,
    @SerialName("catalogue_count") val catalogueCount: Int,
    val dimensions: Int, val ranking: String,
    val coreml: String? = null,
)

@Serializable
internal data class IndexManifest(
    val format: String, val language: String,
    @SerialName("model_sha256") val checkpoint: String,
    val count: Int, val dimensions: Int, val dtype: String, val layout: String,
    @SerialName("image_size") val imageSize: Int,
)

@Serializable
internal data class PreprocessSpec(
    @SerialName("input_name") val inputName: String,
    @SerialName("output_name") val outputName: String,
    @SerialName("input_shape") val inputShape: List<Int>,
    @SerialName("output_shape") val outputShape: List<Int>,
    @SerialName("input_dtype") val inputDtype: String,
    @SerialName("output_dtype") val outputDtype: String,
    @SerialName("channel_order") val channelOrder: String,
    val layout: String, val resize: String,
    @SerialName("pixel_scale") val pixelScale: String,
    val mean: List<Float>, val std: List<Float>,
    @SerialName("output_l2_normalized") val normalized: Boolean,
    val opset: Int,
    @SerialName("checkpoint_sha256") val checkpoint: String,
) {
    val size get() = inputShape[2]
    val dimensions get() = outputShape[1]
}

@Serializable
internal data class CataloguePayload(
    val format: String, val language: String, val cards: List<CatalogueCard>,
    @SerialName("set_official_counts") val officialCounts: Map<String, Int> = emptyMap(),
    @SerialName("excluded_card_ids") val excludedIds: List<String> = emptyList(),
)
@Serializable
internal data class ReferenceCard(val id: String)
@Serializable
internal data class RankingProfile(val weights: RankingWeights)

internal data class ScannerBundle(val manifest: ScannerManifest, val preprocess: PreprocessSpec, val recognizer: CardRecognizer) {
    companion object {
        suspend fun load(read: suspend (String) -> ByteArray = { Res.readBytes("$SCANNER_DIRECTORY/$it") }): ScannerBundle {
            suspend fun json(name: String) = read(name).decodeToString()
            val manifest = scannerJson.decodeFromString<ScannerManifest>(json("scanner_manifest.json"))
            val index = scannerJson.decodeFromString<IndexManifest>(json("index_manifest.json"))
            val spec = scannerJson.decodeFromString<PreprocessSpec>(json("preprocess.json"))
            validateContract(manifest, index, spec)
            val payload = scannerJson.decodeFromString<CataloguePayload>(json("tcgdex_catalogue.json"))
            require(payload.format == "cardscan-tcgdex-catalogue-v1" && payload.language == manifest.language)
            require(payload.cards.size == manifest.catalogueCount)
            val catalogue = Catalogue(payload.cards, payload.officialCounts)
            require(payload.excludedIds.none { it in catalogue.cards }) { "Excluded cards present in catalogue" }
            val ids = scannerJson.decodeFromString<List<ReferenceCard>>(json("cards.json")).map { it.id }
            require(ids.size == index.count && ids.toSet().size == ids.size && ids.all { it in catalogue.cards })
            val visual = VisualIndex.decode(ids, read("card_embeddings.f16le"), index.dimensions)
            val weights = scannerJson.decodeFromString<RankingProfile>(json(manifest.ranking)).weights
            return ScannerBundle(manifest, spec, CardRecognizer(catalogue, visual, weights))
        }
    }
}

internal fun validateContract(manifest: ScannerManifest, index: IndexManifest, spec: PreprocessSpec) {
    require(manifest.format == "cardscan-scanner-bundle-v1" && index.format == "cardscan-index-v1")
    require(manifest.language == index.language && manifest.language.isNotBlank())
    require(manifest.checkpoint.matches(Regex("[a-fA-F0-9]{64}")))
    require(manifest.checkpoint == index.checkpoint && index.checkpoint == spec.checkpoint) {
        "Scanner model, preprocessing and index come from different checkpoints"
    }
    require(manifest.opset == spec.opset)
    require(manifest.references == index.count && manifest.dimensions == index.dimensions)
    require(index.count > 0 && index.dimensions > 0 && index.imageSize > 0 && manifest.catalogueCount >= index.count)
    require(index.dtype == "float16-le" && index.layout == "row-major")
    require(manifest.ranking == "ranking.json")
    require(spec.inputShape == listOf(1, 3, index.imageSize, index.imageSize))
    require(spec.outputShape == listOf(1, index.dimensions))
    require(spec.inputName == "pixel_values" && spec.outputName == "embedding")
    require(spec.inputDtype == "float32" && spec.outputDtype == "float32" && spec.normalized)
    require(spec.channelOrder == "RGB" && spec.layout == "NCHW")
    require(spec.resize == "direct-square-bicubic" && spec.pixelScale == "divide_by_255")
    require(spec.mean.size == 3 && spec.mean.all { it.isFinite() })
    require(spec.std.size == 3 && spec.std.all { it.isFinite() && it > 0 })
}
