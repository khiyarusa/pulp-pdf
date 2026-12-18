package dev.pumpkinlabs.pulp.core.common.annotation

import dev.pumpkinlabs.pulp.core.common.model.Annotation
import dev.pumpkinlabs.pulp.core.common.model.AnnotationStyle
import dev.pumpkinlabs.pulp.core.common.model.AnnotationType
import dev.pumpkinlabs.pulp.core.common.model.BrushKind
import dev.pumpkinlabs.pulp.core.common.model.PageBox
import dev.pumpkinlabs.pulp.core.common.model.StrokePoint
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class AnnotationGeometryTest {
    private fun annotation(
        type: AnnotationType,
        vararg pts: Pair<Float, Float>,
        w: Float = 595f,
        h: Float = 842f,
        style: AnnotationStyle = AnnotationStyle(widthPt = 2f),
    ) = Annotation(
        id = "x", documentId = "d", pageIndex = 0, type = type, style = style,
        points = pts.map { StrokePoint(it.first, it.second) }, pageWidthPt = w, pageHeightPt = h,
    )

    @Test
    fun boundsOfStrokeIncludeHalfWidth() {
        val a = annotation(AnnotationType.INK, 10f to 20f, 30f to 50f, style = AnnotationStyle(widthPt = 4f))
        val b = a.bounds
        assertEquals(8f, b.left, 0.001f)
        assertEquals(18f, b.top, 0.001f)
        assertEquals(32f, b.right, 0.001f)
        assertEquals(52f, b.bottom, 0.001f)
    }

    @Test
    fun hitTestStrokeAndBoxedRotation() {
        val ink = annotation(AnnotationType.INK, 0f to 0f, 100f to 0f)
        assertTrue(AnnotationGeometry.hitTest(ink, 50f, 2f))
        assertFalse(AnnotationGeometry.hitTest(ink, 50f, 20f))
        val rect = annotation(AnnotationType.RECTANGLE, 100f to 100f, 200f to 150f).copy(rotationDeg = 90f)
        // Rotated 90 degrees around (150, 125): old (100,100) moves to (175, 75).
        assertTrue(AnnotationGeometry.hitTest(rect, 175f, 75f, tolerance = 2f))
        assertFalse(AnnotationGeometry.hitTest(rect, 105f, 105f, tolerance = 1f))
    }

    @Test
    fun translateClampsToPageAndHonorsLock() {
        val a = annotation(AnnotationType.RECTANGLE, 10f to 10f, 60f to 60f)
        val moved = AnnotationGeometry.translate(a, 1000f, -1000f)
        // Bounds include half the stroke width, so the right visual edge ends exactly at 595.
        assertEquals(543f, moved.bounds.left, 0.01f)
        assertEquals(595f, moved.bounds.right, 0.01f)
        assertEquals(0f, moved.bounds.top, 0.01f)
        val locked = a.copy(locked = true)
        assertEquals(locked, AnnotationGeometry.translate(locked, 30f, 30f))
    }

    @Test
    fun resizeMapsGeometryAndRespectsLock() {
        val ink = annotation(AnnotationType.INK, 0f to 0f, 50f to 0f, 50f to 50f, style = AnnotationStyle(widthPt = 0f))
        val old = ink.bounds
        val resized = AnnotationGeometry.resize(ink, old, PageBox(0f, 0f, 100f, 200f))
        assertEquals(100f, resized.bounds.right, 0.01f)
        assertEquals(200f, resized.bounds.bottom, 0.01f)
        assertEquals(100f, resized.points[1].x, 0.01f)
        assertEquals(200f, resized.points[2].y, 0.01f)
        assertEquals(ink.copy(locked = true), AnnotationGeometry.resize(ink.copy(locked = true), old, PageBox(0f, 0f, 10f, 10f)))
    }

    @Test
    fun resizeEnforcesMinimumInteractiveSize() {
        val a = annotation(AnnotationType.TEXT_BOX, 10f to 10f, 60f to 40f)
        val resized = AnnotationGeometry.resize(a, a.bounds, PageBox(10f, 10f, 10.5f, 10.5f))
        assertTrue(resized.bounds.width >= 4f)
        assertTrue(resized.bounds.height >= 4f)
    }

    @Test
    fun resizeHighlightRects() {
        val a = Annotation(
            id = "h", documentId = "d", pageIndex = 0, type = AnnotationType.HIGHLIGHT_TEXT,
            rects = listOf(PageBox(10f, 10f, 50f, 20f), PageBox(10f, 30f, 30f, 40f)),
        )
        val resized = AnnotationGeometry.resize(a, a.bounds, PageBox(20f, 40f, 120f, 140f))
        assertEquals(20f, resized.rects[0].left, 0.01f)
        assertEquals(40f, resized.rects[0].top, 0.01f)
        assertEquals(120f, resized.rects[0].right, 0.01f)
        assertEquals(40f + 10f * (100f / 30f), resized.rects[0].bottom, 0.01f)
        assertEquals(20f, resized.rects[1].left, 0.01f)
        assertEquals(40f + 20f * (100f / 30f), resized.rects[1].top, 0.01f)
        assertEquals(70f, resized.rects[1].right, 0.01f)
        assertEquals(140f, resized.rects[1].bottom, 0.01f)
    }

    @Test
    fun rotateBoxedObjectChangesRotationInsteadOfPoints() {
        val rect = annotation(AnnotationType.RECTANGLE, 10f to 10f, 110f to 60f)
        val rotated = AnnotationGeometry.rotate(rect, 450f)
        assertEquals(90f, rotated.rotationDeg, 0.001f)
        val twice = AnnotationGeometry.rotate(rotated, 270f)
        assertEquals(0f, twice.rotationDeg, 0.001f)
    }

    @Test
    fun rotateFreehandStrokeRotatesPointsAroundCenter() {
        val line = annotation(AnnotationType.INK, 0f to 50f, 100f to 50f)
        val rotated = AnnotationGeometry.rotate(line, 180f)
        assertEquals(100f, rotated.points[0].x, 0.01f)
        assertEquals(50f, rotated.points[0].y, 0.01f)
        assertEquals(0f, rotated.points[1].x, 0.01f)
    }

    @Test
    fun pixelEraserSplitsStrokeIntoSurvivingFragments() {
        val pts = (0..20).map { StrokePoint(it * 5f, 0f) } // x = 0..100
        val stroke = Annotation(
            id = "s", documentId = "d", pageIndex = 0, type = AnnotationType.INK,
            points = pts, style = AnnotationStyle(widthPt = 2f), pageWidthPt = 200f, pageHeightPt = 200f,
        )
        val result = AnnotationGeometry.erasePixel(stroke, x = 50f, y = 0f, radius = 7f)
        assertEquals(2, result.size)
        assertEquals("s", result[0].id)
        assertEquals("s#f1", result[1].id)
        assertTrue(result[0].points.all { it.x < 43f })
        assertTrue(result[1].points.all { it.x > 57f })
        // Unrelated eraser movement is a no-op.
        assertEquals(listOf(stroke), AnnotationGeometry.erasePixel(stroke, x = 50f, y = 80f, radius = 5f))
    }

    @Test
    fun pixelEraserRemovesPointWhenWholeStrokeCovered() {
        val stroke = annotation(AnnotationType.INK, 10f to 10f, 12f to 10f)
        assertTrue(AnnotationGeometry.erasePixel(stroke, 11f, 10f, 20f).isEmpty())
    }

    @Test
    fun lassoAndRectSelection() {
        val inside = annotation(AnnotationType.RECTANGLE, 20f to 20f, 40f to 40f)
        val outside = annotation(AnnotationType.RECTANGLE, 200f to 200f, 240f to 240f)
        val partial = annotation(AnnotationType.RECTANGLE, 90f to 90f, 130f to 130f)
        val lasso = listOf(0f to 0f, 110f to 0f, 110f to 110f, 0f to 110f)
        val selected = AnnotationGeometry.lassoSelect(listOf(inside, outside, partial), lasso)
        assertEquals(setOf("x"), selected.map { it.id }.toSet())
        // All three share id "x"; check by count instead.
        assertEquals(2, selected.size)
        val rectSelected = AnnotationGeometry.rectSelect(listOf(inside, outside, partial), PageBox(0f, 0f, 105f, 105f))
        assertEquals(2, rectSelected.size)
    }

    @Test
    fun visualBoundsAccountForRotation() {
        val wide = annotation(AnnotationType.RECTANGLE, 50f to 100f, 150f to 120f).copy(rotationDeg = 90f)
        val vb = AnnotationGeometry.visualBounds(wide)
        // Bounds include half of the 2pt stroke on every side: 102 x 22 becomes 22 x 102.
        assertEquals(22f, vb.width, 0.01f)
        assertEquals(102f, vb.height, 0.01f)
        assertEquals(100f, vb.centerX, 0.01f)
        assertEquals(110f, vb.centerY, 0.01f)
    }

    @Test
    fun distanceToSegmentIsStableForDegenerateSegments() {
        assertEquals(5f, AnnotationGeometry.distanceToSegment(3f, 4f, 0f, 0f, 0f, 0f), 0.001f)
        assertEquals(3f, AnnotationGeometry.distanceToSegment(3f, 4f, 0f, 0f, 0f, 6f), 0.001f)
        assertEquals(4f, AnnotationGeometry.distanceToSegment(3f, 4f, 0f, 0f, 6f, 0f), 0.001f)
    }
}
