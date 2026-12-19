package cardwise.scan.recognition

import kotlin.math.ceil

// Port of cardscan.data.preprocess: PIL bicubic resize to an exact square, /255, ImageNet mean/std, NCHW.
// The resize reproduces Pillow's fixed-point implementation (libImaging/Resample.c) bit for bit,
// so the encoder sees the same pixels as in the Python evaluation.

internal object ImagePreprocessing {
    const val SIZE = 224
    private val MEAN = floatArrayOf(0.485f, 0.456f, 0.406f)
    private val STD = floatArrayOf(0.229f, 0.224f, 0.225f)

    private const val PRECISION_BITS = 32 - 8 - 2
    private const val SUPPORT = 2.0

    /** Encoder input `pixel_values` [1, 3, 224, 224] from packed 0xAARRGGBB pixels (alpha ignored). */
    fun encoderInput(argb: IntArray, width: Int, height: Int): FloatArray {
        require(argb.size == width * height) { "Pixel count does not match the image size" }
        return encoderInput(width, height) { y, row -> argb.copyInto(row, 0, y * width, (y + 1) * width) }
    }

    /**
     * Encoder input from an image read row by row ([readRow] fills one row of 0xAARRGGBB pixels).
     * Camera photos have up to 50 megapixels; this never holds the whole photo in memory.
     */
    fun encoderInput(width: Int, height: Int, readRow: (y: Int, row: IntArray) -> Unit): FloatArray {
        val rgb = resizeBicubic(width, height, SIZE, SIZE, readRow)
        val plane = SIZE * SIZE
        val out = FloatArray(3 * plane)
        for (i in 0 until plane) {
            for (c in 0 until 3) {
                val value = (rgb[i * 3 + c].toInt() and 0xFF) / 255f
                out[c * plane + i] = (value - MEAN[c]) / STD[c]
            }
        }
        return out
    }

    /** Pillow `Image.resize((outWidth, outHeight), BICUBIC)` for RGB. Returns interleaved RGB bytes. */
    fun resizeBicubic(argb: IntArray, width: Int, height: Int, outWidth: Int, outHeight: Int): ByteArray {
        require(argb.size == width * height) { "Pixel count does not match the image size" }
        return resizeBicubic(width, height, outWidth, outHeight) { y, row ->
            argb.copyInto(row, 0, y * width, (y + 1) * width)
        }
    }

    private fun resizeBicubic(
        width: Int,
        height: Int,
        outWidth: Int,
        outHeight: Int,
        readRow: (y: Int, row: IntArray) -> Unit,
    ): ByteArray {
        val horizontal = Coefficients(width, outWidth)
        val vertical = Coefficients(height, outHeight)
        val row = IntArray(width)

        // Horizontal pass first, only over the rows the vertical pass reads (as Pillow does).
        // Without horizontal scaling, the rows are copied unchanged.
        val first = if (outWidth != width) vertical.bounds[0] else 0
        val rows = if (outWidth != width) {
            vertical.bounds[(outHeight - 1) * 2] + vertical.bounds[(outHeight - 1) * 2 + 1] - first
        } else {
            height
        }
        val image = ByteArray(outWidth * rows * 3)
        for (y in 0 until rows) {
            readRow(y + first, row)
            for (x in 0 until outWidth) {
                val o = (y * outWidth + x) * 3
                if (outWidth == width) {
                    val pixel = row[x]
                    image[o] = (pixel shr 16).toByte()
                    image[o + 1] = (pixel shr 8).toByte()
                    image[o + 2] = pixel.toByte()
                    continue
                }
                val xmin = horizontal.bounds[x * 2]
                val count = horizontal.bounds[x * 2 + 1]
                val k = x * horizontal.size
                var s0 = 1 shl (PRECISION_BITS - 1)
                var s1 = s0
                var s2 = s0
                for (j in 0 until count) {
                    val pixel = row[xmin + j]
                    val w = horizontal.weights[k + j]
                    s0 += ((pixel shr 16) and 0xFF) * w
                    s1 += ((pixel shr 8) and 0xFF) * w
                    s2 += (pixel and 0xFF) * w
                }
                image[o] = clip8(s0)
                image[o + 1] = clip8(s1)
                image[o + 2] = clip8(s2)
            }
        }
        if (outHeight == height) return image

        val out = ByteArray(outWidth * outHeight * 3)
        for (y in 0 until outHeight) {
            val ymin = vertical.bounds[y * 2] - first
            val count = vertical.bounds[y * 2 + 1]
            val k = y * vertical.size
            for (x in 0 until outWidth) {
                var s0 = 1 shl (PRECISION_BITS - 1)
                var s1 = s0
                var s2 = s0
                for (j in 0 until count) {
                    val p = ((ymin + j) * outWidth + x) * 3
                    val w = vertical.weights[k + j]
                    s0 += (image[p].toInt() and 0xFF) * w
                    s1 += (image[p + 1].toInt() and 0xFF) * w
                    s2 += (image[p + 2].toInt() and 0xFF) * w
                }
                val o = (y * outWidth + x) * 3
                out[o] = clip8(s0)
                out[o + 1] = clip8(s1)
                out[o + 2] = clip8(s2)
            }
        }
        return out
    }

    private fun clip8(value: Int): Byte = (value shr PRECISION_BITS).coerceIn(0, 255).toByte()

    private fun bicubic(value: Double): Double {
        val a = -0.5
        val x = if (value < 0.0) -value else value
        if (x < 1.0) return ((a + 2.0) * x - (a + 3.0)) * x * x + 1
        if (x < 2.0) return (((x - 5) * x + 8) * x - 4) * a
        return 0.0
    }

    /** precompute_coeffs + normalize_coeffs_8bpc for the full input range. */
    private class Coefficients(inSize: Int, outSize: Int) {
        val size: Int
        val bounds = IntArray(outSize * 2)
        val weights: IntArray

        init {
            val scale = inSize.toFloat().toDouble() / outSize
            val filterScale = if (scale < 1.0) 1.0 else scale
            val support = SUPPORT * filterScale
            size = ceil(support).toInt() * 2 + 1
            weights = IntArray(outSize * size)
            val kernel = DoubleArray(size)
            for (xx in 0 until outSize) {
                val center = (xx + 0.5) * scale
                val ss = 1.0 / filterScale
                val xmin = maxOf(0, (center - support + 0.5).toInt())
                val xmax = minOf(inSize, (center + support + 0.5).toInt()) - xmin
                var total = 0.0
                for (x in 0 until xmax) {
                    val w = bicubic(((x + xmin) - center + 0.5) * ss)
                    kernel[x] = w
                    total += w
                }
                for (x in 0 until xmax) {
                    val w = if (total != 0.0) kernel[x] / total else kernel[x]
                    weights[xx * size + x] =
                        if (w < 0) (-0.5 + w * (1 shl PRECISION_BITS)).toInt() else (0.5 + w * (1 shl PRECISION_BITS)).toInt()
                }
                bounds[xx * 2] = xmin
                bounds[xx * 2 + 1] = xmax
            }
        }
    }
}
