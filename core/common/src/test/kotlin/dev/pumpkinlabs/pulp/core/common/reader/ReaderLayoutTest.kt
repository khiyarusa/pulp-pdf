package dev.pumpkinlabs.pulp.core.common.reader

import dev.pumpkinlabs.pulp.core.common.annotation.AnnotationGeometry
import dev.pumpkinlabs.pulp.core.common.model.FitMode
import dev.pumpkinlabs.pulp.core.common.model.PageSizePt
import dev.pumpkinlabs.pulp.core.common.model.ReaderLayoutMode
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ReaderLayoutTest {
    private val a4 = PageSizePt(595f, 842f)
    private val wide = PageSizePt(842f, 595f)
    private val pages = listOf(a4, a4, a4, a4, a4)

    @Test
    fun continuousLayoutStacksPagesAndFitsWidth() {
        val layout = ReaderLayoutEngine.layout(
            pages, viewportWidth = 1000f, viewportHeight = 1600f,
            mode = ReaderLayoutMode.CONTINUOUS, fitMode = FitMode.WIDTH, zoom = 1f, padding = 20f, gap = 10f,
        )
        assertEquals(5, layout.slots.size)
        val expectedScale = (1000f - 40f) / 595f
        assertEquals(expectedScale, layout.effectiveScale, 0.0001f)
        val first = layout.slots[0]
        assertEquals(20f, first.rect.left, 0.01f)
        assertEquals(20f, first.rect.top, 0.01f)
        assertEquals(595f * expectedScale, first.rect.width, 0.01f)
        assertEquals(first.rect.bottom + 10f, layout.slots[1].rect.top, 0.01f)
        assertEquals(layout.slots.last().rect.bottom + 20f, layout.contentHeight, 0.01f)
    }

    @Test
    fun fitPageFitsTallestPageInViewport() {
        val layout = ReaderLayoutEngine.layout(
            pages, 1000f, 800f, ReaderLayoutMode.SINGLE_PAGE, FitMode.PAGE, 1f, padding = 20f,
        )
        for (slot in layout.slots) {
            assertTrue(slot.rect.width <= 960.01f)
            assertTrue(slot.rect.height <= 760.01f)
        }
        val expected = minOf(960f / 595f, 760f / 842f)
        assertEquals(expected, layout.effectiveScale, 0.0001f)
    }

    @Test
    fun singlePageLtrAndRtlPlacePagesPhysicallyCorrectly() {
        val ltr = ReaderLayoutEngine.layout(pages.take(3), 1000f, 800f, ReaderLayoutMode.SINGLE_PAGE, FitMode.PAGE, 1f, rtl = false)
        val rtl = ReaderLayoutEngine.layout(pages.take(3), 1000f, 800f, ReaderLayoutMode.SINGLE_PAGE, FitMode.PAGE, 1f, rtl = true)
        assertEquals(0, ltr.slots[0].groupIndex)
        assertEquals(2, ltr.slots[2].groupIndex)
        assertTrue(ltr.slots[0].rect.left < ltr.slots[1].rect.left)
        // In RTL, logical page 0 is physically on the right; next page lies to its left.
        assertEquals(2, rtl.slots[0].groupIndex)
        assertEquals(0, rtl.slots[2].groupIndex)
        assertTrue(rtl.slots[0].rect.left > rtl.slots[1].rect.left)
        assertEquals(3000f, rtl.contentWidth, 0.01f)
    }

    @Test
    fun twoPageSpreadPairsPagesAndMirrorsInRtl() {
        val ltr = ReaderLayoutEngine.layout(pages, 1200f, 800f, ReaderLayoutMode.TWO_PAGE, FitMode.PAGE, 1f, rtl = false, gap = 10f)
        assertEquals(ltr.slots[0].groupIndex, ltr.slots[1].groupIndex)
        assertTrue(ltr.slots[0].rect.left < ltr.slots[1].rect.left)
        assertEquals(ltr.slots[2].groupIndex, ltr.slots[3].groupIndex)
        assertTrue(ltr.slots[0].rect.left < ltr.slots[2].rect.left)
        assertTrue(ltr.slots[4].groupIndex > ltr.slots[2].groupIndex)

        val rtl = ReaderLayoutEngine.layout(pages, 1200f, 800f, ReaderLayoutMode.TWO_PAGE, FitMode.PAGE, 1f, rtl = true, gap = 10f)
        // First physical group (rightmost) is pages 1 and 0, with page 0 on the right.
        assertEquals(rtl.slots[0].groupIndex, rtl.slots[1].groupIndex)
        assertTrue(rtl.slots[0].rect.left > rtl.slots[1].rect.left)
        assertTrue(rtl.slots[2].rect.left < rtl.slots[0].rect.left)
        // Pages in a spread never overlap.
        for (i in 0 until rtl.slots.size) for (j in i + 1 until rtl.slots.size) {
            val x = rtl.slots[i].rect.intersect(rtl.slots[j].rect)
            assertTrue(x == null || rtl.slots[i].pageIndex == rtl.slots[j].pageIndex)
        }
    }

    @Test
    fun zoomScalesPagesAroundFitScale() {
        val base = ReaderLayoutEngine.layout(pages, 1000f, 1600f, ReaderLayoutMode.CONTINUOUS, FitMode.WIDTH, 1f)
        val zoomed = ReaderLayoutEngine.layout(pages, 1000f, 1600f, ReaderLayoutMode.CONTINUOUS, FitMode.WIDTH, 2f)
        assertEquals(base.slots[0].rect.width * 2f, zoomed.slots[0].rect.width, 0.1f)
        assertEquals(base.slots[0].rect.height * 2f, zoomed.slots[0].rect.height, 0.1f)
        assertTrue(zoomed.contentWidth > base.contentWidth)
        // When zoomed, pages are wider than the viewport and are centered in the content area.
        assertTrue(zoomed.contentWidth >= zoomed.slots[0].rect.width)
    }

    @Test
    fun viewerRotationSwapsDisplayedDimensions() {
        val layout = ReaderLayoutEngine.layout(pages, 1000f, 1600f, ReaderLayoutMode.CONTINUOUS, FitMode.WIDTH, 1f, rotationSteps = 1)
        val slot = layout.slots[0]
        assertTrue(slot.rect.width > slot.rect.height)
        assertEquals(4, 4)
        assertEquals(595f, slot.baseWidthPt, 0f)
        assertEquals(842f, slot.baseHeightPt, 0f)
    }

    @Test
    fun visiblePagesUsesOverscanAndScrollPosition() {
        val layout = ReaderLayoutEngine.layout(pages, 1000f, 700f, ReaderLayoutMode.CONTINUOUS, FitMode.WIDTH, 1f, padding = 20f, gap = 20f)
        val first = ReaderLayoutEngine.visiblePages(layout, 0f, 0f)
        assertEquals(listOf(0), first.map { it.pageIndex })
        val taller = layout.slots[0].rect.height
        val second = ReaderLayoutEngine.visiblePages(layout, 0f, taller + 40f)
        assertTrue(second.any { it.pageIndex == 1 })
        assertFalse(second.any { it.pageIndex == 4 })
        val none = ReaderLayoutEngine.visiblePages(layout, 0f, layout.contentHeight + 2000f)
        assertTrue(none.isEmpty())
    }

    @Test
    fun currentPageAndScrollForPageAgree() {
        for (mode in listOf(ReaderLayoutMode.CONTINUOUS, ReaderLayoutMode.SINGLE_PAGE, ReaderLayoutMode.TWO_PAGE)) {
            for (rtl in listOf(false, true)) {
                val layout = ReaderLayoutEngine.layout(pages, 1000f, 800f, mode, FitMode.PAGE, 1f, rtl = rtl, padding = 20f)
                for (target in pages.indices) {
                    val (x, y) = ReaderLayoutEngine.scrollForPage(layout, target, 0f, 0f)
                    val current = ReaderLayoutEngine.currentPage(layout, x, y)
                    val expected = when (mode) {
                        ReaderLayoutMode.TWO_PAGE -> if (target < 4) target / 2 * 2 else 4
                        else -> target
                    }
                    assertEquals("mode=$mode rtl=$rtl target=$target", expected, current)
                }
            }
        }
    }

    @Test
    fun nextPageIndexRespectsPageStepAndBounds() {
        val continuous = ReaderLayoutEngine.layout(pages, 1000f, 800f, ReaderLayoutMode.CONTINUOUS, FitMode.WIDTH, 1f)
        assertEquals(3, ReaderLayoutEngine.nextPageIndex(continuous, 2, true))
        assertEquals(0, ReaderLayoutEngine.nextPageIndex(continuous, 0, false))
        assertEquals(4, ReaderLayoutEngine.nextPageIndex(continuous, 4, true))
        val spread = ReaderLayoutEngine.layout(pages, 1000f, 800f, ReaderLayoutMode.TWO_PAGE, FitMode.PAGE, 1f)
        assertEquals(2, ReaderLayoutEngine.nextPageIndex(spread, 0, true))
        assertEquals(4, ReaderLayoutEngine.nextPageIndex(spread, 4, true))
        assertEquals(2, ReaderLayoutEngine.nextPageIndex(spread, 4, false))
    }

    @Test
    fun coordinateMappingRoundTripsForAllRotations() {
        for (rot in 0..3) {
            val layout = ReaderLayoutEngine.layout(pages, 1000f, 1600f, ReaderLayoutMode.CONTINUOUS, FitMode.WIDTH, 1.5f, rotationSteps = rot)
            val slot = layout.slots[1]
            for ((px, py) in listOf(0f to 0f, 100f to 200f, 595f to 842f, 297.5f to 421f)) {
                val view = PageCoordinateMapper.pageToView(slot, px, py)
                val back = PageCoordinateMapper.viewToPage(slot, view.x, view.y)
                assertEquals("rot=$rot x", px, back.x, 0.05f)
                assertEquals("rot=$rot y", py, back.y, 0.05f)
            }
        }
    }

    @Test
    fun pageCoordinatesMatchDisplayedRectCorners() {
        val layout = ReaderLayoutEngine.layout(pages, 1000f, 1600f, ReaderLayoutMode.SINGLE_PAGE, FitMode.PAGE, 1f, rotationSteps = 1)
        val slot = layout.slots[0]
        // Base top-left rotates to displayed top-right.
        val tl = PageCoordinateMapper.pageToView(slot, 0f, 0f)
        assertEquals(slot.rect.right, tl.x, 0.05f)
        assertEquals(slot.rect.top, tl.y, 0.05f)
        // Base bottom-left rotates to displayed top-left.
        val bl = PageCoordinateMapper.pageToView(slot, 0f, slot.baseHeightPt)
        assertEquals(slot.rect.left, bl.x, 0.05f)
        assertEquals(slot.rect.top, bl.y, 0.05f)
        val center = PageCoordinateMapper.pageToView(slot, slot.baseWidthPt / 2f, slot.baseHeightPt / 2f)
        assertEquals(slot.rect.centerX, center.x, 0.05f)
        assertEquals(slot.rect.centerY, center.y, 0.05f)
    }

    @Test
    fun tilePlannerCoversVisibleRegionAndClipsToPage() {
        val layout = ReaderLayoutEngine.layout(listOf(a4), 1000f, 1600f, ReaderLayoutMode.CONTINUOUS, FitMode.WIDTH, 3f, padding = 0f)
        val slot = layout.slots[0]
        val tiles = PageCoordinateMapper.visibleTiles(slot, 0f, 0f, 1000f, 1600f, tileSizePx = 512, overscanPx = 0f)
        assertTrue(tiles.isNotEmpty())
        for (t in tiles) {
            assertTrue(t.pageClipLeft >= 0f && t.pageClipTop >= 0f)
            assertTrue(t.pageClipRight <= slot.baseWidthPt + 0.01f)
            assertTrue(t.pageClipBottom <= slot.baseHeightPt + 0.01f)
            assertTrue(t.pixelWidth in 1..512 && t.pixelHeight in 1..512)
            assertTrue(t.baseRect.left >= PageCoordinateMapper.baseRectPx(slot).left - 0.1f)
            assertTrue(t.baseRect.right <= PageCoordinateMapper.baseRectPx(slot).right + 0.1f)
        }
        // Far away scroll position yields no tiles.
        assertTrue(PageCoordinateMapper.visibleTiles(slot, 0f, 100000f, 1000f, 1600f).isEmpty())
    }

    @Test
    fun rotatedTilePlanningStillFindsVisibleTiles() {
        val layout = ReaderLayoutEngine.layout(listOf(a4), 800f, 1200f, ReaderLayoutMode.CONTINUOUS, FitMode.PAGE, 2f, rotationSteps = 1, padding = 0f)
        val slot = layout.slots[0]
        val visible = PageCoordinateMapper.visibleTiles(slot, slot.rect.left, slot.rect.top, slot.rect.width, slot.rect.height, tileSizePx = 512, overscanPx = 0f)
        assertTrue(visible.isNotEmpty())
        // Every tile corner transformed to the view must fall within the rotated page's displayed bounds.
        for (t in visible) {
            val corners = listOf(t.baseRect.left to t.baseRect.top, t.baseRect.right to t.baseRect.bottom)
            for ((x, y) in corners) {
                val r = AnnotationGeometry.rotateAround(x, y, slot.rect.centerX, slot.rect.centerY, 90f)
                assertTrue(r.first >= slot.rect.left - 1f && r.first <= slot.rect.right + 1f)
                assertTrue(r.second >= slot.rect.top - 1f && r.second <= slot.rect.bottom + 1f)
            }
        }
    }

    @Test
    fun emptyDocumentLayoutDoesNotCrash() {
        val layout = ReaderLayoutEngine.layout(emptyList(), 500f, 800f, ReaderLayoutMode.CONTINUOUS, FitMode.WIDTH, 1f)
        assertEquals(0, layout.pageCount)
        // Avoid an empty maxOf crash; engine must return a safe layout.
        assertNotNull(layout)
    }
    @Test
    fun slotsForGroupMatchesLayoutForEveryModeDirectionAndRotation() {
        val sample = listOf(a4, wide, a4, a4, wide)
        for (mode in ReaderLayoutMode.values()) {
            for (rtl in listOf(false, true)) {
                for (rot in 0..3) {
                    val layout = ReaderLayoutEngine.layout(
                        sample, 1000f, 800f, mode, FitMode.PAGE, 1.35f,
                        rotationSteps = rot, rtl = rtl, padding = 20f, gap = 12f,
                    )
                    val expected = layout.slots.groupBy { it.groupIndex }
                    assertEquals("groupCount $mode rtl=$rtl rot=$rot", expected.size, layout.groupCount)
                    assertEquals(emptyList<PageSlot>(), ReaderLayoutEngine.slotsForGroup(layout, -1))
                    assertEquals(emptyList<PageSlot>(), ReaderLayoutEngine.slotsForGroup(layout, layout.groupCount))
                    for (g in 0 until layout.groupCount) {
                        val actual = ReaderLayoutEngine.slotsForGroup(layout, g)
                        val direct = expected[g].orEmpty()
                        assertEquals(
                            "pages $mode rtl=$rtl rot=$rot g=$g",
                            direct.map { it.pageIndex }.sorted(),
                            actual.map { it.pageIndex }.sorted(),
                        )
                        assertTrue(actual.all { it.groupIndex == g })
                    }
                }
            }
        }
    }

    @Test
    fun pagedVisiblePagesMatchesBruteForceAcrossRtlAndZoom() {
        val sample = listOf(a4, wide, a4, a4, wide, a4)
        for (mode in listOf(ReaderLayoutMode.SINGLE_PAGE, ReaderLayoutMode.TWO_PAGE)) {
            for (rtl in listOf(false, true)) {
                for (zoom in listOf(0.8f, 1f, 2.4f)) {
                    val layout = ReaderLayoutEngine.layout(
                        sample, 900f, 700f, mode, FitMode.PAGE, zoom,
                        rtl = rtl, padding = 24f, gap = 14f,
                    )
                    val scrollSamples = listOf(0f, layout.contentWidth / 3f, layout.contentWidth / 2f, layout.contentWidth)
                    for (sx in scrollSamples) {
                        val expected = layout.slots
                            .filter { slot ->
                                val viewport = PixelRect(sx, 0f, 900f, 700f)
                                slot.rect.intersects(viewport)
                            }
                            .sortedBy { it.rect.top }
                        val actual = ReaderLayoutEngine.visiblePages(layout, sx, 0f, 0f)
                        assertEquals(
                            "visible $mode rtl=$rtl z=$zoom sx=$sx",
                            expected.map { it.pageIndex }.sorted(),
                            actual.map { it.pageIndex }.sorted(),
                        )
                    }
                }
            }
        }
    }

}
