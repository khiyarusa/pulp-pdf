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
        val safeZoom = zoom.coerceIn(0.25f, 12f)
        val rot = ((rotationSteps % 4) + 4) % 4
        val rotated = pageSizesPt.map { it.rotated(rot) }
        val maxW = rotated.maxOfOrNull { it.width } ?: 1f
        val maxH = rotated.maxOfOrNull { it.height } ?: 1f

        val fitScale = when (fitMode) {
            FitMode.WIDTH -> ((vw - 2f * padding) / maxW).coerceAtLeast(0.01f)
            FitMode.PAGE -> min((vw - 2f * padding) / maxW, (vh - 2f * padding) / maxH).coerceAtLeast(0.01f)
            FitMode.CUSTOM -> (customScale ?: 1f).coerceAtLeast(0.01f)
        }
        val scale = if (fitMode == FitMode.CUSTOM) customScale ?: 1f else fitScale * safeZoom
        val effectiveScale = scale.coerceAtLeast(0.01f)

        if (pageSizesPt.isEmpty()) {
            return ReaderLayout(emptyList(), vw, vh, fitScale, effectiveScale, mode, fitMode, safeZoom, rot, vw, vh, padding, gap, rtl)
        }

        val pxSizes = rotated.map { Pair(it.width * effectiveScale, it.height * effectiveScale) }
        val maxPageWpx = pxSizes.maxOf { it.first }
        val maxPageHpx = pxSizes.maxOf { it.second }

        return when (mode) {
            ReaderLayoutMode.CONTINUOUS -> {
                val slotWidth = max(vw, maxPageWpx + 2f * padding)
                var y = padding
                val slots = ArrayList<PageSlot>(pageSizesPt.size)
                for ((index, size) in pageSizesPt.withIndex()) {
                    val (pw, ph) = pxSizes[index]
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
                val slots = arrayOfNulls<PageSlot>(pageSizesPt.size)
                for ((index, size) in pageSizesPt.withIndex()) {
                    val (pw, ph) = pxSizes[index]
                    val physical = if (rtl) pageSizesPt.size - 1 - index else index
                    val slotLeft = physical * slotWidth
                    val x = slotLeft + (slotWidth - pw) / 2f
                    val y = (slotHeight - ph) / 2f
                    slots[index] = PageSlot(
                        pageIndex = index,
                        rect = PixelRect(x, y, pw, ph),
                        baseWidthPt = size.width,
                        baseHeightPt = size.height,
                        rotationSteps = rot,
                        scale = effectiveScale,
                        groupIndex = physical,
                    )
                }
                val contentWidth = slotWidth * pageSizesPt.size
                ReaderLayout(
                    slots = slots.filterNotNull(),
                    contentWidth = contentWidth,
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
                val groups = mutableListOf<List<Int>>()
                var i = 0
                while (i < pageSizesPt.size) {
                    val pair = if (i + 1 < pageSizesPt.size) listOf(i, i + 1) else listOf(i)
                    groups.add(if (rtl) pair.reversed() else pair)
                    i += 2
                }
                val physicalGroups = if (rtl) groups.reversed() else groups
                val maxGroupWpx = physicalGroups.maxOf { group ->
                    group.sumOf { pxSizes[it].first.toDouble() }.toFloat() + gap * (group.size - 1)
                }
                val slotWidth = max(vw, maxGroupWpx + 2f * padding)
                val slotHeight = max(vh, maxPageHpx + 2f * padding)
                val slots = arrayOfNulls<PageSlot>(pageSizesPt.size)
                for ((physicalGroupIndex, group) in physicalGroups.withIndex()) {
                    val groupStart = physicalGroupIndex * slotWidth
                    val groupWidth = group.sumOf { pxSizes[it].first.toDouble() }.toFloat() + gap * (group.size - 1)
                    var x = groupStart + (slotWidth - groupWidth) / 2f
                    for (pageIndex in group) {
                        val size = pageSizesPt[pageIndex]
                        val (pw, ph) = pxSizes[pageIndex]
                        val y = (slotHeight - ph) / 2f
                        slots[pageIndex] = PageSlot(
                            pageIndex = pageIndex,
                            rect = PixelRect(x, y, pw, ph),
                            baseWidthPt = size.width,
                            baseHeightPt = size.height,
                            rotationSteps = rot,
                            scale = effectiveScale,
                            groupIndex = physicalGroupIndex,
                        )
                        x += pw + gap
                    }
                }
                ReaderLayout(
                    slots = slots.filterNotNull(),
                    contentWidth = slotWidth * physicalGroups.size,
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
        return layout.slots.filter { it.rect.intersects(viewport) }.sortedBy { it.rect.top }
    }

    /** Topmost (last drawn) page under a content-space point. */
    fun pageAt(layout: ReaderLayout, contentX: Float, contentY: Float): PageSlot? =
        layout.slots.lastOrNull { it.rect.contains(contentX, contentY) }

    fun slotForPage(layout: ReaderLayout, pageIndex: Int): PageSlot? =
        layout.slots.firstOrNull { it.pageIndex == pageIndex.coerceIn(0, (layout.pageCount - 1).coerceAtLeast(0)) }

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
                val visible = layout.slots.filter { it.rect.intersects(PixelRect(scrollX, scrollY, layout.viewportWidth, layout.viewportHeight)) }
                val pool = visible.ifEmpty { layout.slots }
                pool.minByOrNull { slot ->
                    val overlapTop = max(slot.rect.top, scrollY)
                    val overlapBottom = min(slot.rect.bottom, scrollY + layout.viewportHeight)
                    val overlap = max(0f, overlapBottom - overlapTop)
                    -overlap + kotlin.math.abs(slot.rect.centerY - cy) * 0.01f
                }?.pageIndex ?: 0
            }
            ReaderLayoutMode.SINGLE_PAGE, ReaderLayoutMode.TWO_PAGE -> {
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
                val groupSlots = layout.slots.filter { it.groupIndex == slot.groupIndex }
                val groupLeft = groupSlots.minOf { it.rect.left }
                val groupRight = groupSlots.maxOf { it.rect.right }
                val targetX = when {
                    layout.contentWidth <= layout.viewportWidth + 0.5f -> 0f
                    // Anchor to the slot containing the group. Slot width = contentWidth / group count.
                    else -> {
                        val physicalGroup = slot.groupIndex
                        val slotWidth = layout.contentWidth / max(1, layout.slots.map { it.groupIndex }.distinct().size)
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
