package dev.pumpkinlabs.pulp.core.ui.components

import androidx.compose.ui.graphics.ColorMatrix
import dev.pumpkinlabs.pulp.core.data.PageFilterName

/** Colour matrices for the reader's page comfort filters, with smooth interpolation. */
object PageFilters {
    private val identity = floatArrayOf(
        1f, 0f, 0f, 0f, 0f,
        0f, 1f, 0f, 0f, 0f,
        0f, 0f, 1f, 0f, 0f,
        0f, 0f, 0f, 1f, 0f,
    )

    private val nightSoft = floatArrayOf(
        0.86f, 0f, 0f, 0f, 6f,
        0f, 0.80f, 0f, 0f, 4f,
        0f, 0f, 0.70f, 0f, 2f,
        0f, 0f, 0f, 1f, 0f,
    )

    private val invert = floatArrayOf(
        -1f, 0f, 0f, 0f, 255f,
        0f, -1f, 0f, 0f, 255f,
        0f, 0f, -1f, 0f, 255f,
        0f, 0f, 0f, 1f, 0f,
    )

    private val grayscale = floatArrayOf(
        0.299f, 0.587f, 0.114f, 0f, 0f,
        0.299f, 0.587f, 0.114f, 0f, 0f,
        0.299f, 0.587f, 0.114f, 0f, 0f,
        0f, 0f, 0f, 1f, 0f,
    )

    private val sepia = floatArrayOf(
        0.393f, 0.769f, 0.189f, 0f, 0f,
        0.349f, 0.686f, 0.168f, 0f, 0f,
        0.272f, 0.534f, 0.131f, 0f, 0f,
        0f, 0f, 0f, 1f, 0f,
    )

    fun matrix(filter: PageFilterName): FloatArray = when (filter) {
        PageFilterName.NORMAL -> identity
        PageFilterName.NIGHT_SOFT -> nightSoft
        PageFilterName.INVERT -> invert
        PageFilterName.GRAYSCALE -> grayscale
        PageFilterName.SEPIA -> sepia
    }.copyOf()

    /** Element-wise interpolation between two 4x5 colour matrices. */
    fun lerp(from: FloatArray, to: FloatArray, t: Float): FloatArray {
        val clamped = t.coerceIn(0f, 1f)
        return FloatArray(20) { i -> from[i] + (to[i] - from[i]) * clamped }
    }

    fun matrixFor(from: PageFilterName, to: PageFilterName, t: Float): FloatArray = lerp(matrix(from), matrix(to), t)

    fun compose(filter: PageFilterName): ColorMatrix = ColorMatrix(matrix(filter))
}
