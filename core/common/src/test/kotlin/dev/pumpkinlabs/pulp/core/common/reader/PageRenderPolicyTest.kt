package dev.pumpkinlabs.pulp.core.common.reader

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PageRenderPolicyTest {
    private val config = PageRenderConfig()

    @Test
    fun quantizeIsDeterministicAndRespectsLimits() {
        val a = PageRenderPlanner.quantize(595f, 842f, 1000f, config)
        val b = PageRenderPlanner.quantize(595f, 842f, 1000f, config)
        assertEquals(a, b)
        assertEquals(0, a.width % config.dimensionQuantumPx)
        assertTrue(maxOf(a.width, a.height) <= config.maxDimensionPx)
        assertTrue(a.pixels <= config.maxPixels)

        val huge = PageRenderPlanner.quantize(2000f, 3000f, 50_000f, config)
        assertTrue(maxOf(huge.width, huge.height) <= config.maxDimensionPx)
        assertTrue(huge.pixels <= config.maxPixels)
        assertEquals(2000f / 3000f, huge.width.toFloat() / huge.height.toFloat(), 0.02f)

        val extreme = PageRenderPlanner.quantize(10f, 100_000f, 2000f, config)
        assertTrue(extreme.width >= 32 && extreme.height >= 32)
        assertTrue(maxOf(extreme.width, extreme.height) <= config.maxDimensionPx)
    }

    @Test
    fun previewIsSmallButLegible() {
        val preview = PageRenderPlanner.previewSize(595f, 842f, config)
        assertTrue(preview.width in 512..(config.previewMaxWidthPx + config.dimensionQuantumPx))
        assertTrue(preview.height > preview.width)
        assertEquals(595f / 842f, preview.width.toFloat() / preview.height.toFloat(), 0.02f)
    }

    @Test
    fun detailTargetRespectsBudgetAndAspect() {
        val limited = PageRenderPlanner.detailTarget(4000f, 5600f, 595f, 842f, perPagePixelBudget = 1_000_000, config = config)
        assertTrue(limited.budgetLimited)
        assertTrue(limited.size.pixels <= 1_000_000)
        assertEquals(595f / 842f, limited.size.width.toFloat() / limited.size.height.toFloat(), 0.03f)
        assertTrue(PageRenderPlanner.shouldUseTiles(4000f, 5600f, 1_000_000, config))

        val unconstrained = PageRenderPlanner.detailTarget(600f, 2000f, 595f, 842f, perPagePixelBudget = 4_000_000, config = config)
        assertFalse(unconstrained.budgetLimited)
        assertTrue(unconstrained.size.width >= 600)
        assertEquals(595f / 842f, unconstrained.size.width.toFloat() / unconstrained.size.height.toFloat(), 0.03f)
        // Desired height is respected when it is the tighter constraint.
        val heightLimited = PageRenderPlanner.detailTarget(600f, 700f, 595f, 842f, perPagePixelBudget = 4_000_000, config = config)
        assertTrue(heightLimited.size.height <= 732)
        assertTrue(heightLimited.size.width < 600)
    }

    @Test
    fun tileGridShrinksOnlyAtThresholdsAndBucketsAreSticky() {
        val grid256 = PageRenderPlanner.tileGrid(595f, 842f, pixelsPerPoint = 1f, config = config)
        assertEquals(256f, grid256.tileSizePt, 0.001f)
        val gridAgain = PageRenderPlanner.tileGrid(595f, 842f, pixelsPerPoint = 1.4f, config = config)
        assertEquals(grid256, gridAgain)

        val zoomed = PageRenderPlanner.tileGrid(595f, 842f, pixelsPerPoint = 12f, config = config)
        assertTrue(zoomed.tileSizePt < grid256.tileSizePt)
        assertTrue(zoomed.tileSizePt * 12f <= config.tilePixelLadder.last() + 0.01f)

        val bucketA = PageRenderPlanner.bucketTileWidth(200f, config.tilePixelLadder)
        val bucketB = PageRenderPlanner.bucketTileWidth(220f, config.tilePixelLadder)
        assertEquals(bucketA, bucketB)
        assertTrue(bucketA >= 220)
        assertEquals(config.tilePixelLadder.last(), PageRenderPlanner.bucketTileWidth(10_000f, config.tilePixelLadder))
    }

    @Test
    fun renderKeysIncludeGenerationClipSizeAndRotation() {
        val k1 = RenderKeys.tile(1, 0, 0, 0, 0f, 0f, 256f, 256f, 512, 512)
        val k2 = RenderKeys.tile(2, 0, 0, 0, 0f, 0f, 256f, 256f, 512, 512)
        val k3 = RenderKeys.tile(1, 0, 0, 0, 0f, 0f, 256f, 512f, 512, 512)
        val k4 = RenderKeys.tile(1, 0, 0, 0, 0f, 0f, 256f, 256f, 512, 512, rotationQuarterTurns = 1)
        assertNotEquals(k1, k2)
        assertNotEquals(k1, k3)
        assertNotEquals(k1, k4)
        assertEquals(k1, RenderKeys.tile(1, 0, 0, 0, 0f, 0f, 256f, 256f, 512, 512))
        assertNotEquals(RenderKeys.preview(1, 0, PixelSize(320, 452)), RenderKeys.full(1, 0, PixelSize(320, 452)))
    }

    @Test
    fun lodDirectoryKeepsPreviousBitmapWhileTargetRenders() {
        val dir = LodDirectory()
        val preview = PixelSize(320, 452)
        val fullSmall = PixelSize(640, 906)
        val fullTarget = PixelSize(1280, 1810)
        dir.record(LodDirectory.Entry(RenderKeys.preview(1, 0, preview), 0, preview.width, preview.height, RenderTier.PREVIEW))
        var res = dir.resolve(0, 1280, 1810)
        assertNotNull(res.entry)
        assertEquals(RenderTier.PREVIEW, res.entry!!.tier)
        assertTrue(res.needsTarget)
        assertFalse(res.exact)

        dir.record(LodDirectory.Entry(RenderKeys.full(1, 0, fullSmall), 0, fullSmall.width, fullSmall.height, RenderTier.FULL))
        res = dir.resolve(0, 1280, 1810)
        assertEquals(fullSmall.width, res.entry!!.widthPx)
        assertTrue(res.needsTarget)

        dir.record(LodDirectory.Entry(RenderKeys.full(1, 0, fullTarget), 0, fullTarget.width, fullTarget.height, RenderTier.FULL))
        res = dir.resolve(0, 1280, 1810)
        assertTrue(res.exact)
        assertFalse(res.needsTarget)

        // A larger cached bucket is used downscaled instead of requesting another render.
        val bigger = PixelSize(1664, 2354)
        dir.record(LodDirectory.Entry(RenderKeys.full(1, 0, bigger), 0, bigger.width, bigger.height, RenderTier.FULL))
        res = dir.resolve(0, 1400, 1980)
        assertNotNull(res.entry)
        assertFalse(res.needsTarget)
        assertTrue(res.entry!!.widthPx >= 1400)

        dir.clear()
        res = dir.resolve(0, 1280, 1810)
        assertNull(res.entry)
        assertTrue(res.needsTarget)
    }

    @Test
    fun lodDirectoryBoundsBucketsAndReplacesPreview() {
        val dir = LodDirectory()
        val oldPreview = PixelSize(320, 452)
        dir.record(LodDirectory.Entry(RenderKeys.preview(1, 0, oldPreview), 0, 320, 452, RenderTier.PREVIEW))
        repeat(6) { i ->
            val size = PixelSize(320 * (i + 2), 452 * (i + 2))
            dir.record(LodDirectory.Entry(RenderKeys.full(1, 0, size), 0, size.width, size.height, RenderTier.FULL))
        }
        assertTrue(dir.entriesForPage(0).count { it.tier == RenderTier.FULL } <= LodDirectory.MAX_FULL_BUCKETS_PER_PAGE)
        val newPreview = PixelSize(480, 678)
        dir.record(LodDirectory.Entry(RenderKeys.preview(1, 0, newPreview), 0, 480, 678, RenderTier.PREVIEW))
        assertEquals(1, dir.entriesForPage(0).count { it.tier == RenderTier.PREVIEW })
        assertEquals(480, dir.previewFor(0)!!.widthPx)
        dir.removePage(0)
        assertEquals(0, dir.size())
    }
}
