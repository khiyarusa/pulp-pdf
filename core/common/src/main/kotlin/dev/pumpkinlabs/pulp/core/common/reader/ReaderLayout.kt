package dev.pumpkinlabs.pulp.core.common.reader

import dev.pumpkinlabs.pulp.core.common.model.FitMode
import dev.pumpkinlabs.pulp.core.common.model.PageSizePt
import dev.pumpkinlabs.pulp.core.common.model.ReaderLayoutMode
import kotlin.math.max
import kotlin.math.min

/** Rectangle in layout/content pixels, origin top-left. */
data class PixelRect(val left: Float, val top: Float, val width: Float, val height: Float) {
    val right: Float get() = left + width
    val bottom: Float get() = top + height
    val centerX: Float get() = left + width / 2f
    val centerY: Float get() = top + height / 2f

    fun intersects(other: PixelRect): Boolean =
        left < other.right && right > other.left && top < other.bottom && bottom > other.top

    fun contains(x: Float, y: Float): Boolean = x >= left && x <= right && y >= top && y <= bottom

    fun intersect(other: PixelRect): PixelRect? {
        val l = max(left, other.left)
        val t = max(top, other.top)
        val r = min(right, other.right)
        val b = min(bottom, other.bottom)
        return if (r > l && b > t) PixelRect(l, t, r - l, b - t) else null
    }
}

/**
 * A laid-out page. [rect] is the page's displayed rectangle after viewer rotation. Base
 * coordinates (the orientation PDFium renders) may be swapped when [rotationSteps] is odd.
 */
data class PageSlot(
    val pageIndex: Int,
    val rect: PixelRect,
    val baseWidthPt: Float,
    val baseHeightPt: Float,
    val rotationSteps: Int,
    val scale: Float,
    val groupIndex: Int,
) {
    val baseWidthPx: Float get() = baseWidthPt * scale
    val baseHeightPx: Float get() = baseHeightPt * scale
}

data class ReaderLayout(
    val slots: List<PageSlot>,
    val contentWidth: Float,
    val contentHeight: Float,
    val fitScale: Float,
    val effectiveScale: Float,
    val mode: ReaderLayoutMode,
    val fitMode: FitMode,
    val zoom: Float,
    val rotationSteps: Int,
    val viewportWidth: Float,
    val viewportHeight: Float,
    val padding: Float,
    val gap: Float,
    val rtl: Boolean,
) {
    val pageCount: Int get() = slots.size
    /** Number of physical page groups (page count for continuous, groups for paged modes). */
    val groupCount: Int = if (slots.isEmpty()) 0 else slots.maxOf { it.groupIndex } + 1
}

/**
 * Deterministic page layout engine shared by the custom reader view, annotation overlay and
 * unit tests. All positions are in screen pixels at scale 1 (density-independent pixel-space
 * is handled by the caller passing physical pixels and spacing values).
 */
object ReaderLayoutEngine {

    fun layout(
        pageSizesPt: List<PageSizePt>,
        viewportWidth: Float,
        viewportHeight: Float,
        mode: ReaderLayoutMode,
        fitMode: FitMode,
        zoom: Float,
        rotationSteps: Int = 0,
        customScale: Float? = null,
        rtl: Boolean = false,
        padding: Float = 24f,
        gap: Float = 16f,
    ): ReaderLayout {
        val vw = max(viewportWidth, 1f)
        val vh = max(viewportHeight, 1f)
        val safeZoom = zoom.coerceIn(0.25f, 32f)
        val rot = ((rotationSteps % 4) + 4) % 4
        val swapAxes = rot % 2 == 1
        val count = pageSizesPt.size
        if (count == 0) {
            return ReaderLayout(emptyList(), vw, vh, 1f, 1f, mode, fitMode, safeZoom, rot, vw, vh, padding, gap, rtl)
        }

        // Compute maximum rotated page dimensions in one allocation-free pass.
        var maxW = 1f
        var maxH = 1f
        for (i in 0 until count) {
            val size = pageSizesPt[i]
            val rw = if (swapAxes) size.height else size.width
            val rh = if (swapAxes) size.width else size.height
            if (rw > maxW) maxW = rw
            if (rh > maxH) maxH = rh
        }

        val fitScale = when (fitMode) {
            FitMode.WIDTH -> ((vw - 2f * padding) / maxW).coerceAtLeast(0.01f)
            FitMode.PAGE -> min((vw - 2f * padding) / maxW, (vh - 2f * padding) / maxH).coerceAtLeast(0.01f)
            FitMode.CUSTOM -> (customScale ?: 1f).coerceAtLeast(0.01f)
        }
        val scale = if (fitMode == FitMode.CUSTOM) customScale ?: 1f else fitScale * safeZoom
        val effectiveScale = scale.coerceAtLeast(0.01f)
        val maxPageWpx = maxW * effectiveScale
        val maxPageHpx = maxH * effectiveScale

        return when (mode) {
            ReaderLayoutMode.CONTINUOUS -> {
                val slotWidth = max(vw, maxPageWpx + 2f * padding)
                var y = padding
                val slots = ArrayList<PageSlot>(count)
                for (index in 0 until count) {
                    val size = pageSizesPt[index]
                    val pw = (if (swapAxes) size.height else size.width) * effectiveScale
                    val ph = (if (swapAxes) size.width else size.height) * effectiveScale
                    val x = (slotWidth - pw) / 2f
                    slots.add(
                        PageSlot(
                            pageIndex = index,
                            rect = PixelRect(x, y, pw, ph),
                            baseWidthPt = size.width,
                            baseHeightPt = size.height,
                            rotationSteps = rot,
                            scale = effectiveScale,
                            groupIndex = index,
                        ),
                    )
                    y += ph + gap
                }
                val contentHeight = max(vh, y - gap + padding)
                ReaderLayout(
                    slots = slots,
                    contentWidth = slotWidth,
                    contentHeight = contentHeight,
                    fitScale = fitScale,
                    effectiveScale = effectiveScale,
                    mode = mode,
                    fitMode = fitMode,
                    zoom = safeZoom,
                    rotationSteps = rot,
                    viewportWidth = vw,
                    viewportHeight = vh,
                    padding = padding,
                    gap = gap,
                    rtl = rtl,
                )
            }

            ReaderLayoutMode.SINGLE_PAGE -> {
                val slotWidth = max(vw, maxPageWpx + 2f * padding)
                val slotHeight = max(vh, maxPageHpx + 2f * padding)
                val slots = ArrayList<PageSlot>(count)
                for (index in 0 until count) {
                    val size = pageSizesPt[index]
                    val pw = (if (swapAxes) size.height else size.width) * effectiveScale
                    val ph = (if (swapAxes) size.width else size.height) * effectiveScale
                    val physical = if (rtl) count - 1 - index else index
                    val slotLeft = physical * slotWidth
                    val x = slotLeft + (slotWidth - pw) / 2f
                    val y = (slotHeight - ph) / 2f
                    slots.add(
                        PageSlot(
                            pageIndex = index,
                            rect = PixelRect(x, y, pw, ph),
                            baseWidthPt = size.width,
                            baseHeightPt = size.height,
                            rotationSteps = rot,
                            scale = effectiveScale,
                            groupIndex = physical,
                        ),
                    )
                }
                ReaderLayout(
                    slots = slots,
                    contentWidth = slotWidth * count,
                    contentHeight = slotHeight,
                    fitScale = fitScale,
                    effectiveScale = effectiveScale,
                    mode = mode,
                    fitMode = fitMode,
                    zoom = safeZoom,
                    rotationSteps = rot,
                    viewportWidth = vw,
                    viewportHeight = vh,
                    padding = padding,
                    gap = gap,
                    rtl = rtl,
                )
            }

            ReaderLayoutMode.TWO_PAGE -> {
                val groupCount = (count + 1) / 2
                var maxGroupWpx = 1f
                var g = 0
                while (g < groupCount) {
                    val first = g * 2
                    val second = first + 1
                    val firstW = (if (swapAxes) pageSizesPt[first].height else pageSizesPt[first].width) * effectiveScale
                    val groupW = if (second < count) {
                        val secondW = (if (swapAxes) pageSizesPt[second].height else pageSizesPt[second].width) * effectiveScale
                        firstW + gap + secondW
                    } else firstW
                    if (groupW > maxGroupWpx) maxGroupWpx = groupW
                    g++
                }
                val slotWidth = max(vw, maxGroupWpx + 2f * padding)
                val slotHeight = max(vh, maxPageHpx + 2f * padding)
                val slots = arrayOfNulls<PageSlot>(count)
                for (physicalGroupIndex in 0 until groupCount) {
                    val originalGroup = if (rtl) groupCount - 1 - physicalGroupIndex else physicalGroupIndex
                    val firstPage = originalGroup * 2
                    val hasSecond = firstPage + 1 < count
                    val firstIsSecond = rtl && hasSecond
                    val displayFirst = if (firstIsSecond) firstPage + 1 else firstPage
                    val displaySecond = if (firstIsSecond) firstPage else firstPage + 1
                    val firstW = (if (swapAxes) pageSizesPt[displayFirst].height else pageSizesPt[displayFirst].width) * effectiveScale
                    val secondW = if (hasSecond) {
                        (if (swapAxes) pageSizesPt[displaySecond].height else pageSizesPt[displaySecond].width) * effectiveScale
                    } else 0f
                    val groupWidth = if (hasSecond) firstW + gap + secondW else firstW
                    val groupStart = physicalGroupIndex * slotWidth
                    var x = groupStart + (slotWidth - groupWidth) / 2f
                    val firstSize = pageSizesPt[displayFirst]
                    val firstPh = (if (swapAxes) firstSize.width else firstSize.height) * effectiveScale
                    val firstY = (slotHeight - firstPh) / 2f
                    slots[displayFirst] = PageSlot(
                        pageIndex = displayFirst,
                        rect = PixelRect(x, firstY, firstW, firstPh),
                        baseWidthPt = firstSize.width,
                        baseHeightPt = firstSize.height,
                        rotationSteps = rot,
                        scale = effectiveScale,
                        groupIndex = physicalGroupIndex,
                    )
                    x += firstW + gap
                    if (hasSecond) {
                        val secondSize = pageSizesPt[displaySecond]
                        val secondPh = (if (swapAxes) secondSize.width else secondSize.height) * effectiveScale
                        val secondY = (slotHeight - secondPh) / 2f
                        slots[displaySecond] = PageSlot(
                            pageIndex = displaySecond,
                            rect = PixelRect(x, secondY, secondW, secondPh),
                            baseWidthPt = secondSize.width,
                            baseHeightPt = secondSize.height,
                            rotationSteps = rot,
                            scale = effectiveScale,
                            groupIndex = physicalGroupIndex,
                        )
                    }
                }
                val ordered = ArrayList<PageSlot>(count)
                for (slot in slots) if (slot != null) ordered.add(slot)
                ReaderLayout(
                    slots = ordered,
                    contentWidth = slotWidth * groupCount,
                    contentHeight = slotHeight,
                    fitScale = fitScale,
                    effectiveScale = effectiveScale,
                    mode = mode,
                    fitMode = fitMode,
                    zoom = safeZoom,
                    rotationSteps = rot,
                    viewportWidth = vw,
                    viewportHeight = vh,
                    padding = padding,
                    gap = gap,
                    rtl = rtl,
                )
            }
        }
    }

    /** Pages intersecting the viewport, optionally inflated by [overscan] pixels. */
    fun visiblePages(layout: ReaderLayout, scrollX: Float, scrollY: Float, overscan: Float = 0f): List<PageSlot> {
        val viewport = PixelRect(
            scrollX - overscan,
            scrollY - overscan,
            layout.viewportWidth + 2f * overscan,
            layout.viewportHeight + 2f * overscan,
        )
        if (layout.slots.isEmpty()) return emptyList()
        if (layout.mode == ReaderLayoutMode.CONTINUOUS) {
            // Slots are ordered top-to-bottom in continuous mode: binary search the first
            // candidate instead of scanning thousands of pages on every scroll frame.
            var lo = 0
            var hi = layout.slots.size
            while (lo < hi) {
                val mid = (lo + hi) ushr 1
                if (layout.slots[mid].rect.bottom < viewport.top) lo = mid + 1 else hi = mid
            }
            val result = ArrayList<PageSlot>()
            var i = lo
            while (i < layout.slots.size) {
                val slot = layout.slots[i]
                if (slot.rect.top > viewport.bottom) break
                if (slot.rect.intersects(viewport)) result.add(slot)
                i++
            }
            return result
        }
        // Paged modes: only one or two page groups can intersect the viewport horizontally.
        val groupCount = layout.groupCount
        val slotWidth = layout.contentWidth / groupCount.coerceAtLeast(1)
        if (slotWidth > 0.5f) {
            val minGroup = kotlin.math.floor(viewport.left / slotWidth).toInt() - 1
            val maxGroup = kotlin.math.floor(viewport.right / slotWidth).toInt() + 1
            val result = ArrayList<PageSlot>(4)
            for (g in minGroup..maxGroup) {
                for (slot in slotsForGroup(layout, g)) if (slot.rect.intersects(viewport)) result.add(slot)
            }
            if (result.isNotEmpty()) return result.sortedBy { it.rect.top }
        }
        return layout.slots.filter { it.rect.intersects(viewport) }.sortedBy { it.rect.top }
    }

    /** Topmost (last drawn) page under a content-space point. */
    fun pageAt(layout: ReaderLayout, contentX: Float, contentY: Float): PageSlot? {
        if (layout.mode == ReaderLayoutMode.CONTINUOUS) {
            // Binary search last slot whose top <= contentY, then check nearby slots around gaps.
            var lo = 0
            var hi = layout.slots.size - 1
            var candidate = -1
            while (lo <= hi) {
                val mid = (lo + hi) ushr 1
                if (layout.slots[mid].rect.top <= contentY) {
                    candidate = mid
                    lo = mid + 1
                } else {
                    hi = mid - 1
                }
            }
            if (candidate >= 0) {
                layout.slots[candidate].takeIf { it.rect.contains(contentX, contentY) }?.let { return it }
            }
            return layout.slots.lastOrNull { it.rect.contains(contentX, contentY) }
        }
        val groupCount = layout.groupCount
        val slotWidth = layout.contentWidth / groupCount.coerceAtLeast(1)
        if (slotWidth > 0.5f) {
            val group = kotlin.math.floor(contentX / slotWidth).toInt().coerceIn(0, (groupCount - 1).coerceAtLeast(0))
            slotsForGroup(layout, group).lastOrNull { it.rect.contains(contentX, contentY) }?.let { return it }
        }
        return layout.slots.lastOrNull { it.rect.contains(contentX, contentY) }
    }

    fun slotForPage(layout: ReaderLayout, pageIndex: Int): PageSlot? {
        if (layout.slots.isEmpty()) return null
        val index = pageIndex.coerceIn(0, layout.slots.size - 1)
        // Layout builders store slots in page-index order.
        return layout.slots.getOrNull(index)?.takeIf { it.pageIndex == index }
            ?: layout.slots.firstOrNull { it.pageIndex == index }
    }

    /**
     * Returns the one or two slots belonging to a physical page group without building a map of
     * every page. Layout builders always store slots in page-index order, so paged modes can be
     * indexed arithmetically even for very large documents.
     */
    fun slotsForGroup(layout: ReaderLayout, groupIndex: Int): List<PageSlot> {
        val count = layout.slots.size
        if (count == 0 || groupIndex !in 0 until layout.groupCount) return emptyList()
        return when (layout.mode) {
            ReaderLayoutMode.CONTINUOUS -> layout.slots.getOrNull(groupIndex)?.let { listOf(it) } ?: emptyList()
            ReaderLayoutMode.SINGLE_PAGE -> {
                val page = if (layout.rtl) count - 1 - groupIndex else groupIndex
                layout.slots.getOrNull(page)?.let { listOf(it) } ?: emptyList()
            }
            ReaderLayoutMode.TWO_PAGE -> {
                val originalGroup = if (layout.rtl) layout.groupCount - 1 - groupIndex else groupIndex
                val firstPage = originalGroup * 2
                val result = ArrayList<PageSlot>(2)
                layout.slots.getOrNull(firstPage)?.takeIf { it.groupIndex == groupIndex }?.let { result.add(it) }
                if (firstPage + 1 < count) {
                    layout.slots.getOrNull(firstPage + 1)?.takeIf { it.groupIndex == groupIndex }?.let { result.add(it) }
                }
                result
            }
        }
    }

    /**
     * Page closest to the viewport center. For paged modes this snaps to the page (or pair)
     * occupying most of the viewport.
     */
    fun currentPage(layout: ReaderLayout, scrollX: Float, scrollY: Float): Int {
        if (layout.slots.isEmpty()) return 0
        val cx = scrollX + layout.viewportWidth / 2f
        val cy = scrollY + layout.viewportHeight / 2f
        return when (layout.mode) {
            ReaderLayoutMode.CONTINUOUS -> {
                val visible = visiblePages(layout, scrollX, scrollY, 0f)
                val pool = visible.ifEmpty { layout.slots }
                pool.minByOrNull { slot ->
                    val overlapTop = max(slot.rect.top, scrollY)
                    val overlapBottom = min(slot.rect.bottom, scrollY + layout.viewportHeight)
                    val overlap = max(0f, overlapBottom - overlapTop)
                    -overlap + kotlin.math.abs(slot.rect.centerY - cy) * 0.01f
                }?.pageIndex ?: 0
            }
            ReaderLayoutMode.SINGLE_PAGE, ReaderLayoutMode.TWO_PAGE -> {
                val groupCount = layout.groupCount
                val slotWidth = layout.contentWidth / groupCount.coerceAtLeast(1)
                if (slotWidth > 0.5f) {
                    val group = kotlin.math.floor(cx / slotWidth).toInt().coerceIn(0, (groupCount - 1).coerceAtLeast(0))
                    val inGroup = slotsForGroup(layout, group)
                    if (inGroup.isNotEmpty()) return inGroup.minOf { it.pageIndex }
                }
                val inGroup = layout.slots.filter { slot ->
                    slot.rect.left - layout.padding <= cx && slot.rect.right + layout.padding >= cx
                }
                if (inGroup.isNotEmpty()) {
                    inGroup.minByOrNull { it.pageIndex }!!.pageIndex
                } else {
                    layout.slots.firstOrNull { cx >= it.rect.left - layout.gap && cx <= it.rect.right + layout.gap + layout.padding }?.pageIndex
                        ?: layout.slots.minByOrNull { kotlin.math.abs(it.rect.centerX - cx) }?.pageIndex ?: 0
                }
            }
        }
    }

    /** Scroll offsets (clamped to content) that bring [pageIndex] into view. */
    fun scrollForPage(
        layout: ReaderLayout,
        pageIndex: Int,
        scrollX: Float,
        scrollY: Float,
        centerInViewport: Boolean = true,
    ): Pair<Float, Float> {
        val slot = slotForPage(layout, pageIndex) ?: return scrollX to scrollY
        val maxScrollX = max(0f, layout.contentWidth - layout.viewportWidth)
        val maxScrollY = max(0f, layout.contentHeight - layout.viewportHeight)
        return when (layout.mode) {
            ReaderLayoutMode.CONTINUOUS -> {
                val targetY = if (centerInViewport && slot.rect.height <= layout.viewportHeight) {
                    slot.rect.top - layout.padding
                } else {
                    slot.rect.top - layout.padding
                }
                scrollX.coerceIn(0f, maxScrollX) to targetY.coerceIn(0f, maxScrollY)
            }
            ReaderLayoutMode.SINGLE_PAGE, ReaderLayoutMode.TWO_PAGE -> {
                // Group physical start = page rect left minus half of any leading partner.
                val groupSlots = slotsForGroup(layout, slot.groupIndex)
                val groupLeft = groupSlots.minOfOrNull { it.rect.left } ?: slot.rect.left
                val groupRight = groupSlots.maxOfOrNull { it.rect.right } ?: slot.rect.right
                val targetX = when {
                    layout.contentWidth <= layout.viewportWidth + 0.5f -> 0f
                    // Anchor to the slot containing the group. Slot width = contentWidth / group count.
                    else -> {
                        val physicalGroup = slot.groupIndex
                        val slotWidth = layout.contentWidth / max(1, layout.groupCount)
                        physicalGroup * slotWidth
                    }
                }
                val targetY = if (centerInViewport && slot.rect.height <= layout.viewportHeight) 0f else (slot.rect.top - layout.padding).coerceIn(0f, maxScrollY)
                // If group is wider than viewport (zoomed), align its leading edge based on layout direction.
                val zoomedTargetX = if (groupRight - groupLeft > layout.viewportWidth || groupLeft < targetX || groupRight > targetX + layout.viewportWidth) {
                    if (layout.rtl) groupRight + layout.padding - layout.viewportWidth else groupLeft - layout.padding
                } else targetX
                zoomedTargetX.coerceIn(0f, maxScrollX) to targetY
            }
        }
    }

    /** Next/previous logical page index. RTL only mirrors physical placement, not page order. */
    fun nextPageIndex(layout: ReaderLayout, currentPage: Int, forward: Boolean): Int {
        val step = if (layout.mode == ReaderLayoutMode.TWO_PAGE) 2 else 1
        val raw = if (forward) currentPage + step else currentPage - step
        return raw.coerceIn(0, (layout.pageCount - 1).coerceAtLeast(0))
    }
}
