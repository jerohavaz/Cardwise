package cardwise.scan.recognition

import cardwise.shared.generated.resources.Res
import kotlin.math.sqrt
import kotlin.test.assertEquals
import kotlin.test.assertTrue

private suspend fun golden(name: String): FloatArray {
    val bytes = Res.readBytes("$SCANNER_DIRECTORY/$name")
    require(bytes.size % 4 == 0)
    return FloatArray(bytes.size / 4) { i ->
        Float.fromBits((0..3).fold(0) { bits, j ->
            bits or ((bytes[i * 4 + j].toInt() and 255) shl (8 * j))
        })
    }
}

internal suspend fun assertEncoderGolden(platform: ScannerPlatform, minCosine: Double) {
    val bundle = ScannerBundle.load()
    val input = golden("golden_input.f32le")
    val expected = golden("golden_embedding.f32le")
    assertEquals(bundle.preprocess.inputShape.reduce(Int::times), input.size)
    val encoder = platform.openEncoder(bundle.preprocess)
    try {
        val actual = encoder.encode(input)
        assertEquals(bundle.preprocess.dimensions, actual.size)
        assertEquals(expected.size, actual.size)
        val dot = actual.indices.sumOf { actual[it].toDouble() * expected[it] }
        val normA = sqrt(actual.sumOf { it.toDouble() * it })
        val normB = sqrt(expected.sumOf { it.toDouble() * it })
        assertTrue(dot / (normA * normB) >= minCosine, "Encoder disagrees with exported golden vector")
        assertTrue(kotlin.math.abs(normA - 1.0) < .01)
    } finally {
        encoder.close()
    }
}
