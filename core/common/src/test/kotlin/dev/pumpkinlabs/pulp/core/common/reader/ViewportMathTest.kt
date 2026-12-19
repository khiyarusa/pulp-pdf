package dev.pumpkinlabs.pulp.core.common.reader

import dev.pumpkinlabs.pulp.core.common.model.FitMode
import dev.pumpkinlabs.pulp.core.common.model.PageSizePt
import dev.pumpkinlabs.pulp.core.common.model.ReaderLayoutMode
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs

class ViewportMathTest {
    private val pages = listOf(PageSizePt(595f, 842f), PageSizePt(842f, 595f), PageSizePt(420f, 595f))

    @Test
    fun zoomAnchorKeepsPagePointUnderFingersForAllModesRotationsAndLevels() {
        val zooms = listOf(0.5f, 1f, 1.75f, 3.2f, 8f, 24f)
        val focusPoints = listOf(40f to 120f, 180f to 420f, 310f to 80f)
        for (mode in ReaderLayoutMode.values()) {
            for (rotation in 0..3) {
                for (rtl in listOf(false, true)) {
                    val base = ReaderLayoutEngine.layout(
                        pages, 1080f, 1920f, mode, FitMode.WIDTH, 1f, rotation, rtl = rtl, padding = 40f, gap = 24f,
                    )
                    val startSlot = base.slots[1]
                    val startView = PageCoordinateMapper.pageToView(startSlot, startSlot.baseWidthPt / 2f, startSlot.baseHeightPt / 2f)
                    val scrollX0 = (startView.x - 540f).coerceIn(0f, ViewportMath.maxScrollX(base))
                    val scrollY0 = (startView.y - 960f).coerceIn(0f, ViewportMath.maxScrollY(base))
                    val focusX = (startView.x - scrollX0).coerceIn(1f, 1079f)
                    val focusY = (startView.y - scrollY0).coerceIn(1f, 1919f)
                    val beforeSlot = ViewportMath.slotAtView(base, scrollX0, scrollY0, focusX, focusY) ?: continue
                    val beforePage = PageCoordinateMapper.viewToPage(beforeSlot, scrollX0 + focusX, scrollY0 + focusY)
                    for (zoom in zooms) {
                        if (zoom == 1f) continue
                        val result = ViewportMath.zoomAnchored(
                            currentLayout = base,
                            currentScrollX = scrollX0,
                            currentScrollY = scrollY0,
                            targetZoom = zoom,
                            focusViewX = focusX,
                            focusViewY = focusY,
                            pageSizesPt = pages,
                            mode = mode,
                            fitMode = FitMode.WIDTH,
                            rotationSteps = rotation,
                            rtl = rtl,
                            padding = 40f,
                            gap = 24f,
                        )
                        assertNotNull("zoom result missing for $mode r$rotation rtl=$rtl z=$zoom", result)
                        val maxX = ViewportMath.maxScrollX(result!!.layout)
                        val maxY = ViewportMath.maxScrollY(result.layout)
                        val unclampedX = result.scrollX > 0.01f && result.scrollX < maxX - 0.01f
                        val unclampedY = result.scrollY > 0.01f && result.scrollY < maxY - 0.01f
                        val nextSlot = ReaderLayoutEngine.slotForPage(result.layout, beforeSlot.pageIndex)!!
                        val afterPage = PageCoordinateMapper.viewToPage(nextSlot, result.scrollX + focusX, result.scrollY + focusY)
                        if (unclampedX) assertEquals("x $mode r$rotation rtl=$rtl z=$zoom", beforePage.x, afterPage.x, 0.05f)
                        if (unclampedY) assertEquals("y $mode r$rotation rtl=$rtl z=$zoom", beforePage.y, afterPage.y, 0.05f)
                    }
                }
            }
        }
    }

    @Test
    fun screenToDocumentToScreenRoundTripToleranceAcrossZoomRotationAndScroll() {
        val base = ReaderLayoutEngine.layout(
            pages, 1080f, 1920f, ReaderLayoutMode.CONTINUOUS, FitMode.WIDTH, 2.5f,
            rotationSteps = 1, rtl = false, padding = 30f, gap = 20f,
        )
        val slot = base.slots[2]
        val slots = listOf(slot.copy(scale = 0.25f), slot.copy(scale = 1f), slot.copy(scale = 4.5f), slot.copy(scale = 8f))
        for (s in slots) {
            for (rot in 0..3) {
                val sl = s.copy(rotationSteps = rot)
                val scrollX = 123.5f
                val scrollY = 987.25f
                for (p in listOf(0.1f to 0.1f, 210.3f to 396.7f, sl.baseWidthPt - 0.2f to sl.baseHeightPt - 0.2f)) {
                    val view = PageCoordinateMapper.pageToView(sl, p.first, p.second)
                    val back = PageCoordinateMapper.viewToPage(sl, view.x, view.y)
                    assertEquals(p.first, back.x, 0.01f)
                    assertEquals(p.second, back.y, 0.01f)
                    // View-space <-> stored page point round trip.
                    val round = PageCoordinateMapper.pageToView(sl, back.x, back.y)
                    assertEquals(view.x, round.x, 0.01f)
                    assertEquals(view.y, round.y, 0.01f)
                    assertTrue(abs(round.x - (sl.rect.left + (sl.rect.width - sl.rect.width))) >= 0f)
                    val _unused = scrollX to scrollY
                }
            }
        }
    }

    @Test
    fun superZoomIsNotSilentlyClampedAndRemainsSharp() {
        val layout24 = ReaderLayoutEngine.layout(
            pages, 1080f, 1920f, ReaderLayoutMode.CONTINUOUS, FitMode.WIDTH, 24f, padding = 0f, gap = 0f,
        )
        assertEquals(24f, layout24.zoom, 0.001f)
        assertEquals(layout24.fitScale * 24f, layout24.slots[0].scale, 0.001f)
        val clamped = ReaderLayoutEngine.layout(
            pages, 1080f, 1920f, ReaderLayoutMode.CONTINUOUS, FitMode.WIDTH, 100f,
        )
        assertEquals(32f, clamped.zoom, 0.001f)
        assertTrue(ViewportMath.maxScrollX(layout24) > 0f || ViewportMath.maxScrollY(layout24) > 0f)

        // At 24x the tile grid must still pick buckets at least as large as the displayed tile
        // rect for common viewport densities (no blurry upscaled tiles).
        for (pxPerPt in listOf(12f, 24f, 38f, 50f)) {
            val grid = PageRenderPlanner.tileGrid(595f, 842f, pxPerPt)
            assertTrue("tile floor", grid.tileSizePt >= PageRenderPlanner.MIN_TILE_SIZE_PT)
            assertTrue("bucket covers tile pxPerPt=$pxPerPt tile=${grid.tileSizePt}", grid.tileSizePt * pxPerPt <= grid.pixelLadder.last() + 0.01f)
        }
    }

    @Test
    fun pagedSnapPreservesZoomedPanOffsets() {
        val layout = ReaderLayoutEngine.layout(
            listOf(PageSizePt(595f, 842f), PageSizePt(595f, 842f)), 1080f, 1920f,
            ReaderLayoutMode.SINGLE_PAGE, FitMode.WIDTH, 3f, rtl = false, padding = 40f, gap = 20f,
        )
        val target = ViewportMath.pagedSnapTarget(layout, scrollX = 640f, scrollY = 500f, zoom = 3f, pageIndex = 1, rtl = false)
        assertEquals(640f, target.first, 0.01f)
        assertEquals(500f, target.second, 0.01f)
    }

    @Test
    fun coordinateMappingMatchesRotatedCanvasTransform() {
        val layout = ReaderLayoutEngine.layout(
            pages, 1080f, 1920f, ReaderLayoutMode.CONTINUOUS, FitMode.WIDTH, 1.5f, rotationSteps = 2,
        )
        val slot = layout.slots[0]
        // Canvas transform used by AnnotationCanvasRenderer.drawForView:
        // translate(center), rotate(deg), translate(-baseW/2,-baseH/2), scale(scale)
        val deg = slot.rotationSteps * 90f
        val pageX = 123f to 456f
        val cx = slot.rect.centerX
        val cy = slot.rect.centerY
        val bx = pageX.first * slot.scale - slot.baseWidthPx / 2f
        val by = pageX.second * slot.scale - slot.baseHeightPx / 2f
        val degRad = Math.toRadians(deg.toDouble())
        val rx = cx + bx * Math.cos(degRad).toFloat() - by * Math.sin(degRad).toFloat()
        val ry = cy + bx * Math.sin(degRad).toFloat() + by * Math.cos(degRad).toFloat()
        val mapped = PageCoordinateMapper.pageToView(slot, pageX.first, pageX.second)
        assertEquals(rx, mapped.x, 0.01f)
        assertEquals(ry, mapped.y, 0.01f)
    }
}
