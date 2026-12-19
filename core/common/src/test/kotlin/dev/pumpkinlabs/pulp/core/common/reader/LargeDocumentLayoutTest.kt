package dev.pumpkinlabs.pulp.core.common.reader

import dev.pumpkinlabs.pulp.core.common.model.FitMode
import dev.pumpkinlabs.pulp.core.common.model.PageSizePt
import dev.pumpkinlabs.pulp.core.common.model.ReaderLayoutMode
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.ceil

class LargeDocumentLayoutTest {
    private val pageSizes = List(1000) { PageSizePt(595f, 842f) }

    @Test
    fun continuousVisiblePagesMatchesBruteForceAndHandlesDeepPositions() {
        val layout = ReaderLayoutEngine.layout(
            pageSizes, 1080f, 1920f, ReaderLayoutMode.CONTINUOUS, FitMode.WIDTH, 1.5f,
            padding = 30f, gap = 20f,
        )
        assertTrue(layout.pageCount == 1000)
        val targetSlot = layout.slots[777]
        val scrollX = 0f
        val scrollY = targetSlot.rect.top - 200f
        val viewport = PixelRect(scrollX, scrollY, 1080f, 1920f)
        val expected = layout.slots.filter { it.rect.intersects(viewport) }.sortedBy { it.rect.top }
        val actual = ReaderLayoutEngine.visiblePages(layout, scrollX, scrollY, 0f)
        assertEquals(expected.map { it.pageIndex }, actual.map { it.pageIndex })
        assertEquals(777, ReaderLayoutEngine.slotForPage(layout, 777)?.pageIndex)
        assertFalse(actual.isEmpty())
        assertEquals(777, ReaderLayoutEngine.pageAt(layout, targetSlot.rect.centerX, targetSlot.rect.centerY)?.pageIndex)
        // A gap between pages does not resolve to a page.
        val gapY = layout.slots[0].rect.bottom + 1f
        assertEquals(null, ReaderLayoutEngine.pageAt(layout, layout.slots[0].rect.centerX, gapY))
    }

    @Test
    fun pagedRtlVisiblePagesAndPageAtMatchBruteForce() {
        for (mode in listOf(ReaderLayoutMode.SINGLE_PAGE, ReaderLayoutMode.TWO_PAGE)) {
            for (rtl in listOf(false, true)) {
                val layout = ReaderLayoutEngine.layout(
                    pageSizes.take(12), 1080f, 1920f, mode, FitMode.WIDTH, 2.2f,
                    rtl = rtl, padding = 30f, gap = 20f,
                )
                val groupCount = layout.slots.maxOf { it.groupIndex } + 1
                for (g in 0 until groupCount) {
                    val groupSlots = layout.slots.filter { it.groupIndex == g }
                    val scrollX = groupSlots.minOf { it.rect.left } - layout.padding
                    val viewport = PixelRect(scrollX, 0f, 1080f, 1920f)
                    val expected = layout.slots.filter { it.rect.intersects(viewport) }.sortedBy { it.rect.top }
                    val actual = ReaderLayoutEngine.visiblePages(layout, scrollX, 0f, 0f)
                    assertEquals("$mode rtl=$rtl group=$g", expected.map { it.pageIndex }, actual.map { it.pageIndex })
                    val sample = groupSlots.first()
                    assertEquals(sample.pageIndex, ReaderLayoutEngine.pageAt(layout, sample.rect.centerX, sample.rect.centerY)?.pageIndex)
                }
            }
        }
    }

    @Test
    fun qualityTilesCoverViewportWithoutBlankingAcrossZoomLevels() {
        val config = PageRenderConfig()
        val page = PageSizePt(595f, 842f)
        for (rotation in 0..3) {
            for (zoom in listOf(1f, 2.5f, 5f, 8f, 16f, 24f)) {
                val layout = ReaderLayoutEngine.layout(
                    listOf(page), 1080f, 1920f, ReaderLayoutMode.CONTINUOUS, FitMode.WIDTH, zoom,
                    rotationSteps = rotation, padding = 0f, gap = 0f,
                )
                val slot = layout.slots[0]
                val scrollX = (layout.contentWidth - 1080f) * 0.35f
                val scrollY = (layout.contentHeight - 1920f) * 0.4f
                val grid = PageRenderPlanner.tileGrid(slot.baseWidthPt, slot.baseHeightPt, slot.scale, config)
                val tiles = PageCoordinateMapper.visibleQualityTiles(slot, scrollX, scrollY, 1080f, 1920f, grid, overscanPx = 0f)
                assertTrue("no tiles rot=$rotation zoom=$zoom", tiles.isNotEmpty())
                val base = PageCoordinateMapper.baseRectPx(slot)
                val visibleBase = PageCoordinateMapper.viewRectInBaseCoordinates(
                    slot, PixelRect(scrollX, scrollY, 1080f, 1920f),
                ).intersect(base)!!
                // Union area of returned tiles (in base px) must cover the visible base rectangle.
                var covered = 0.0
                for (tile in tiles) {
                    assertTrue(tile.pageClipLeft >= 0f)
                    assertTrue(tile.pageClipTop >= 0f)
                    assertTrue(tile.pageClipRight <= slot.baseWidthPt + 0.001f)
                    assertTrue(tile.pageClipBottom <= slot.baseHeightPt + 0.001f)
                    assertTrue(tile.pageClipRight > tile.pageClipLeft)
                    assertTrue(tile.pageClipBottom > tile.pageClipTop)
                    assertTrue(tile.pixelWidth in grid.pixelLadder)
                    // Sharpness: the rendered tile bucket must be at least its displayed pixel width.
                    assertTrue("blurry bucket rot=$rotation zoom=$zoom px=${tile.pixelWidth} shown=${tile.baseRect.width}", tile.pixelWidth >= tile.baseRect.width - 0.51f)
                    val clipped = tile.baseRect.intersect(visibleBase)
                    if (clipped != null) covered += clipped.width.toDouble() * clipped.height.toDouble()
                }
                val expectedArea = visibleBase.width.toDouble() * visibleBase.height.toDouble()
                assertTrue("coverage rot=$rotation zoom=$zoom covered=$covered expected=$expectedArea", covered >= expectedArea * 0.98)
                // Stable keys across small zoom changes while the bucket/grid does not change.
                val grid2 = PageRenderPlanner.tileGrid(slot.baseWidthPt, slot.baseHeightPt, slot.scale * 1.02f, config)
                assertEquals(grid, grid2)
            }
        }
    }

    @Test
    fun tileRenderingOrderPrioritizesViewportFocus() {
        val config = PageRenderConfig()
        val layout = ReaderLayoutEngine.layout(
            listOf(PageSizePt(595f, 842f)), 1080f, 1920f, ReaderLayoutMode.CONTINUOUS, FitMode.WIDTH, 16f,
            padding = 0f, gap = 0f,
        )
        val slot = layout.slots[0]
        val scrollX = (layout.contentWidth - 1080f) * 0.3f
        val scrollY = (layout.contentHeight - 1920f) * 0.6f
        val grid = PageRenderPlanner.tileGrid(slot.baseWidthPt, slot.baseHeightPt, slot.scale, config)
        val tiles = PageCoordinateMapper.visibleQualityTiles(slot, scrollX, scrollY, 1080f, 1920f, grid, overscanPx = 0f)
        assertTrue(tiles.size > 1)
        val focusX = scrollX + 540f
        val focusY = scrollY + 960f
        val ordered = PageCoordinateMapper.orderQualityTilesByFocus(tiles, focusX, focusY)
        assertEquals(tiles.toSet(), ordered.toSet())
        fun dist(t: TileSpec): Float {
            val dx = t.baseRect.left + t.baseRect.width / 2f - focusX
            val dy = t.baseRect.top + t.baseRect.height / 2f - focusY
            return dx * dx + dy * dy
        }
        for (i in 1 until ordered.size) assertTrue(dist(ordered[i - 1]) <= dist(ordered[i]) + 0.001f)
        assertEquals(ordered, PageCoordinateMapper.orderQualityTilesByFocus(tiles.reversed(), focusX, focusY))
    }

    @Test
    fun tileGridCoversWholePageAtExtremeZoom() {
        val config = PageRenderConfig()
        val grid = PageRenderPlanner.tileGrid(595f, 842f, 15f, config)
        assertTrue(grid.columns * grid.tileSizePt >= 595f - 0.01f)
        assertTrue(grid.rows * grid.tileSizePt >= 842f - 0.01f)
        assertEquals(ceil(595f / grid.tileSizePt).toInt(), grid.columns)
        assertNotNull(grid.pixelLadder)
        // Extreme zoom keeps shrinking to the floor and remains sharp.
        val extreme = PageRenderPlanner.tileGrid(595f, 842f, 1000f, config)
        assertEquals(PageRenderPlanner.MIN_TILE_SIZE_PT, extreme.tileSizePt, 0.001f)
        assertTrue(extreme.columns * extreme.tileSizePt >= 595f - 0.01f)
    }
}
