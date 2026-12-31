package dev.pumpkinlabs.pulp.feature.reader

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import org.junit.Assert.assertEquals
import org.junit.Test

class ZoomMathTest {
    private val viewport = Size(1000f, 2000f)

    @Test
    fun zoomAtCenterShouldKeepOffsetZero() {
        val result = ZoomMath.transform(ZoomState(), 2f, Offset.Zero, Offset(500f, 1000f), viewport)
        assertEquals(2f, result.zoom, 0.0001f)
        assertEquals(0f, result.offset.x, 0.0001f)
        assertEquals(0f, result.offset.y, 0.0001f)
    }

    @Test
    fun zoomAtFingerShouldKeepContentPointUnderCentroid() {
        val centroid = Offset(700f, 400f)
        val start = ZoomState(1f, Offset.Zero)
        val result = ZoomMath.transform(start, 2f, Offset.Zero, centroid, viewport)
        assertEquals(2f, result.zoom, 0.0001f)
        val center = Offset(500f, 1000f)
        val contentBefore = (centroid - center - start.offset) / start.zoom
        val screenAfter = center + contentBefore * result.zoom + result.offset
        assertEquals(centroid.x, screenAfter.x, 0.01f)
        assertEquals(centroid.y, screenAfter.y, 0.01f)
    }

    @Test
    fun zoomShouldClampToMinAndMaxAndResetOffsetAtMin() {
        val zoomedOut = ZoomMath.transform(ZoomState(2f, Offset(100f, 50f)), 0.1f, Offset.Zero, Offset(500f, 1000f), viewport)
        assertEquals(1f, zoomedOut.zoom, 0.0001f)
        assertEquals(Offset.Zero, zoomedOut.offset)
        val zoomedIn = ZoomMath.transform(ZoomState(4f, Offset.Zero), 10f, Offset.Zero, Offset(500f, 1000f), viewport)
        assertEquals(ZoomMath.MAX_ZOOM, zoomedIn.zoom, 0.0001f)
    }

    @Test
    fun panShouldBeClampedToContentBounds() {
        val start = ZoomState(2f, Offset.Zero)
        val result = ZoomMath.transform(start, 1f, Offset(5000f, 5000f), Offset(500f, 1000f), viewport)
        assertEquals(500f, result.offset.x, 0.01f)
        assertEquals(1000f, result.offset.y, 0.01f)
    }

    @Test
    fun doubleTapShouldZoomAtTapAndResetWhenZoomed() {
        val zoomed = ZoomMath.doubleTap(ZoomState(), Offset(250f, 300f), viewport)
        assertEquals(ZoomMath.DOUBLE_TAP_ZOOM, zoomed.zoom, 0.0001f)
        val center = Offset(500f, 1000f)
        val content = (Offset(250f, 300f) - center)
        val screen = center + content * zoomed.zoom + zoomed.offset
        assertEquals(250f, screen.x, 0.01f)
        assertEquals(300f, screen.y, 0.01f)
        val reset = ZoomMath.doubleTap(zoomed, Offset(250f, 300f), viewport)
        assertEquals(ZoomState(), reset)
    }

    @Test
    fun zeroViewportShouldBeSafe() {
        val start = ZoomState(1.5f, Offset(10f, 10f))
        assertEquals(start, ZoomMath.transform(start, 2f, Offset.Zero, Offset.Zero, Size.Zero))
        assertEquals(start, ZoomMath.doubleTap(start, Offset.Zero, Size.Zero))
    }
}
