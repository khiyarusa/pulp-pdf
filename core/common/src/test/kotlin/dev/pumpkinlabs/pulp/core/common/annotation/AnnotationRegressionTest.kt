package dev.pumpkinlabs.pulp.core.common.annotation

import dev.pumpkinlabs.pulp.core.common.model.Annotation
import dev.pumpkinlabs.pulp.core.common.model.AnnotationStyle
import dev.pumpkinlabs.pulp.core.common.model.AnnotationType
import dev.pumpkinlabs.pulp.core.common.model.BrushKind
import dev.pumpkinlabs.pulp.core.common.model.PageBox
import dev.pumpkinlabs.pulp.core.common.model.StrokePoint
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AnnotationRegressionTest {
    private fun ann(
        type: AnnotationType,
        vararg pts: Pair<Float, Float>,
        style: AnnotationStyle = AnnotationStyle(widthPt = 2f),
        rects: List<PageBox> = emptyList(),
    ) = Annotation(
        id = "a", documentId = "d", pageIndex = 0, type = type, style = style,
        points = pts.map { StrokePoint(it.first, it.second) }, rects = rects,
        pageWidthPt = 600f, pageHeightPt = 800f,
    )

    @Test
    fun translationAtEdgeDoesNotJumpOrCrash() {
        // Stroke drawn touching x=0 with 4pt width: visual bounds extend 2pt off-page.
        val stroke = ann(AnnotationType.INK, 0f to 100f, 50f to 100f, style = AnnotationStyle(widthPt = 4f))
        assertTrue(stroke.bounds.left < 0f)
        val leftDrag = AnnotationGeometry.translate(stroke, -10f, 0f)
        assertEquals(stroke.points, leftDrag.points)
        val rightDrag = AnnotationGeometry.translate(stroke, 20f, 0f)
        assertEquals(20f, rightDrag.points[0].x, 0.001f)
        // Huge annotation wider than page should not throw.
        val huge = ann(AnnotationType.INK, -500f to 0f, 1200f to 0f)
        val moved = AnnotationGeometry.translate(huge, 15f, 5f)
        assertEquals(0f, moved.points[0].x - huge.points[0].x, 0.001f)
    }

    @Test
    fun groupTranslationKeepsRelativeSpacingNearEdge() {
        val a = ann(AnnotationType.RECTANGLE, 500f to 10f, 540f to 50f, style = AnnotationStyle(widthPt = 0f))
        val b = ann(AnnotationType.RECTANGLE, 550f to 10f, 590f to 50f, style = AnnotationStyle(widthPt = 0f))
        val moved = AnnotationGeometry.translateGroup(listOf(a, b), 100f, 0f, 600f, 800f)
        // Shared clamp keeps the 10pt gap intact.
        assertEquals(10f, moved[1].bounds.left - moved[0].bounds.right, 0.01f)
        assertTrue(moved[1].bounds.right <= 600f + 0.01f)
        assertEquals(50f, moved[1].bounds.left - moved[0].bounds.left, 0.01f)
    }

    @Test
    fun closedShapeHitTestIncludesInteriorAndClosingEdge() {
        val poly = ann(
            AnnotationType.INK, 100f to 100f, 200f to 100f, 200f to 200f, 100f to 200f,
            style = AnnotationStyle(widthPt = 2f, brush = BrushKind.SHAPE),
        )
        assertTrue(AnnotationGeometry.hitTest(poly, 150f, 150f, tolerance = 1f))
        // Closing left edge (100,150) is not part of the point list segments without a special check.
        assertTrue(AnnotationGeometry.hitTest(poly, 100f, 150f, tolerance = 1f))
        assertFalse(AnnotationGeometry.hitTest(poly, 300f, 300f, tolerance = 1f))
    }

    @Test
    fun repeatedQuarterTurnsRestoreAsymmetricStrokeExactly() {
        val stroke = ann(
            AnnotationType.INK, 10f to 20f, 100f to 40f, 60f to 140f,
            style = AnnotationStyle(widthPt = 2f),
        )
        var rotated = stroke
        repeat(4) { rotated = AnnotationGeometry.rotate(rotated, 90f) }
        val originalCentre = AnnotationGeometry.bounds(stroke).let { it.centerX to it.centerY }
        val rotatedCentre = AnnotationGeometry.bounds(rotated).let { it.centerX to it.centerY }
        assertEquals(originalCentre.first, rotatedCentre.first, 0.01f)
        assertEquals(originalCentre.second, rotatedCentre.second, 0.01f)
        for (i in stroke.points.indices) {
            assertEquals(stroke.points[i].x, rotated.points[i].x, 0.01f)
            assertEquals(stroke.points[i].y, rotated.points[i].y, 0.01f)
        }
    }

    @Test
    fun rotationAroundOriginalPivotIsDriftFree() {
        val stroke = ann(
            AnnotationType.INK, 10f to 20f, 100f to 40f, 60f to 140f,
            style = AnnotationStyle(widthPt = 2f),
        )
        val pivot = AnnotationGeometry.rotationPivot(stroke)
        val total = AnnotationGeometry.rotateAround(stroke, 37f, pivot)
        var incremental = stroke
        repeat(37) { incremental = AnnotationGeometry.rotateAround(incremental, 1f, pivot) }
        for (i in stroke.points.indices) {
            assertEquals(total.points[i].x, incremental.points[i].x, 0.1f)
            assertEquals(total.points[i].y, incremental.points[i].y, 0.1f)
        }
    }

    @Test
    fun highlightRotationIsStoredNotInflatedAndHitTestingFollowsRotation() {
        val rect = PageBox(100f, 100f, 300f, 120f)
        val highlight = ann(
            AnnotationType.HIGHLIGHT_TEXT, style = AnnotationStyle(widthPt = 12f), rects = listOf(rect),
        )
        val rotated = AnnotationGeometry.rotate(highlight, 90f)
        assertEquals(90f, rotated.rotationDeg, 0.001f)
        assertEquals(rect, rotated.rects.first())
        // After 90° rotation around (200,110), point (250,110) -> (200,160).
        assertTrue(AnnotationGeometry.hitTest(rotated, 200f, 160f, tolerance = 1f))
        assertFalse(AnnotationGeometry.hitTest(rotated, 250f, 110f, tolerance = 1f))
        val vb = AnnotationGeometry.visualBounds(rotated)
        assertEquals(20f, vb.width, 0.01f)
        assertEquals(200f, vb.height, 0.01f)
    }
}
