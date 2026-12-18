package dev.pumpkinlabs.pulp.core.common.reader

import kotlin.math.abs

/**
 * Pure viewport math shared by the reader view and regression tests. Keeping zoom anchoring and
 * coordinate transforms deterministic means a page point under the user's fingers stays pinned to
 * the same physical PDF location at every zoom level, rotation and layout mode.
 */
object ViewportMath {

    data class ZoomResult(
        val layout: ReaderLayout,
        val scrollX: Float,
        val scrollY: Float,
        val anchorPageIndex: Int,
        val anchorPageX: Float,
        val anchorPageY: Float,
    )

    fun maxScrollX(layout: ReaderLayout): Float = maxOf(0f, layout.contentWidth - layout.viewportWidth)
    fun maxScrollY(layout: ReaderLayout): Float = maxOf(0f, layout.contentHeight - layout.viewportHeight)

    /**
     * Recomputes layout at [targetZoom] while keeping the page point previously under
     * ([focusViewX], [focusViewY]) under that same view-space point. Returns null when there is no
     * page under or near the focus point or the zoom is already at the requested value.
     */
    fun zoomAnchored(
        currentLayout: ReaderLayout,
        currentScrollX: Float,
        currentScrollY: Float,
        targetZoom: Float,
        focusViewX: Float,
        focusViewY: Float,
        pageSizesPt: List<dev.pumpkinlabs.pulp.core.common.model.PageSizePt>,
        mode: dev.pumpkinlabs.pulp.core.common.model.ReaderLayoutMode,
        fitMode: dev.pumpkinlabs.pulp.core.common.model.FitMode,
        rotationSteps: Int,
        rtl: Boolean,
        padding: Float,
        gap: Float,
        minZoom: Float = 0.5f,
        maxZoom: Float = 8f,
    ): ZoomResult? {
        if (currentLayout.pageCount == 0) return null
        val safeZoom = targetZoom.coerceIn(minZoom, maxZoom)
        if (abs(safeZoom - currentLayout.zoom) < 0.0005f) return null
        val slot = slotAtView(currentLayout, currentScrollX, currentScrollY, focusViewX, focusViewY)
            ?: return null
        val pagePoint = PageCoordinateMapper.viewToPage(
            slot,
            currentScrollX + focusViewX,
            currentScrollY + focusViewY,
        )
        val next = ReaderLayoutEngine.layout(
            pageSizesPt = pageSizesPt,
            viewportWidth = currentLayout.viewportWidth,
            viewportHeight = currentLayout.viewportHeight,
            mode = mode,
            fitMode = fitMode,
            zoom = safeZoom,
            rotationSteps = rotationSteps,
            rtl = rtl,
            padding = padding,
            gap = gap,
        )
        val newSlot = ReaderLayoutEngine.slotForPage(next, slot.pageIndex) ?: return null
        val newView = PageCoordinateMapper.pageToView(newSlot, pagePoint.x, pagePoint.y)
        val scrollX = (newView.x - focusViewX).coerceIn(0f, maxScrollX(next))
        val scrollY = (newView.y - focusViewY).coerceIn(0f, maxScrollY(next))
        return ZoomResult(next, scrollX, scrollY, slot.pageIndex, pagePoint.x, pagePoint.y)
    }

    fun slotAtView(layout: ReaderLayout, scrollX: Float, scrollY: Float, viewX: Float, viewY: Float): PageSlot? {
        val cx = scrollX + viewX
        val cy = scrollY + viewY
        ReaderLayoutEngine.pageAt(layout, cx, cy)?.let { return it }
        val visible = ReaderLayoutEngine.visiblePages(layout, scrollX, scrollY, 0f)
        return (visible.ifEmpty { layout.slots }).minByOrNull { slot ->
            val dx = maxOf(maxOf(slot.rect.left - cx, 0f), cx - slot.rect.right)
            val dy = maxOf(maxOf(slot.rect.top - cy, 0f), cy - slot.rect.bottom)
            dx * dx + dy * dy
        }
    }

    /**
     * Snap target after a fling/tap in paged modes. When zoomed in beyond the viewport, each axis
     * that already overflows keeps its current scroll offset so anchored zoom and free panning do
     * not jump back to the page edge on finger lift.
     */
    fun pagedSnapTarget(
        layout: ReaderLayout,
        scrollX: Float,
        scrollY: Float,
        zoom: Float,
        pageIndex: Int,
        rtl: Boolean,
    ): Pair<Float, Float> {
        val slot = ReaderLayoutEngine.slotForPage(layout, pageIndex) ?: return scrollX to scrollY
        val group = layout.slots.filter { it.groupIndex == slot.groupIndex }
        if (group.isEmpty()) return scrollX to scrollY
        val groupLeft = group.minOf { it.rect.left }
        val groupRight = group.maxOf { it.rect.right }
        val groupWidth = groupRight - groupLeft
        val maxX = maxScrollX(layout)
        val maxY = maxScrollY(layout)
        val targetX = if (zoom > 1.02f || groupWidth > layout.viewportWidth - 0.5f) {
            scrollX.coerceIn(0f, maxX)
        } else {
            val slotWidth = if (layout.slots.isEmpty()) layout.viewportWidth
            else layout.contentWidth / maxOf(1, layout.slots.map { it.groupIndex }.distinct().size)
            (slot.groupIndex * slotWidth).coerceIn(0f, maxX)
        }
        val targetY = if (zoom > 1.02f || slot.rect.height > layout.viewportHeight - 0.5f) {
            scrollY.coerceIn(0f, maxY)
        } else if (layout.contentHeight <= layout.viewportHeight + 0.5f) {
            0f
        } else {
            (slot.rect.top - layout.padding).coerceIn(0f, maxY)
        }
        return targetX to targetY
    }

    /** Converts a zoom fraction to a percent while keeping old behavior predictable. */
    fun zoomPercent(zoom: Float): Int = (zoom * 100f).toInt()
}
