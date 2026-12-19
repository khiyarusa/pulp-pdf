package dev.pumpkinlabs.pulp.core.common.reader

import kotlin.math.ceil
import kotlin.math.roundToInt
import kotlin.math.sqrt

/** Pixel dimensions of a rendered bitmap. */
data class PixelSize(val width: Int, val height: Int) {
    init {
        require(width > 0 && height > 0) { "Render dimensions must be positive" }
    }

    val pixels: Long get() = width.toLong() * height.toLong()
}

/** Rendering configuration shared by the LOD planner and the Android bitmap cache. */
data class PageRenderConfig(
    val previewMaxWidthPx: Int = 720,
    val maxDimensionPx: Int = 4096,
    val maxPixels: Int = 24_000_000,
    val dimensionQuantumPx: Int = 32,
    /** Target tile edge in PDF points; smaller grids are selected automatically at extreme zoom. */
    val tileSizePt: Float = 256f,
    /** Tile pixel-width ladder; buckets are reused while pinching instead of re-rendering each frame. */
    val tilePixelLadder: List<Int> = listOf(128, 160, 192, 224, 256, 320, 384, 448, 512, 640, 768, 896, 1024, 1280, 1536),
)

data class DetailTarget(
    val size: PixelSize,
    val budgetLimited: Boolean,
)

/**
 * Pure resolution-bucket planner. Pages are rendered at a small preview first and refined to
 * quantized full-page buckets or visible tiles. Quantization is deliberately deterministic so cache
 * keys can be compared and tested without Android.
 */
object PageRenderPlanner {

    fun quantize(baseWidthPt: Float, baseHeightPt: Float, targetWidthPx: Float, config: PageRenderConfig): PixelSize {
        val safeBaseW = baseWidthPt.coerceAtLeast(0.01f)
        val safeBaseH = baseHeightPt.coerceAtLeast(0.01f)
        var w = targetWidthPx.coerceAtLeast(32f)
        var h = w * (safeBaseH / safeBaseW)
        val quantum = config.dimensionQuantumPx.coerceAtLeast(1).toFloat()

        val maxDim = config.maxDimensionPx.coerceAtLeast(64).toFloat()
        val longSide = maxOf(w, h)
        if (longSide > maxDim) {
            val k = maxDim / longSide
            w *= k
            h *= k
        }
        val maxArea = config.maxPixels.toDouble().coerceAtLeast(1024.0)
        var area = w.toDouble() * h.toDouble()
        if (area > maxArea) {
            val k = sqrt(maxArea / area).toFloat()
            w *= k
            h *= k
        }
        val safeQuantum = quantum.roundToInt().coerceAtLeast(1)
        val qw = (ceil(w / quantum) * quantum).roundToInt().coerceAtLeast(safeQuantum)
        val qh = (qw * (safeBaseH / safeBaseW)).roundToInt().coerceAtLeast(safeQuantum)
        // Guard against extreme aspect ratios and integer overflow after quantization.
        val maxDimInt = config.maxDimensionPx.coerceAtLeast(64)
        val maxPixels = config.maxPixels.toDouble().coerceAtLeast(1024.0)
        if (qw.toLong() * qh.toLong() > maxPixels || qw > maxDimInt || qh > maxDimInt) {
            var rw = qw.toDouble()
            var rh = qh.toDouble()
            val dimK = minOf(1.0, maxDimInt / maxOf(rw, rh))
            rw *= dimK
            rh *= dimK
            val areaK = minOf(1.0, sqrt(maxPixels / (rw * rh).coerceAtLeast(1.0)))
            rw *= areaK
            rh *= areaK
            return PixelSize(
                rw.roundToInt().coerceIn(safeQuantum, maxDimInt),
                rh.roundToInt().coerceIn(safeQuantum, maxDimInt),
            )
        }
        return PixelSize(qw.coerceAtMost(maxDimInt), qh.coerceAtMost(maxDimInt))
    }

    /** Small, fast bitmap shown while a sharper bucket renders and kept as a zoom fallback. */
    fun previewSize(baseWidthPt: Float, baseHeightPt: Float, config: PageRenderConfig): PixelSize =
        quantize(
            baseWidthPt,
            baseHeightPt,
            minOf(baseWidthPt * 8f, config.previewMaxWidthPx.toFloat()).coerceAtLeast(64f),
            config,
        )

    fun detailTarget(
        desiredWidthPx: Float,
        desiredHeightPx: Float,
        baseWidthPt: Float,
        baseHeightPt: Float,
        perPagePixelBudget: Int,
        config: PageRenderConfig,
    ): DetailTarget {
        // Respect the caller's desired height when it is the limiting dimension (e.g. fit-page tall pages).
        val budget = perPagePixelBudget.coerceAtLeast(262_144)
        val safeBaseW = baseWidthPt.coerceAtLeast(0.01f)
        val safeBaseH = baseHeightPt.coerceAtLeast(0.01f)
        val aspect = safeBaseH / safeBaseW
        var w = desiredWidthPx.coerceAtLeast(64f)
        var h = w * aspect
        if (desiredHeightPx > 1f && h > desiredHeightPx) {
            w = (desiredHeightPx / aspect).coerceAtLeast(64f)
            h = w * aspect
        }
        val maxDim = config.maxDimensionPx.coerceAtLeast(64).toFloat()
        var limited = false
        if (maxOf(w, h) > maxDim) {
            val k = maxDim / maxOf(w, h)
            w *= k
            h *= k
            limited = true
        }
        val area = w.toDouble() * h.toDouble()
        if (area > budget) {
            val k = sqrt(budget / area).toFloat()
            w *= k
            h *= k
            limited = true
        }
        val quantized = quantize(safeBaseW, safeBaseH, w, config)
        if (limited && quantized.pixels > budget) {
            val k = sqrt(budget.toDouble() / quantized.pixels.toDouble()) * 0.98
            val rw = (quantized.width * k).roundToInt().coerceAtLeast(32)
            return DetailTarget(quantize(safeBaseW, safeBaseH, rw.toFloat(), config), budgetLimited = true)
        }
        return DetailTarget(quantized, limited)
    }

    fun shouldUseTiles(
        desiredWidthPx: Float,
        desiredHeightPx: Float,
        perPagePixelBudget: Int,
        config: PageRenderConfig = PageRenderConfig(),
    ): Boolean =
        desiredWidthPx.toDouble() * desiredHeightPx.toDouble() > perPagePixelBudget.toDouble() ||
            maxOf(desiredWidthPx, desiredHeightPx) > config.maxDimensionPx

    /**
     * Picks the tile grid size in PDF points and the pixel-width bucket for a page at the given
     * zoom. Grid size shrinks only at discrete zoom thresholds and pixel sizes move on a fixed
     * ladder, so pinching does not churn through an unbounded set of cache keys.
     */
    fun tileGrid(
        baseWidthPt: Float,
        baseHeightPt: Float,
        pixelsPerPoint: Float,
        config: PageRenderConfig = PageRenderConfig(),
    ): TileGrid {
        val pxPerPt = pixelsPerPoint.coerceAtLeast(0.01f)
        val ladder = config.tilePixelLadder.filter { it > 0 }.sorted().ifEmpty { listOf(512, 1024) }
        val maxTilePx = ladder.last().toFloat()
        var tilePt = config.tileSizePt.coerceIn(MIN_TILE_SIZE_PT, 1024f)
        // Shrink the page-point grid at extreme zoom so a tile's rendered pixel bucket always
        // stays at or above its on-screen pixel size. Stopping at 32pt (the old floor) capped sharp
        // zoom around 8x on dense screens and forced blurry upscaled tiles above that.
        while (tilePt * pxPerPt > maxTilePx && tilePt > MIN_TILE_SIZE_PT) {
            tilePt = maxOf(MIN_TILE_SIZE_PT, tilePt / 2f)
        }
        val cols = ceil(baseWidthPt.coerceAtLeast(0.01f) / tilePt).toInt().coerceAtLeast(1)
        val rows = ceil(baseHeightPt.coerceAtLeast(0.01f) / tilePt).toInt().coerceAtLeast(1)
        return TileGrid(tileSizePt = tilePt, columns = cols, rows = rows, pixelLadder = ladder)
    }

    /** A tile is never smaller than this many PDF points, even at very high zoom. */
    const val MIN_TILE_SIZE_PT: Float = 4f

    /** Chooses the smallest ladder bucket that is at least [desiredPx] (clamped to the ends). */
    fun bucketTileWidth(desiredPx: Float, ladder: List<Int>): Int {
        val sorted = ladder.filter { it > 0 }.sorted().ifEmpty { listOf(512, 1024) }
        return sorted.firstOrNull { it >= desiredPx.ceilToInt() } ?: sorted.last()
    }

    private fun Float.ceilToInt(): Int = kotlin.math.ceil(this).toInt()
}

data class TileGrid(
    val tileSizePt: Float,
    val columns: Int,
    val rows: Int,
    val pixelLadder: List<Int>,
)

enum class RenderTier { PREVIEW, FULL, TILE }

object RenderKeys {
    fun preview(generation: Long, pageIndex: Int, size: PixelSize): String =
        "g$generation:p:$pageIndex:${size.width}x${size.height}"

    fun full(generation: Long, pageIndex: Int, size: PixelSize): String =
        "g$generation:f:$pageIndex:${size.width}x${size.height}"

    fun tile(
        generation: Long,
        pageIndex: Int,
        column: Int,
        row: Int,
        clipLeftPt: Float,
        clipTopPt: Float,
        clipRightPt: Float,
        clipBottomPt: Float,
        pixelWidth: Int,
        pixelHeight: Int,
        rotationQuarterTurns: Int = 0,
    ): String = buildString {
        append("g").append(generation)
        append(":t:").append(pageIndex)
        append(":").append(column).append(",").append(row)
        append(":").append(milli(clipLeftPt)).append(",").append(milli(clipTopPt))
        append(",").append(milli(clipRightPt)).append(",").append(milli(clipBottomPt))
        append(":").append(pixelWidth).append("x").append(pixelHeight)
        append(":r").append(rotationQuarterTurns.mod(4))
    }

    private fun milli(value: Float): Int = (value * 1000f).roundToInt()
}

/**
 * Index of cached full-page bitmaps and previews. The Android renderer stores bitmaps in an LruCache
 * keyed by [RenderKeys]; this directory answers the critical question "which valid bitmap should
 * be drawn right now?" without ever requiring the exact target bucket to exist. That guarantees a
 * page keeps its previous valid pixels while a sharper bucket renders or when a render fails.
 */
class LodDirectory {
    data class Entry(
        val key: String,
        val pageIndex: Int,
        val widthPx: Int,
        val heightPx: Int,
        val tier: RenderTier,
    )

    data class Resolution(
        val entry: Entry?,
        /** True when a full-resolution render at or above the desired size should be requested. */
        val needsTarget: Boolean,
        /** True when [entry] is the exact full target bucket. */
        val exact: Boolean,
    )

    private val byPage = HashMap<Int, ArrayList<Entry>>()
    private val pageByKey = HashMap<String, Int>()

    fun record(entry: Entry) {
        remove(entry.key)
        val list = byPage.getOrPut(entry.pageIndex) { ArrayList() }
        if (entry.tier == RenderTier.PREVIEW) {
            // Exactly one preview per page; a newer preview supersedes the older one.
            val stale = list.filter { it.tier == RenderTier.PREVIEW }
            stale.forEach { pageByKey.remove(it.key) }
            list.removeAll(stale)
        }
        list.add(entry)
        pageByKey[entry.key] = entry.pageIndex
        // Full-page buckets per page are bounded; tiles live in the tile cache and are not indexed here.
        val fulls = list.filter { it.tier == RenderTier.FULL }
        if (fulls.size > MAX_FULL_BUCKETS_PER_PAGE) {
            fulls.sortedBy { it.widthPx }.take(fulls.size - MAX_FULL_BUCKETS_PER_PAGE).forEach { remove(it.key) }
        }
    }

    fun remove(key: String): Entry? {
        val page = pageByKey.remove(key) ?: return null
        val list = byPage[page] ?: return null
        val idx = list.indexOfFirst { it.key == key }
        if (idx < 0) return null
        val removed = list.removeAt(idx)
        if (list.isEmpty()) byPage.remove(page)
        return removed
    }

    fun removePage(pageIndex: Int) {
        val list = byPage.remove(pageIndex).orEmpty()
        list.forEach { pageByKey.remove(it.key) }
    }

    fun clear() {
        byPage.clear()
        pageByKey.clear()
    }

    fun entriesForPage(pageIndex: Int): List<Entry> = byPage[pageIndex]?.toList() ?: emptyList()

    fun previewFor(pageIndex: Int): Entry? = byPage[pageIndex]?.firstOrNull { it.tier == RenderTier.PREVIEW }

    fun size(): Int = pageByKey.size

    /**
     * Chooses the best cached bitmap for [pageIndex] at the requested full target.
     *
     * Preference order:
     * 1. exact full target bucket;
     * 2. the smallest full bucket that is at least as large as the target (drawn downscaled);
     * 3. the largest full bucket below the target (drawn upscaled while target renders);
     * 4. the preview bitmap (drawn upscaled while target renders);
     * 5. no bitmap, target requested.
     */
    fun resolve(pageIndex: Int, targetWidthPx: Int, targetHeightPx: Int): Resolution {
        val list = byPage[pageIndex].orEmpty()
        if (list.isEmpty()) return Resolution(null, needsTarget = true, exact = false)

        val exact = list.firstOrNull {
            it.tier == RenderTier.FULL &&
                (it.widthPx == targetWidthPx && it.heightPx == targetHeightPx ||
                    (kotlin.math.abs(it.widthPx - targetWidthPx) <= 1 && kotlin.math.abs(it.heightPx - targetHeightPx) <= 1))
        }
        if (exact != null) return Resolution(exact, needsTarget = false, exact = true)

        val fulls = list.filter { it.tier == RenderTier.FULL }
        val higher = fulls.filter { it.widthPx >= targetWidthPx }.minWithOrNull(compareBy<Entry> { it.widthPx }.thenBy { it.heightPx })
        if (higher != null) return Resolution(higher, needsTarget = false, exact = false)

        val lowerFull = fulls.maxWithOrNull(compareBy<Entry> { it.widthPx }.thenBy { it.heightPx })
        val preview = list.firstOrNull { it.tier == RenderTier.PREVIEW }
        val fallback = when {
            lowerFull != null && (preview == null || lowerFull.widthPx >= preview.widthPx) -> lowerFull
            preview != null -> preview
            else -> lowerFull
        }
        if (fallback == null) return Resolution(null, needsTarget = true, exact = false)
        // A preview that is already larger than the target is sharp enough; no extra render needed.
        val needsTarget = fallback.widthPx < targetWidthPx
        return Resolution(fallback, needsTarget = needsTarget, exact = false)
    }

    companion object {
        const val MAX_FULL_BUCKETS_PER_PAGE = 4
    }
}
