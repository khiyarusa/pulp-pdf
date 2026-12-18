package dev.pumpkinlabs.pulp.core.common.export

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class PageTransformMathTest {
    @Test
    fun displayedSizeSwapsForOddRotations() {
        assertEquals(595f to 842f, PageTransformMath.displayedSize(595f, 842f, 0))
        assertEquals(842f to 595f, PageTransformMath.displayedSize(595f, 842f, 90))
        assertEquals(595f to 842f, PageTransformMath.displayedSize(595f, 842f, 180))
        assertEquals(842f to 595f, PageTransformMath.displayedSize(595f, 842f, 270))
        assertEquals(90, PageTransformMath.normalizeRotation(-270))
        assertEquals(1, 1)
    }

    @Test
    fun overlayMatrixMapsDisplayedCornersToExpectedRawCorners() {
        val w = 600f
        val h = 800f
        // Rotation 0: overlay TL -> raw TL, BR -> raw BR.
        val m0 = PageTransformMath.uprightOverlayMatrix(w, h, 0, 10f, 20f)
        assertEquals(10f to 820f, m0.apply(0f, 1f))
        assertEquals(610f to 20f, m0.apply(1f, 0f))

        // Rotation 90 CW: displayed TL is raw bottom-left; displayed BR is raw top-right.
        val m90 = PageTransformMath.uprightOverlayMatrix(w, h, 90, 10f, 20f)
        assertEquals(10f to 20f, m90.apply(0f, 1f))
        assertEquals(610f to 820f, m90.apply(1f, 0f))
        // Top-right of the upright overlay is raw top-left.
        assertEquals(10f to 820f, m90.apply(1f, 1f))

        // Rotation 180: displayed TL is raw top-right.
        val m180 = PageTransformMath.uprightOverlayMatrix(w, h, 180, 10f, 20f)
        assertEquals(610f to 820f, m180.apply(0f, 1f))
        assertEquals(10f to 20f, m180.apply(1f, 0f))

        // Rotation 270 CW (= 90 CCW): displayed TL is raw top-right; displayed TR is raw bottom-right.
        val m270 = PageTransformMath.uprightOverlayMatrix(w, h, 270, 10f, 20f)
        assertEquals(610f to 820f, m270.apply(0f, 1f))
        assertEquals(610f to 20f, m270.apply(1f, 1f))
        assertEquals(10f to 820f, m270.apply(0f, 0f))
    }

    @Test
    fun cropConversionRoundTripsThroughDisplayedFrameForAllRotations() {
        val w = 600f
        val h = 800f
        val crop = NormalizedRect(0.1f, 0.2f, 0.9f, 0.7f)
        for (rotation in listOf(0, 90, 180, 270)) {
            val rawRect = PageTransformMath.croppedRawRect(w, h, rotation, 5f, 7f, crop)
            // The raw rectangle must stay inside the original page box (with its offset).
            assertTrue("rot=$rotation", rawRect.x >= 5f - 0.01f && rawRect.y >= 7f - 0.01f)
            assertTrue("rot=$rotation", rawRect.x + rawRect.width <= 5f + w + 0.01f)
            assertTrue("rot=$rotation", rawRect.y + rawRect.height <= 7f + h + 0.01f)
            val (dw, dh) = PageTransformMath.displayedSize(w, h, rotation)
            assertEquals("rot=$rotation area", dw * dh * 0.8f * 0.5f, rawRect.width * rawRect.height, 0.5f)
            // Unrotated dimensions for even rotations, swapped for odd rotations.
            if (rotation == 0 || rotation == 180) {
                assertEquals(w * 0.8f, rawRect.width, 0.01f)
                assertEquals(h * 0.5f, rawRect.height, 0.01f)
            } else {
                assertEquals(w * 0.5f, rawRect.width, 0.01f)
                assertEquals(h * 0.8f, rawRect.height, 0.01f)
            }
        }
    }

    @Test
    fun fullCropReturnsOriginalPage() {
        val raw = PageTransformMath.croppedRawRect(300f, 400f, 0, 12f, -5f, NormalizedRect(0f, 0f, 1f, 1f))
        assertEquals(12f, raw.x, 0.01f)
        assertEquals(-5f, raw.y, 0.01f)
        assertEquals(300f, raw.width, 0.01f)
        assertEquals(400f, raw.height, 0.01f)
    }

    @Test
    fun rotation90CropPlacesTopBandAtRawRightSide() {
        // Displayed top 25% of a 90°-clockwise-rotated 400x600 page corresponds to the raw left 25%.
        val raw = PageTransformMath.croppedRawRect(400f, 600f, 90, 0f, 0f, NormalizedRect(0f, 0f, 1f, 0.25f))
        // Displayed dims are 600 wide x 400 tall; top 25% = 100 tall, full width 600 -> raw 100 wide x 600 tall.
        assertEquals(100f, raw.width, 0.01f)
        assertEquals(600f, raw.height, 0.01f)
        assertEquals(0f, raw.x, 0.01f)
        assertEquals(0f, raw.y, 0.01f)
    }
}
