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
        val rgb = resizeBicubic(argb, width, height, SIZE, SIZE)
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
        val horizontal = Coefficients(width, outWidth)
        val vertical = Coefficients(height, outHeight)
        val src = ByteArray(width * height * 3)
        for (i in argb.indices) {
            val pixel = argb[i]
            src[i * 3] = (pixel shr 16).toByte()
            src[i * 3 + 1] = (pixel shr 8).toByte()
            src[i * 3 + 2] = pixel.toByte()
        }

        // Horizontal pass first, only over the rows the vertical pass reads.
        var image = src
        var imageWidth = width
        var rowOffset = 0
        var rows = height
        if (outWidth != width) {
            val first = vertical.bounds[0]
            val last = vertical.bounds[(outHeight - 1) * 2] + vertical.bounds[(outHeight - 1) * 2 + 1]
            rows = last - first
            val temp = ByteArray(outWidth * rows * 3)
            for (y in 0 until rows) {
                val inRow = (y + first) * width * 3
                for (x in 0 until outWidth) {
                    val xmin = horizontal.bounds[x * 2]
                    val count = horizontal.bounds[x * 2 + 1]
                    val k = x * horizontal.size
                    var s0 = 1 shl (PRECISION_BITS - 1)
                    var s1 = s0
                    var s2 = s0
                    for (j in 0 until count) {
                        val p = inRow + (xmin + j) * 3
                        val w = horizontal.weights[k + j]
                        s0 += (src[p].toInt() and 0xFF) * w
                        s1 += (src[p + 1].toInt() and 0xFF) * w
                        s2 += (src[p + 2].toInt() and 0xFF) * w
                    }
                    val o = (y * outWidth + x) * 3
                    temp[o] = clip8(s0)
                    temp[o + 1] = clip8(s1)
                    temp[o + 2] = clip8(s2)
                }
            }
            image = temp
            imageWidth = outWidth
            rowOffset = first
        }
        if (outHeight == height && rows == height) return image

        val out = ByteArray(outWidth * outHeight * 3)
        for (y in 0 until outHeight) {
            val ymin = vertical.bounds[y * 2] - rowOffset
            val count = vertical.bounds[y * 2 + 1]
            val k = y * vertical.size
            for (x in 0 until outWidth) {
                var s0 = 1 shl (PRECISION_BITS - 1)
                var s1 = s0
                var s2 = s0
                for (j in 0 until count) {
                    val p = ((ymin + j) * imageWidth + x) * 3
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
