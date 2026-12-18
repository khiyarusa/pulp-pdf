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
