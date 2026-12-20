package dev.pumpkinlabs.pulp.core.common.reader

/**
 * Pure 4x5 color-matrix definitions for comfort page filters. The Android reader applies these to
 * rendered PDF page bitmaps only (annotation colors stay true to the user's palette).
 */
object PageColorFilters {
    const val NONE = "NONE"
    const val NIGHT = "NIGHT"
    const val INVERT = "INVERT"
    const val GRAYSCALE = "GRAYSCALE"
    const val SEPIA = "SEPIA"

    val options: List<String> = listOf(NONE, NIGHT, INVERT, GRAYSCALE, SEPIA)

    fun normalize(name: String?): String =
        name?.uppercase()?.takeIf { it in options } ?: NONE

    /** Returns a 20-float row-major 4x5 ColorMatrix, or null for the identity filter. */
    fun matrixFor(name: String?): FloatArray? = when (normalize(name)) {
        NIGHT -> floatArrayOf(
            -0.85f, 0f, 0f, 0f, 220f,
            0f, -0.85f, 0f, 0f, 214f,
            0f, 0f, -0.80f, 0f, 204f,
            0f, 0f, 0f, 1f, 0f,
        )
        INVERT -> floatArrayOf(
            -1f, 0f, 0f, 0f, 255f,
            0f, -1f, 0f, 0f, 255f,
            0f, 0f, -1f, 0f, 255f,
            0f, 0f, 0f, 1f, 0f,
        )
        GRAYSCALE -> floatArrayOf(
            0.299f, 0.587f, 0.114f, 0f, 0f,
            0.299f, 0.587f, 0.114f, 0f, 0f,
            0.299f, 0.587f, 0.114f, 0f, 0f,
            0f, 0f, 0f, 1f, 0f,
        )
        SEPIA -> floatArrayOf(
            0.393f, 0.769f, 0.189f, 0f, 0f,
            0.349f, 0.686f, 0.168f, 0f, 0f,
            0.272f, 0.534f, 0.131f, 0f, 0f,
            0f, 0f, 0f, 1f, 0f,
        )
        else -> null
    }

    /** Applies the filter to an RGB triple (0..255) for host tests. */
    fun applyRgb(name: String?, r: Int, g: Int, b: Int): Triple<Int, Int, Int> {
        val m = matrixFor(name) ?: return Triple(r, g, b)
        fun channel(row: Int): Int {
            val value = m[row * 5] * r + m[row * 5 + 1] * g + m[row * 5 + 2] * b + m[row * 5 + 4]
            return value.toInt().coerceIn(0, 255)
        }
        return Triple(channel(0), channel(1), channel(2))
    }
}
