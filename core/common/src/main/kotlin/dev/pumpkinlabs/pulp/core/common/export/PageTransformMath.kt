package dev.pumpkinlabs.pulp.core.common.export

/** PDF affine matrix [a b c d e f]: x' = a*u + c*v + e, y' = b*u + d*v + f. */
data class Matrix6(
    val a: Float,
    val b: Float,
    val c: Float,
    val d: Float,
    val e: Float,
    val f: Float,
) {
    fun apply(u: Float, v: Float): Pair<Float, Float> = (a * u + c * v + e) to (b * u + d * v + f)
}

/** Rectangle in raw PDF user space (origin bottom-left, y up). */
data class RawPdfRect(val x: Float, val y: Float, val width: Float, val height: Float)

/**
 * Pure math for mapping an upright overlay image (in displayed page orientation, origin top-left)
 * into a PDF page's raw user space, accounting for the page's /Rotate value and crop box offset.
 * Coordinates are PDF points. Verified by JVM unit tests.
 */
object PageTransformMath {
    fun normalizeRotation(degrees: Int): Int = (((degrees % 360) + 360) % 360) / 90 * 90

    fun displayedSize(rawWidth: Float, rawHeight: Float, rotationDegrees: Int): Pair<Float, Float> =
        if (normalizeRotation(rotationDegrees) in setOf(90, 270)) (rawHeight to rawWidth) else (rawWidth to rawHeight)

    /**
     * Matrix for drawing an image of size displayedWidth x displayedHeight (matching the page's
     * displayed crop box) so it appears upright after the viewer applies /Rotate.
     * The drawImage unit square maps (u right, v up) to raw PDF coordinates.
     */
    fun uprightOverlayMatrix(
        rawWidth: Float,
        rawHeight: Float,
        rotationDegrees: Int,
        lowerLeftX: Float = 0f,
        lowerLeftY: Float = 0f,
    ): Matrix6 = when (normalizeRotation(rotationDegrees)) {
        0 -> Matrix6(rawWidth, 0f, 0f, rawHeight, lowerLeftX, lowerLeftY)
        90 -> Matrix6(0f, rawHeight, -rawWidth, 0f, lowerLeftX + rawWidth, lowerLeftY)
        180 -> Matrix6(-rawWidth, 0f, 0f, rawHeight, lowerLeftX + rawWidth, lowerLeftY)
        270 -> Matrix6(0f, -rawHeight, rawWidth, 0f, lowerLeftX, lowerLeftY + rawHeight)
        else -> error("Unreachable rotation")
    }

    /**
     * Converts a crop rectangle expressed in displayed page coordinates (normalized 0..1,
     * origin top-left) into the raw PDF crop box.
     */
    fun croppedRawRect(
        rawWidth: Float,
        rawHeight: Float,
        rotationDegrees: Int,
        lowerLeftX: Float,
        lowerLeftY: Float,
        crop: NormalizedRect,
    ): RawPdfRect {
        val c = crop.normalized()
        val m = uprightOverlayMatrix(rawWidth, rawHeight, rotationDegrees, lowerLeftX, lowerLeftY)
        // Image unit square v=0 is the bottom of the upright overlay, v=1 is its top.
        val u0 = c.left
        val u1 = c.right
        val v0 = 1f - c.bottom
        val v1 = 1f - c.top
        val corners = listOf(m.apply(u0, v0), m.apply(u1, v0), m.apply(u0, v1), m.apply(u1, v1))
        val minX = corners.minOf { it.first }
        val maxX = corners.maxOf { it.first }
        val minY = corners.minOf { it.second }
        val maxY = corners.maxOf { it.second }
        return RawPdfRect(minX, minY, maxX - minX, maxY - minY)
    }
}
