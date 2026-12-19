package dev.pumpkinlabs.pulp.core.common.reader

import dev.pumpkinlabs.pulp.core.common.annotation.AnnotationGeometry
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min

data class BaseScreenPoint(val x: Float, val y: Float)
data class PagePointF(val x: Float, val y: Float)

data class TileSpec(
    val pageIndex: Int,
    val column: Int,
    val row: Int,
    /** Tile bounds in base-orientation content pixels. */
    val baseRect: PixelRect,
    /** Clip rectangle in PDF page points (base orientation). */
    val pageClipLeft: Float,
    val pageClipTop: Float,
    val pageClipRight: Float,
    val pageClipBottom: Float,
    val pixelWidth: Int,
    val pixelHeight: Int,
)

/**
 * Maps between annotation page points (PDF points, base orientation), base-orientation screen
 * pixels and rotated/displayed content pixels. All viewer rotation is applied here, so stored
 * annotations never depend on the current view rotation, zoom or display density.
 */
object PageCoordinateMapper {

    fun baseRectPx(slot: PageSlot): PixelRect {
        val cx = slot.rect.centerX
        val cy = slot.rect.centerY
        return PixelRect(cx - slot.baseWidthPx / 2f, cy - slot.baseHeightPx / 2f, slot.baseWidthPx, slot.baseHeightPx)
    }

    fun pageToView(slot: PageSlot, pageX: Float, pageY: Float): BaseScreenPoint {
        val base = baseRectPx(slot)
        val px = base.left + pageX * slot.scale
        val py = base.top + pageY * slot.scale
        val deg = slot.rotationSteps * 90f
        val (rx, ry) = if (deg == 0f) px to py else AnnotationGeometry.rotateAround(px, py, slot.rect.centerX, slot.rect.centerY, deg)
        return BaseScreenPoint(rx, ry)
    }

    fun viewToPage(slot: PageSlot, viewX: Float, viewY: Float): PagePointF {
        val deg = slot.rotationSteps * 90f
        val (ux, uy) = if (deg == 0f) viewX to viewY else AnnotationGeometry.rotateAround(viewX, viewY, slot.rect.centerX, slot.rect.centerY, -deg)
        val base = baseRectPx(slot)
        return PagePointF((ux - base.left) / slot.scale, (uy - base.top) / slot.scale)
    }

    /** Converts a view-space distance to page points. */
    fun viewLengthToPage(slot: PageSlot, lengthPx: Float): Float = lengthPx / slot.scale

    fun viewRectInBaseCoordinates(slot: PageSlot, view: PixelRect): PixelRect {
        val deg = slot.rotationSteps * 90f
        val corners = listOf(
            view.left to view.top,
            view.right to view.top,
            view.right to view.bottom,
            view.left to view.bottom,
        ).map { (x, y) ->
            if (deg == 0f) x to y else AnnotationGeometry.rotateAround(x, y, slot.rect.centerX, slot.rect.centerY, -deg)
        }
        return PixelRect(
            corners.minOf { it.first },
            corners.minOf { it.second },
            corners.maxOf { it.first } - corners.minOf { it.first },
            corners.maxOf { it.second } - corners.minOf { it.second },
        )
    }

    /**
     * Computes the visible tiles for a page at a given viewport. Tiles are expressed in the
     * page's base orientation; the renderer draws them with the viewer rotation transform.
     * Kept for compatibility with the base-pixel tile grid; the live reader uses
     * [visibleQualityTiles], which reuses page-point tiles across zoom steps.
     */
    fun visibleTiles(
        slot: PageSlot,
        scrollX: Float,
        scrollY: Float,
        viewportWidth: Float,
        viewportHeight: Float,
        tileSizePx: Int = 768,
        overscanPx: Float = 64f,
    ): List<TileSpec> {
        val tile = tileSizePx.coerceAtLeast(128)
        val viewport = PixelRect(
            scrollX - overscanPx,
            scrollY - overscanPx,
            viewportWidth + 2f * overscanPx,
            viewportHeight + 2f * overscanPx,
        )
        if (!slot.rect.intersects(viewport)) return emptyList()
        val base = baseRectPx(slot)
        val visibleBase = viewRectInBaseCoordinates(slot, viewport).intersect(base) ?: return emptyList()
        val cols = ceil(base.width / tile).toInt().coerceAtLeast(1)
        val rows = ceil(base.height / tile).toInt().coerceAtLeast(1)
        val minCol = floor((visibleBase.left - base.left) / tile).toInt().coerceIn(0, cols - 1)
        val maxCol = floor((visibleBase.right - base.left - 0.01f) / tile).toInt().coerceIn(0, cols - 1)
        val minRow = floor((visibleBase.top - base.top) / tile).toInt().coerceIn(0, rows - 1)
        val maxRow = floor((visibleBase.bottom - base.top - 0.01f) / tile).toInt().coerceIn(0, rows - 1)
        val result = ArrayList<TileSpec>()
        for (row in minRow..maxRow) {
            for (col in minCol..maxCol) {
                val left = base.left + col * tile
                val top = base.top + row * tile
                val width = min(tile.toFloat(), base.right - left)
                val height = min(tile.toFloat(), base.bottom - top)
                if (width <= 0.5f || height <= 0.5f) continue
                val rect = PixelRect(left, top, width, height)
                // Skip clipped corners that don't actually intersect the viewport (rotated pages).
                if (!rotatedRectIntersects(slot, rect, viewport)) continue
                result.add(
                    TileSpec(
                        pageIndex = slot.pageIndex,
                        column = col,
                        row = row,
                        baseRect = rect,
                        pageClipLeft = max(0f, (left - base.left) / slot.scale),
                        pageClipTop = max(0f, (top - base.top) / slot.scale),
                        pageClipRight = min(slot.baseWidthPt, (left + width - base.left) / slot.scale),
                        pageClipBottom = min(slot.baseHeightPt, (top + height - base.top) / slot.scale),
                        pixelWidth = ceil(width).toInt().coerceAtLeast(1),
                        pixelHeight = ceil(height).toInt().coerceAtLeast(1),
                    ),
                )
            }
        }
        return result
    }

    /**
     * Visible tiles on a fixed PDF-point grid ([PageRenderPlanner.tileGrid]). Clip rectangles
     * stay stable across small zoom changes while pixel dimensions move on a coarse ladder, so
     * pinch-zooming reuses cached tiles instead of creating a new key on every frame. The returned
     * [TileSpec.baseRect] is in current content pixels and [TileSpec.pixelWidth] may be larger than
     * the displayed rect; drawing it into [TileSpec.baseRect] with filtering yields a supersampled
     * tile without blank flashes.
     */
    fun visibleQualityTiles(
        slot: PageSlot,
        scrollX: Float,
        scrollY: Float,
        viewportWidth: Float,
        viewportHeight: Float,
        grid: TileGrid,
        overscanPx: Float = 64f,
    ): List<TileSpec> {
        if (slot.scale <= 0f || slot.baseWidthPt <= 0f || slot.baseHeightPt <= 0f) return emptyList()
        val viewport = PixelRect(
            scrollX - overscanPx,
            scrollY - overscanPx,
            viewportWidth + 2f * overscanPx,
            viewportHeight + 2f * overscanPx,
        )
        if (!slot.rect.intersects(viewport)) return emptyList()
        val base = baseRectPx(slot)
        val visibleBase = viewRectInBaseCoordinates(slot, viewport).intersect(base) ?: return emptyList()
        val pageLeft = ((visibleBase.left - base.left) / slot.scale).coerceIn(0f, slot.baseWidthPt)
        val pageTop = ((visibleBase.top - base.top) / slot.scale).coerceIn(0f, slot.baseHeightPt)
        val pageRight = ((visibleBase.right - base.left) / slot.scale).coerceIn(0f, slot.baseWidthPt)
        val pageBottom = ((visibleBase.bottom - base.top) / slot.scale).coerceIn(0f, slot.baseHeightPt)
        if (pageRight - pageLeft <= 0.01f || pageBottom - pageTop <= 0.01f) return emptyList()

        val tilePt = grid.tileSizePt.coerceAtLeast(16f)
        val cols = grid.columns.coerceAtLeast(1)
        val rows = grid.rows.coerceAtLeast(1)
        val minCol = floor(pageLeft / tilePt).toInt().coerceIn(0, cols - 1)
        val maxCol = floor(((pageRight - 0.001f) / tilePt)).toInt().coerceIn(0, cols - 1)
        val minRow = floor(pageTop / tilePt).toInt().coerceIn(0, rows - 1)
        val maxRow = floor(((pageBottom - 0.001f) / tilePt)).toInt().coerceIn(0, rows - 1)
        val result = ArrayList<TileSpec>()
        for (row in minRow..maxRow) {
            for (col in minCol..maxCol) {
                val clipLeft = col * tilePt
                val clipTop = row * tilePt
                val clipRight = min(slot.baseWidthPt, clipLeft + tilePt)
                val clipBottom = min(slot.baseHeightPt, clipTop + tilePt)
                if (clipRight - clipLeft <= 0.01f || clipBottom - clipTop <= 0.01f) continue
                val left = base.left + clipLeft * slot.scale
                val top = base.top + clipTop * slot.scale
                val width = (clipRight - clipLeft) * slot.scale
                val height = (clipBottom - clipTop) * slot.scale
                if (width <= 0.5f || height <= 0.5f) continue
                val rect = PixelRect(left, top, width, height)
                if (!rotatedRectIntersects(slot, rect, viewport)) continue
                val bucketW = PageRenderPlanner.bucketTileWidth(width, grid.pixelLadder)
                var bucketH = ceil(bucketW * (height / width)).toInt().coerceAtLeast(1)
                var finalW = bucketW
                val maxPixels = 8_000_000L
                if (finalW.toLong() * bucketH.toLong() > maxPixels) {
                    val k = kotlin.math.sqrt(maxPixels.toDouble() / (finalW.toDouble() * bucketH))
                    finalW = (finalW * k).toInt().coerceAtLeast(64)
                    bucketH = ceil(finalW * (height / width)).toInt().coerceAtLeast(1)
                }
                result.add(
                    TileSpec(
                        pageIndex = slot.pageIndex,
                        column = col,
                        row = row,
                        baseRect = rect,
                        pageClipLeft = clipLeft,
                        pageClipTop = clipTop,
                        pageClipRight = clipRight,
                        pageClipBottom = clipBottom,
                        pixelWidth = finalW,
                        pixelHeight = bucketH,
                    ),
                )
            }
        }
        return result
    }

    /**
     * Orders tiles for rendering by distance from [focusX]/[focusY] (normally the viewport center)
     * so the area the reader is looking at sharpens first while the rest of the visible tiles
     * render. Intended for unrotated (base-orientation) tile requests.
     */
    fun orderQualityTilesByFocus(tiles: List<TileSpec>, focusX: Float, focusY: Float): List<TileSpec> {
        if (tiles.size <= 1) return tiles
        fun distanceSq(tile: TileSpec): Float {
            val cx = tile.baseRect.left + tile.baseRect.width * 0.5f
            val cy = tile.baseRect.top + tile.baseRect.height * 0.5f
            val dx = cx - focusX
            val dy = cy - focusY
            return dx * dx + dy * dy
        }
        // Deterministic tie-breaks make the order independent of the input list order.
        return tiles.sortedWith(
            compareBy<TileSpec> { distanceSq(it) }
                .thenBy { it.pageIndex }
                .thenBy { it.column }
                .thenBy { it.row },
        )
    }

    private fun rotatedRectIntersects(slot: PageSlot, rect: PixelRect, viewport: PixelRect): Boolean {
        if (slot.rotationSteps % 4 == 0) return rect.intersects(viewport)
        val deg = slot.rotationSteps * 90f
        val corners = listOf(
            rect.left to rect.top,
            rect.right to rect.top,
            rect.right to rect.bottom,
            rect.left to rect.bottom,
        ).map { (x, y) -> AnnotationGeometry.rotateAround(x, y, slot.rect.centerX, slot.rect.centerY, deg) }
        val rotated = PixelRect(
            corners.minOf { it.first },
            corners.minOf { it.second },
            corners.maxOf { it.first } - corners.minOf { it.first },
            corners.maxOf { it.second } - corners.minOf { it.second },
        )
        return rotated.intersects(viewport)
    }
}
