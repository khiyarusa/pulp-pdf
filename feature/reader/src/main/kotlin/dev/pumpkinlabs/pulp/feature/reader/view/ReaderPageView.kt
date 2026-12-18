package dev.pumpkinlabs.pulp.feature.reader.view

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.util.AttributeSet
import android.view.GestureDetector
import android.view.MotionEvent
import android.view.ScaleGestureDetector
import android.view.View
import android.widget.OverScroller
import androidx.core.content.ContextCompat
import dev.pumpkinlabs.pulp.core.common.model.FitMode
import dev.pumpkinlabs.pulp.core.common.model.PageBox
import dev.pumpkinlabs.pulp.core.common.model.PageSizePt
import dev.pumpkinlabs.pulp.core.common.model.PageTransition
import dev.pumpkinlabs.pulp.core.common.model.PdfLinkInfo
import dev.pumpkinlabs.pulp.core.common.model.ReaderLayoutMode
import dev.pumpkinlabs.pulp.core.common.model.ReaderPreferences
import dev.pumpkinlabs.pulp.core.common.reader.PageCoordinateMapper
import dev.pumpkinlabs.pulp.core.common.reader.ReaderLayout
import dev.pumpkinlabs.pulp.core.common.reader.ReaderLayoutEngine
import dev.pumpkinlabs.pulp.core.pdf.engine.PdfSession
import dev.pumpkinlabs.pulp.feature.reader.render.PageRenderManager
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.roundToInt

/**
 * Purpose-built PDF reading surface. PDF pages are rendered to bitmaps off the main thread and
 * drawn directly on a hardware-accelerated Canvas, never as Compose UI elements.
 */
class ReaderPageView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
) : View(context, attrs) {

    private val density = resources.displayMetrics.density
    private val renderManager = PageRenderManager(context)
    private val scroller = OverScroller(context)
    private val gestureDetector: GestureDetector
    private val scaleDetector: ScaleGestureDetector

    private var session: PdfSession? = null
    private var pageSizes: List<PageSizePt> = emptyList()
    private var readerLayout: ReaderLayout? = null
    private var prefs: ReaderPreferences = ReaderPreferences()
    private var rtl: Boolean = false
    private var backgroundArgb: Int = 0xFFF4EFE7.toInt()

    private var zoom: Float = 1f
    private var rotationSteps: Int = 0
    private var contentX: Float = 0f
    private var contentY: Float = 0f
    private var pendingStartPage: Int = 0
    private var pendingStartFraction: Float = 0f
    private var hasPendingPosition: Boolean = false
    private var flingActive: Boolean = false
    private var sizeReady: Boolean = false

    var linksByPage: Map<Int, List<PdfLinkInfo>> = emptyMap()
        set(value) { field = value }

    var searchHighlightPage: Int = -1
    var searchHighlightRects: List<PageBox> = emptyList()

    var onTap: ((Float, Float) -> Unit)? = null
    var onViewportChanged: ((pageIndex: Int, pageFraction: Float, progress: Float) -> Unit)? = null
    var onZoomChanged: ((zoom: Float) -> Unit)? = null
    var onLinkActivated: ((PdfLinkInfo) -> Unit)? = null

    private val pagePlaceholderPaint = Paint().apply { color = Color.WHITE }
    private val pageOutlinePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = max(1f, density * 0.6f)
        color = 0x22807A72
    }
    private val bitmapPaint = Paint(Paint.FILTER_BITMAP_FLAG or Paint.DITHER_FLAG)
    private val highlightPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = 0x66FFB74D
        style = Paint.Style.FILL
    }
    private val baseRect = RectF()

    init {
        isFocusable = true
        isClickable = true
        contentDescription = "PDF reader"
        gestureDetector = GestureDetector(context, object : GestureDetector.SimpleOnGestureListener() {
            override fun onDown(e: MotionEvent): Boolean {
                scroller.forceFinished(true)
                flingActive = false
                return true
            }

            override fun onSingleTapConfirmed(e: MotionEvent): Boolean {
                performClick()
                handleTap(e.x, e.y)
                return true
            }

            override fun onDoubleTap(e: MotionEvent): Boolean {
                val target = if (zoom > 1.08f) 1f else 2.5f
                setZoomAnchored(target, e.x, e.y)
                return true
            }

            override fun onScroll(e1: MotionEvent?, e2: MotionEvent, distanceX: Float, distanceY: Float): Boolean {
                if (scaleDetector.isInProgress) return false
                scrollByContent(distanceX, distanceY)
                return true
            }

            override fun onFling(e1: MotionEvent?, e2: MotionEvent, velocityX: Float, velocityY: Float): Boolean {
                if (scaleDetector.isInProgress) return false
                val l = readerLayout ?: return false
                val maxX = max(0f, l.contentWidth - width).roundToInt()
                val maxY = max(0f, l.contentHeight - height).roundToInt()
                scroller.forceFinished(true)
                scroller.fling(contentX.roundToInt(), contentY.roundToInt(), (-velocityX).roundToInt(), (-velocityY).roundToInt(), 0, maxX, 0, maxY)
                flingActive = true
                postInvalidateOnAnimation()
                return true
            }
        })
        gestureDetector.setIsLongpressEnabled(false)
        scaleDetector = ScaleGestureDetector(context, object : ScaleGestureDetector.SimpleOnScaleGestureListener() {
            override fun onScaleBegin(detector: ScaleGestureDetector): Boolean = true
            override fun onScale(detector: ScaleGestureDetector): Boolean {
                val target = (zoom * detector.scaleFactor).coerceIn(MIN_ZOOM, MAX_ZOOM)
                if (abs(target - zoom) > 0.0005f) setZoomAnchored(target, detector.focusX, detector.focusY, fromGesture = true)
                return true
            }
        })
    }

    // ---------------------------------------------------------------------------------------
    // Public API
    // ---------------------------------------------------------------------------------------

    fun attachDocument(newSession: PdfSession, sizes: List<PageSizePt>, startPage: Int, startFraction: Float) {
        session = newSession
        pageSizes = sizes
        rotationSteps = 0
        zoom = prefs.defaultZoom.coerceIn(MIN_ZOOM, MAX_ZOOM)
        pendingStartPage = startPage.coerceIn(0, (sizes.size - 1).coerceAtLeast(0))
        pendingStartFraction = startFraction.coerceIn(0f, 1f)
        hasPendingPosition = true
        renderManager.load(newSession) { invalidate() }
        if (sizeReady) {
            rebuildLayout()
            restorePendingPosition()
            reportViewport()
        }
        invalidate()
    }

    fun detachDocument() {
        session = null
        pageSizes = emptyList()
        readerLayout = null
        hasPendingPosition = false
        renderManager.load(null) { }
        invalidate()
    }

    fun applyPreferences(newPrefs: ReaderPreferences, isRtl: Boolean, background: Int) {
        val layoutChanged = newPrefs.layoutMode != prefs.layoutMode || newPrefs.fitMode != prefs.fitMode
        val rtlChanged = isRtl != rtl
        prefs = newPrefs
        rtl = isRtl
        backgroundArgb = background
        if (layoutChanged || rtlChanged) {
            if (sizeReady && pageSizes.isNotEmpty()) {
                val page = currentPage()
                val fraction = currentFraction()
                rebuildLayout()
                scrollToPageFraction(page, fraction, smooth = false)
                reportViewport()
            }
        }
        invalidate()
    }

    fun rotateClockwise() {
        if (!sizeReady || pageSizes.isEmpty()) return
        val page = currentPage()
        val fraction = currentFraction()
        rotationSteps = (rotationSteps + 1) % 4
        rebuildLayout()
        scrollToPageFraction(page, fraction, smooth = false)
        reportViewport()
        invalidate()
    }

    fun goToPage(pageIndex: Int, fraction: Float = 0f) {
        val l = readerLayout ?: run {
            pendingStartPage = pageIndex
            pendingStartFraction = fraction
            hasPendingPosition = true
            return
        }
        val page = pageIndex.coerceIn(0, (l.pageCount - 1).coerceAtLeast(0))
        scrollToPageFraction(page, fraction, smooth = prefs.pageTransition == PageTransition.SLIDE, center = true)
        reportViewport()
        invalidate()
    }

    fun nextPage() {
        val l = readerLayout ?: return
        goToPage(ReaderLayoutEngine.nextPageIndex(l, currentPage(), true))
    }

    fun previousPage() {
        val l = readerLayout ?: return
        goToPage(ReaderLayoutEngine.nextPageIndex(l, currentPage(), false))
    }

    fun currentPage(): Int {
        val l = readerLayout ?: return pendingStartPage
        return ReaderLayoutEngine.currentPage(l, contentX, contentY)
    }

    fun currentFraction(): Float {
        val l = readerLayout ?: return pendingStartFraction
        return fractionAtAnchor(l, currentPage())
    }

    fun currentProgress(): Float {
        val l = readerLayout ?: return 0f
        if (l.pageCount == 0) return 0f
        return ((currentPage() + currentFraction()) / l.pageCount).coerceIn(0f, 1f)
    }

    fun setZoom(value: Float) = setZoomAnchored(value.coerceIn(MIN_ZOOM, MAX_ZOOM), width / 2f, height / 2f)
    fun zoomIn() = setZoomAnchored((zoom * 1.25f).coerceAtMost(MAX_ZOOM), width / 2f, height / 2f)
    fun zoomOut() = setZoomAnchored((zoom / 1.25f).coerceAtLeast(MIN_ZOOM), width / 2f, height / 2f)
    fun resetZoom() = setZoomAnchored(1f, width / 2f, height / 2f)
    fun currentZoom(): Float = zoom

    fun setSearchHighlight(pageIndex: Int, rects: List<PageBox>) {
        searchHighlightPage = pageIndex
        searchHighlightRects = rects
        invalidate()
    }

    fun clearSearchHighlight() {
        searchHighlightPage = -1
        searchHighlightRects = emptyList()
        invalidate()
    }

    /** Slot currently under a view-space point, falling back to the nearest visible slot. */
    fun slotAtView(viewX: Float, viewY: Float): dev.pumpkinlabs.pulp.core.common.reader.PageSlot? {
        val l = readerLayout ?: return null
        val cx = contentX + viewX
        val cy = contentY + viewY
        ReaderLayoutEngine.pageAt(l, cx, cy)?.let { return it }
        val visible = ReaderLayoutEngine.visiblePages(l, contentX, contentY, 0f)
        return (visible.ifEmpty { l.slots }).minByOrNull { slot ->
            val dx = max(max(slot.rect.left - cx, 0f), cx - slot.rect.right)
            val dy = max(max(slot.rect.top - cy, 0f), cy - slot.rect.bottom)
            dx * dx + dy * dy
        }
    }

    val layoutOrNull: ReaderLayout? get() = readerLayout
    val contentScrollX: Float get() = contentX
    val contentScrollY: Float get() = contentY
    val zoomFactor: Float get() = zoom
    val rotationQuarterTurns: Int get() = rotationSteps
    val prefsSnapshot: ReaderPreferences get() = prefs
    val renderMemoryBudget: Int get() = renderManager.memoryBudgetBytes

    // ---------------------------------------------------------------------------------------
    // Layout and scrolling
    // ---------------------------------------------------------------------------------------

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        if (w <= 0 || h <= 0) return
        sizeReady = true
        if (oldw == 0 && hasPendingPosition) {
            rebuildLayout()
            restorePendingPosition()
            reportViewport()
        } else if (oldw > 0 && pageSizes.isNotEmpty()) {
            val page = if (readerLayout != null) ReaderLayoutEngine.currentPage(readerLayout!!, contentX, contentY) else 0
            val frac = if (readerLayout != null) fractionAtAnchor(readerLayout!!, page) else 0f
            rebuildLayout()
            scrollToPageFraction(page, frac, smooth = false)
            reportViewport()
        } else {
            rebuildLayout()
        }
    }

    override fun onDetachedFromWindow() {
        renderManager.release()
        super.onDetachedFromWindow()
    }

    private fun rebuildLayout() {
        if (!sizeReady || width <= 0 || height <= 0 || pageSizes.isEmpty()) {
            readerLayout = if (pageSizes.isEmpty()) null else ReaderLayoutEngine.layout(
                pageSizes, width.coerceAtLeast(1).toFloat(), height.coerceAtLeast(1).toFloat(),
                prefs.layoutMode, prefs.fitMode, zoom, rotationSteps, customScale = null, rtl = rtl,
                padding = 20f * density, gap = 16f * density,
            )
            return
        }
        readerLayout = ReaderLayoutEngine.layout(
            pageSizesPt = pageSizes,
            viewportWidth = width.toFloat(),
            viewportHeight = height.toFloat(),
            mode = prefs.layoutMode,
            fitMode = prefs.fitMode,
            zoom = zoom,
            rotationSteps = rotationSteps,
            customScale = null,
            rtl = rtl,
            padding = 20f * density,
            gap = 16f * density,
        )
        clampScroll()
    }

    private fun restorePendingPosition() {
        if (!hasPendingPosition) return
        hasPendingPosition = false
        scrollToPageFraction(pendingStartPage, pendingStartFraction, smooth = false)
        clampScroll()
    }

    private fun maxScrollX(): Float {
        val l = readerLayout ?: return 0f
        return max(0f, l.contentWidth - width)
    }

    private fun maxScrollY(): Float {
        val l = readerLayout ?: return 0f
        return max(0f, l.contentHeight - height)
    }

    private fun clampScroll() {
        contentX = contentX.coerceIn(0f, maxScrollX())
        contentY = contentY.coerceIn(0f, maxScrollY())
        if (readerLayout?.mode == ReaderLayoutMode.CONTINUOUS && readerLayout!!.contentWidth <= width + 0.5f) contentX = 0f
    }

    private fun scrollByContent(dx: Float, dy: Float) {
        contentX = (contentX + dx).coerceIn(0f, maxScrollX())
        contentY = (contentY + dy).coerceIn(0f, maxScrollY())
        invalidate()
        reportViewport()
    }

    private fun scrollToPageFraction(pageIndex: Int, fraction: Float, smooth: Boolean, center: Boolean = false) {
        val l = readerLayout ?: return
        val slot = ReaderLayoutEngine.slotForPage(l, pageIndex) ?: return
        val (targetXBase, _) = ReaderLayoutEngine.scrollForPage(l, pageIndex, contentX, contentY)
        var targetX = targetXBase
        var targetY: Float
        val paged = l.mode != ReaderLayoutMode.CONTINUOUS
        if (paged && zoom <= 1.02f && center) {
            val (sx, sy) = ReaderLayoutEngine.scrollForPage(l, pageIndex, contentX, contentY)
            targetX = sx
            targetY = sy
        } else {
            targetY = slot.rect.top + fraction.coerceIn(0f, 1f) * slot.rect.height - height * FRACTION_ANCHOR
            if (paged) {
                // In zoomed paged mode, horizontally align group leading edge.
                val groupSlots = l.slots.filter { it.groupIndex == slot.groupIndex }
                val left = groupSlots.minOf { it.rect.left }
                val right = groupSlots.maxOf { it.rect.right }
                targetX = if (l.rtl) right + l.padding - width else left - l.padding
            }
        }
        targetX = targetX.coerceIn(0f, maxScrollX())
        targetY = targetY.coerceIn(0f, maxScrollY())
        if (smooth && prefs.pageTransition != PageTransition.NONE) {
            scroller.forceFinished(true)
            scroller.startScroll(contentX.roundToInt(), contentY.roundToInt(), (targetX - contentX).roundToInt(), (targetY - contentY).roundToInt(), 260)
            postInvalidateOnAnimation()
        } else {
            scroller.forceFinished(true)
            contentX = targetX
            contentY = targetY
            invalidate()
        }
    }

    private fun fractionAtAnchor(l: ReaderLayout, pageIndex: Int): Float {
        val slot = ReaderLayoutEngine.slotForPage(l, pageIndex) ?: return 0f
        if (slot.rect.height <= 0.01f) return 0f
        val anchor = contentY + height * FRACTION_ANCHOR
        return ((anchor - slot.rect.top) / slot.rect.height).coerceIn(0f, 1f)
    }

    private fun snapToNearestPage() {
        val l = readerLayout ?: return
        if (l.pageCount == 0) return
        val page = ReaderLayoutEngine.currentPage(l, contentX, contentY)
        val slot = ReaderLayoutEngine.slotForPage(l, page) ?: return
        val (sx, sy) = ReaderLayoutEngine.scrollForPage(l, page, contentX, contentY)
        val targetX = sx
        val targetY = if (zoom <= 1.02f) sy else contentY.coerceIn(0f, maxScrollY())
        if (abs(targetX - contentX) > 1f || abs(targetY - contentY) > 1f) {
            scroller.forceFinished(true)
            scroller.startScroll(contentX.roundToInt(), contentY.roundToInt(), (targetX - contentX).roundToInt(), (targetY - contentY).roundToInt(), 220)
            flingActive = true
            postInvalidateOnAnimation()
        } else {
            contentX = targetX
            contentY = targetY
            invalidate()
            reportViewport()
        }
    }

    private fun reportViewport() {
        val l = readerLayout ?: return
        if (l.pageCount == 0) return
        val page = ReaderLayoutEngine.currentPage(l, contentX, contentY)
        val frac = fractionAtAnchor(l, page)
        val progress = ((page + frac) / l.pageCount).coerceIn(0f, 1f)
        onViewportChanged?.invoke(page, frac, progress)
    }

    // ---------------------------------------------------------------------------------------
    // Zoom and tap handling
    // ---------------------------------------------------------------------------------------

    private fun setZoomAnchored(targetZoom: Float, focusX: Float, focusY: Float, fromGesture: Boolean = false) {
        val l = readerLayout ?: return
        if (l.pageCount == 0) return
        val safeTarget = targetZoom.coerceIn(MIN_ZOOM, MAX_ZOOM)
        if (abs(safeTarget - zoom) < 0.0005f) return
        scroller.forceFinished(true)
        flingActive = false
        val slot = slotAtView(focusX, focusY) ?: return
        val anchorPage = slot.pageIndex
        val pagePoint = PageCoordinateMapper.viewToPage(slot, contentX + focusX, contentY + focusY)
        zoom = safeTarget
        rebuildLayout()
        val newSlot = ReaderLayoutEngine.slotForPage(readerLayout ?: return, anchorPage) ?: return
        val newView = PageCoordinateMapper.pageToView(newSlot, pagePoint.x, pagePoint.y)
        contentX = newView.x - focusX
        contentY = newView.y - focusY
        clampScroll()
        invalidate()
        onZoomChanged?.invoke(zoom)
        reportViewport()
        if (!fromGesture && readerLayout?.mode != ReaderLayoutMode.CONTINUOUS) {
            // Programmatic zoom commands center on the current page group.
        }
    }

    private fun handleTap(x: Float, y: Float) {
        val link = linkAt(x, y)
        if (link != null) {
            onLinkActivated?.invoke(link)
            return
        }
        if (prefs.tapTurnsPage && zoom <= 1.05f) {
            when {
                x < width * 0.28f -> {
                    previousPage()
                    return
                }
                x > width * 0.72f -> {
                    nextPage()
                    return
                }
            }
        }
        onTap?.invoke(x, y)
    }

    private fun linkAt(viewX: Float, viewY: Float): PdfLinkInfo? {
        val l = readerLayout ?: return null
        val slot = ReaderLayoutEngine.pageAt(l, contentX + viewX, contentY + viewY) ?: return null
        val links = linksByPage[slot.pageIndex] ?: return null
        val contentViewX = contentX + viewX
        val contentViewY = contentY + viewY
        for (link in links) {
            val corners = listOf(
                PageCoordinateMapper.pageToView(slot, link.left, link.top),
                PageCoordinateMapper.pageToView(slot, link.right, link.top),
                PageCoordinateMapper.pageToView(slot, link.right, link.bottom),
                PageCoordinateMapper.pageToView(slot, link.left, link.bottom),
            )
            val minX = corners.minOf { it.x } - 6f
            val maxX = corners.maxOf { it.x } + 6f
            val minY = corners.minOf { it.y } - 6f
            val maxY = corners.maxOf { it.y } + 6f
            if (contentViewX in minX..maxX && contentViewY in minY..maxY) return link
        }
        return null
    }

    // ---------------------------------------------------------------------------------------
    // Touch
    // ---------------------------------------------------------------------------------------

    override fun onTouchEvent(event: MotionEvent): Boolean {
        scaleDetector.onTouchEvent(event)
        gestureDetector.onTouchEvent(event)
        when (event.actionMasked) {
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                if (!scaleDetector.isInProgress && readerLayout?.mode != ReaderLayoutMode.CONTINUOUS && scroller.isFinished) {
                    snapToNearestPage()
                }
            }
        }
        return true
    }

    override fun performClick(): Boolean {
        super.performClick()
        return true
    }

    override fun computeScroll() {
        if (scroller.computeScrollOffset()) {
            contentX = scroller.currX.toFloat().coerceIn(0f, maxScrollX())
            contentY = scroller.currY.toFloat().coerceIn(0f, maxScrollY())
            invalidate()
            reportViewport()
            postInvalidateOnAnimation()
        } else if (flingActive) {
            flingActive = false
            if (readerLayout?.mode != ReaderLayoutMode.CONTINUOUS) snapToNearestPage()
            reportViewport()
        }
    }

    // ---------------------------------------------------------------------------------------
    // Drawing
    // ---------------------------------------------------------------------------------------

    override fun onDraw(canvas: Canvas) {
        canvas.drawColor(backgroundArgb)
        val l = readerLayout ?: return
        if (l.pageCount == 0) return
        val visible = ReaderLayoutEngine.visiblePages(l, contentX, contentY, overscan = density * 64f)
        val activeKeys = HashSet<String>(visible.size * 2)
        for (slot in visible) {
            drawPage(canvas, slot, activeKeys)
        }
        renderManager.commitActive(activeKeys)
        drawSearchHighlight(canvas, l)
    }

    private fun drawPage(canvas: Canvas, slot: dev.pumpkinlabs.pulp.core.common.reader.PageSlot, activeKeys: MutableSet<String>) {
        val l = readerLayout ?: return
        val densityD = density
        // Page background placeholder + subtle outline.
        canvas.save()
        canvas.translate(-contentX, -contentY)
        canvas.drawRect(slot.rect.left, slot.rect.top, slot.rect.right, slot.rect.bottom, pagePlaceholderPaint)
        canvas.restore()
        canvas.save()
        canvas.translate(-contentX, -contentY)
        canvas.rotate(slot.rotationSteps * 90f, slot.rect.centerX, slot.rect.centerY)
        val base = PageCoordinateMapper.baseRectPx(slot)
        baseRect.set(base.left, base.top, base.right, base.bottom)

        val desiredW = slot.baseWidthPx
        val desiredH = slot.baseHeightPx
        val budget = renderManager.perPagePixelBudget.toDouble()
        val wantsTiles = desiredW.toDouble() * desiredH.toDouble() > budget &&
            renderManager.rotationsReady(slot.pageIndex) && renderManager.rotationFor(slot.pageIndex) == 0

        if (wantsTiles) {
            // 1. Low-resolution page preview.
            val lowWTarget = minOf(desiredW, 720f)
            val (lowW, lowH) = renderManager.fullPageDimensions(lowWTarget, 0f, slot.baseWidthPt, slot.baseHeightPt, allowOverBudget = false)
            val lowKey = renderManager.fullKey(slot.pageIndex, lowW, lowH)
            activeKeys.add(lowKey)
            renderManager.ensureFullPage(slot.pageIndex, lowW, lowH)
            val low = renderManager.getFullPage(slot.pageIndex, lowW, lowH)
            if (low != null) {
                canvas.drawBitmap(low, null, baseRect, bitmapPaint)
            }
            // 2. High-resolution tiles covering only the visible viewport.
            val tiles = PageCoordinateMapper.visibleTiles(
                slot = slot,
                scrollX = contentX,
                scrollY = contentY,
                viewportWidth = width.toFloat(),
                viewportHeight = height.toFloat(),
                tileSizePx = (TILE_SIZE_DP * densityD).roundToInt().coerceIn(384, 1024),
                overscanPx = 48f * densityD,
            )
            for (tile in tiles) {
                val key = renderManager.tileKey(slot.pageIndex, tile)
                activeKeys.add(key)
                renderManager.ensureTile(slot.pageIndex, tile)
                val bmp = renderManager.getTile(slot.pageIndex, tile)
                if (bmp != null) {
                    baseRect.set(tile.baseRect.left, tile.baseRect.top, tile.baseRect.right, tile.baseRect.bottom)
                    canvas.drawBitmap(bmp, null, baseRect, bitmapPaint)
                }
            }
            baseRect.set(base.left, base.top, base.right, base.bottom)
        } else {
            val (w, h) = renderManager.fullPageDimensions(desiredW, desiredH, slot.baseWidthPt, slot.baseHeightPt, allowOverBudget = false)
            val key = renderManager.fullKey(slot.pageIndex, w, h)
            activeKeys.add(key)
            renderManager.ensureFullPage(slot.pageIndex, w, h)
            val bmp = renderManager.getFullPage(slot.pageIndex, w, h)
            if (bmp != null) {
                canvas.drawBitmap(bmp, null, baseRect, bitmapPaint)
            }
        }
        canvas.restore()
        // Outline drawn in display space for crispness.
        canvas.save()
        canvas.translate(-contentX, -contentY)
        canvas.drawRect(slot.rect.left, slot.rect.top, slot.rect.right, slot.rect.bottom, pageOutlinePaint)
        canvas.restore()
    }

    private fun drawSearchHighlight(canvas: Canvas, l: ReaderLayout) {
        if (searchHighlightPage < 0 || searchHighlightRects.isEmpty()) return
        val slot = l.slots.firstOrNull { it.pageIndex == searchHighlightPage } ?: return
        canvas.save()
        canvas.translate(-contentX, -contentY)
        for (r in searchHighlightRects) {
            val a = PageCoordinateMapper.pageToView(slot, r.left, r.top)
            val b = PageCoordinateMapper.pageToView(slot, r.right, r.top)
            val c = PageCoordinateMapper.pageToView(slot, r.right, r.bottom)
            val d = PageCoordinateMapper.pageToView(slot, r.left, r.bottom)
            val path = android.graphics.Path().apply {
                moveTo(a.x, a.y); lineTo(b.x, b.y); lineTo(c.x, c.y); lineTo(d.x, d.y); close()
            }
            canvas.drawPath(path, highlightPaint)
        }
        canvas.restore()
    }

    companion object {
        const val MIN_ZOOM = 0.5f
        const val MAX_ZOOM = 8f
        private const val FRACTION_ANCHOR = 0.30f
        private const val TILE_SIZE_DP = 320f
    }
}
