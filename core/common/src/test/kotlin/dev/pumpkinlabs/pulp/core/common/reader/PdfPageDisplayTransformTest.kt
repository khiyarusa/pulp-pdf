package dev.pumpkinlabs.pulp.core.common.reader

import org.junit.Assert.assertEquals
import org.junit.Test

class PdfPageDisplayTransformTest {
    private val box = PdfPageDisplayTransform(left = 10f, bottom = 20f, right = 610f, top = 820f, rotationQuarterTurns = 0)

    @Test
    fun rotationZeroFlipsYAndOffsetsCropBox() {
        assertEquals(0f to 0f, box.userToDisplay(10f, 820f))
        assertEquals(600f to 800f, box.userToDisplay(610f, 20f))
        val (ux, uy) = box.userToDisplay(110f, 700f)
        assertEquals(100f, ux, 0.001f)
        assertEquals(120f, uy, 0.001f)
        assertEquals(110f to 700f, box.displayToUser(ux, uy))
    }

    @Test
    fun quarterTurnsRoundTripAllCorners() {
        for (rot in 0..3) {
            val t = PdfPageDisplayTransform(10f, 20f, 610f, 820f, rot)
            val displayW = if (rot % 2 == 0) 600f else 800f
            val displayH = if (rot % 2 == 0) 800f else 600f
            val corners = listOf(10f to 20f, 610f to 20f, 610f to 820f, 10f to 820f)
            val displayed = corners.map { t.userToDisplay(it.first, it.second) }
            assertEquals(displayW, displayed.maxOf { it.first } - displayed.minOf { it.first }, 0.01f)
            assertEquals(displayH, displayed.maxOf { it.second } - displayed.minOf { it.second }, 0.01f)
            for ((x, y) in corners) {
                val (dx, dy) = t.userToDisplay(x, y)
                val (ux, uy) = t.displayToUser(dx, dy)
                assertEquals(x, ux, 0.001f)
                assertEquals(y, uy, 0.001f)
            }
            // Every rotation maps a user point inside the box to inside displayed dimensions.
            val (dx, dy) = t.userToDisplay(250f, 400f)
            assert(dx in 0f..displayW && dy in 0f..displayH)
        }
    }

    @Test
    fun knownClockwiseRotationCornerMapping() {
        // Rotate 90° clockwise: original display corners map bottom-left -> top-left.
        val r1 = PdfPageDisplayTransform(0f, 0f, 600f, 800f, 1)
        assertEquals(0f to 0f, r1.userToDisplay(0f, 0f))
        assertEquals(800f to 0f, r1.userToDisplay(0f, 800f))
        assertEquals(0f to 600f, r1.userToDisplay(600f, 0f))
        // Rotate 180°: top-left becomes bottom-right.
        val r2 = PdfPageDisplayTransform(0f, 0f, 600f, 800f, 2)
        assertEquals(600f to 800f, r2.userToDisplay(0f, 800f))
        // Rotate 270° clockwise: top-left becomes bottom-left.
        val r3 = PdfPageDisplayTransform(0f, 0f, 600f, 800f, 3)
        assertEquals(0f to 600f, r3.userToDisplay(0f, 800f))
    }

    @Test
    fun userRectBecomesTopLeftNormalizedBox() {
        val t = PdfPageDisplayTransform(0f, 0f, 600f, 800f, 0)
        val rect = t.userRectToDisplay(100f, 700f, 300f, 650f)
        assertEquals(100f, rect.left, 0.001f)
        assertEquals(100f, rect.top, 0.001f) // 800 - 700
        assertEquals(300f, rect.right, 0.001f)
        assertEquals(150f, rect.bottom, 0.001f) // 800 - 650
    }

    @Test
    fun pdfiumBoxNormalizationHandlesInvertedRectFOrdering() {
        val t = PdfPageDisplayTransforms.fromPdfiumBox(0f, 800f, 600f, 0f, rotationQuarterTurns = 0)
        assertEquals(600f, t.displayWidth, 0.01f)
        assertEquals(800f, t.displayHeight, 0.01f)
        assertEquals(0f to 0f, t.userToDisplay(0f, 800f))
        val fallback = PdfPageDisplayTransforms.fromPdfiumBox(0f, 0f, 0f, 0f, rotationQuarterTurns = 1, fallbackWidthPt = 600f, fallbackHeightPt = 800f)
        assertEquals(600f, fallback.displayWidth, 0.01f)
        assertEquals(800f, fallback.displayHeight, 0.01f)
    }
}
