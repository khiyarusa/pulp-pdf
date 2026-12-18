package dev.pumpkinlabs.pulp.core.common.reader

import dev.pumpkinlabs.pulp.core.common.model.PageBox

/**
 * Converts between PDF user space (origin bottom-left of the crop box, y-up) as used by PDFium
 * text/link APIs and Pulp's base display space (origin top-left, y-down, intrinsic page rotation
 * applied). Derived from PDFium's `CPDF_Page::GetDisplayMatrixForFloatRect`/`page_matrix_`.
 *
 * [left], [bottom], [right], [top] are the page's bounding box (crop box intersected with media
 * box) in PDF user space, with `top > bottom`.
 */
class PdfPageDisplayTransform(
    val left: Float,
    val bottom: Float,
    val right: Float,
    val top: Float,
    val rotationQuarterTurns: Int,
) {
    private val rot = ((rotationQuarterTurns % 4) + 4) % 4

    /** Displayed page width/height in points after intrinsic rotation. */
    val displayWidth: Float get() = if (rot % 2 == 0) right - left else top - bottom
    val displayHeight: Float get() = if (rot % 2 == 0) top - bottom else right - left

    fun userToDisplay(x: Float, y: Float): Pair<Float, Float> = when (rot) {
        0 -> (x - left) to (top - y)
        1 -> (y - bottom) to (x - left)
        2 -> (right - x) to (y - bottom)
        else -> (top - y) to (right - x)
    }

    fun displayToUser(x: Float, y: Float): Pair<Float, Float> = when (rot) {
        0 -> (x + left) to (top - y)
        1 -> (y + left) to (x + bottom)
        2 -> (right - x) to (y + bottom)
        else -> (right - y) to (top - x)
    }

    /**
     * Converts a rectangle expressed in PDF user-space coordinates. Arguments are normalized
     * (any corner ordering) before rotation and returned in top-left display coordinates.
     */
    fun userRectToDisplay(x1: Float, y1: Float, x2: Float, y2: Float): PageBox {
        val lx = minOf(x1, x2)
        val rx = maxOf(x1, x2)
        val by = minOf(y1, y2)
        val ty = maxOf(y1, y2)
        val corners = listOf(
            userToDisplay(lx, by),
            userToDisplay(rx, by),
            userToDisplay(rx, ty),
            userToDisplay(lx, ty),
        )
        return PageBox(
            left = corners.minOf { it.first },
            top = corners.minOf { it.second },
            right = corners.maxOf { it.first },
            bottom = corners.maxOf { it.second },
        ).normalized()
    }
}

object PdfPageDisplayTransforms {
    /**
     * Builds a transform from PDFium RectF values. PDFium returns `FS_RECTF` values as
     * (left, top, right, bottom) where top is the geometric top in PDF (larger y); this helper
     * normalizes defensively so callers do not depend on that ordering.
     */
    fun fromPdfiumBox(
        rectLeft: Float,
        rectTopField: Float,
        rectRight: Float,
        rectBottomField: Float,
        rotationQuarterTurns: Int,
        fallbackWidthPt: Float = 595f,
        fallbackHeightPt: Float = 842f,
    ): PdfPageDisplayTransform {
        var l = minOf(rectLeft, rectRight)
        var r = maxOf(rectLeft, rectRight)
        var b = minOf(rectTopField, rectBottomField)
        var t = maxOf(rectTopField, rectBottomField)
        if (!(r > l && t > b)) {
            val rot = ((rotationQuarterTurns % 4) + 4) % 4
            val pw = fallbackWidthPt.coerceAtLeast(1f)
            val ph = fallbackHeightPt.coerceAtLeast(1f)
            // Fallback dimensions are display-oriented; convert back to unrotated user space.
            val userW = if (rot % 2 == 0) pw else ph
            val userH = if (rot % 2 == 0) ph else pw
            l = 0f
            b = 0f
            r = userW
            t = userH
        }
        return PdfPageDisplayTransform(l, b, r, t, rotationQuarterTurns)
    }
}
