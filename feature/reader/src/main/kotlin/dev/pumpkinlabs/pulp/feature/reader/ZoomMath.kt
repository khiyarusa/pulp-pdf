package dev.pumpkinlabs.pulp.feature.reader

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size

/** Current zoom transform of the reader page surface. */
data class ZoomState(val zoom: Float = 1f, val offset: Offset = Offset.Zero)

/**
 * Pure anchored-zoom math for the reader. All coordinates are in pixels; the content is scaled
 * around the viewport centre and translated by [ZoomState.offset].
 */
object ZoomMath {
    const val MIN_ZOOM = 1f
    const val MAX_ZOOM = 5f
    const val DOUBLE_TAP_ZOOM = 2.4f

    fun transform(
        current: ZoomState,
        zoomChange: Float,
        pan: Offset,
        centroid: Offset,
        viewport: Size,
        minZoom: Float = MIN_ZOOM,
        maxZoom: Float = MAX_ZOOM,
    ): ZoomState {
        if (viewport.width <= 0f || viewport.height <= 0f) return current
        val newZoom = (current.zoom * zoomChange).coerceIn(minZoom, maxZoom)
        val center = Offset(viewport.width / 2f, viewport.height / 2f)
        val contentPoint = (centroid - center - current.offset) / current.zoom
        var newOffset = centroid - center - contentPoint * newZoom + pan
        val maxX = (newZoom - 1f) * viewport.width / 2f
        val maxY = (newZoom - 1f) * viewport.height / 2f
        newOffset = Offset(newOffset.x.coerceIn(-maxX, maxX), newOffset.y.coerceIn(-maxY, maxY))
        return if (newZoom <= minZoom + 0.001f) ZoomState(1f, Offset.Zero) else ZoomState(newZoom, newOffset)
    }

    fun doubleTap(current: ZoomState, tap: Offset, viewport: Size, targetZoom: Float = DOUBLE_TAP_ZOOM): ZoomState {
        if (viewport.width <= 0f || viewport.height <= 0f) return current
        if (current.zoom > 1.05f) return ZoomState(1f, Offset.Zero)
        return transform(ZoomState(1f, Offset.Zero), targetZoom, Offset.Zero, tap, viewport)
    }

    /** Zooms to an absolute [targetZoom] keeping the content point under [centroid] fixed. */
    fun zoomAround(
        current: ZoomState,
        targetZoom: Float,
        centroid: Offset,
        viewport: Size,
        minZoom: Float = MIN_ZOOM,
        maxZoom: Float = MAX_ZOOM,
    ): ZoomState {
        if (viewport.width <= 0f || viewport.height <= 0f) return current
        if (!targetZoom.isFinite()) return current
        val clamped = targetZoom.coerceIn(minZoom, maxZoom)
        if (current.zoom <= 0.0001f) return ZoomState(clamped, Offset.Zero)
        return transform(current, clamped / current.zoom, Offset.Zero, centroid, viewport, minZoom, maxZoom)
    }

    /** Multiplies the current zoom by [factor] around the viewport centre (zoom buttons). */
    fun stepZoom(current: ZoomState, factor: Float, viewport: Size): ZoomState =
        zoomAround(current, current.zoom * factor, Offset(viewport.width / 2f, viewport.height / 2f), viewport)

    /**
     * Zoom factor that makes a page of [pageAspect] (width / height) fill the available width,
     * given the viewport and the horizontal/vertical padding used by the reader sheet.
     */
    fun fitWidthZoom(viewport: Size, pageAspect: Float, horizontalPaddingPx: Float, verticalPaddingPx: Float): Float {
        if (viewport.width <= 0f || viewport.height <= 0f || pageAspect <= 0f) return 1f
        val availableWidth = (viewport.width - horizontalPaddingPx).coerceAtLeast(1f)
        val availableHeight = (viewport.height - verticalPaddingPx).coerceAtLeast(1f)
        val sheetWidth = minOf(availableWidth, availableHeight * pageAspect)
        if (sheetWidth <= 0f) return 1f
        return (availableWidth / sheetWidth).coerceIn(MIN_ZOOM, MAX_ZOOM)
    }
}
