package dev.pumpkinlabs.pulp.feature.reader.view

import android.animation.Animator
import android.animation.AnimatorListenerAdapter
import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ColorFilter
import android.graphics.ColorMatrix
import android.graphics.ColorMatrixColorFilter
import android.graphics.Paint
import android.graphics.RectF
import android.os.SystemClock
import android.provider.Settings
import android.util.AttributeSet
import android.view.GestureDetector
import android.view.MotionEvent
import android.view.ScaleGestureDetector
import android.view.View
import android.view.animation.DecelerateInterpolator
import android.widget.OverScroller
import dev.pumpkinlabs.pulp.core.common.model.FitMode
import dev.pumpkinlabs.pulp.core.common.model.PageBox
import dev.pumpkinlabs.pulp.core.common.model.PageSizePt
import dev.pumpkinlabs.pulp.core.common.model.PageTransition
import dev.pumpkinlabs.pulp.core.common.model.PdfLinkInfo
import dev.pumpkinlabs.pulp.core.common.model.ReaderLayoutMode
import dev.pumpkinlabs.pulp.core.common.model.ReaderPreferences
import dev.pumpkinlabs.pulp.core.common.reader.PageColorFilters
import dev.pumpkinlabs.pulp.core.common.reader.PageCoordinateMapper
import dev.pumpkinlabs.pulp.core.common.reader.PageSlot
import dev.pumpkinlabs.pulp.core.common.reader.ReaderLayout
import dev.pumpkinlabs.pulp.core.common.reader.ReaderLayoutEngine
import dev.pumpkinlabs.pulp.core.common.reader.RenderTier
import dev.pumpkinlabs.pulp.core.common.reader.ViewportMath
import dev.pumpkinlabs.pulp.core.pdf.engine.PdfSession
import dev.pumpkinlabs.pulp.feature.reader.render.PageRenderManager
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.roundToInt

/**
 * Purpose-built PDF reading surface. PDF pages are rendered to bitmaps off the main thread and
 * drawn directly on a hardware-accelerated Canvas, never as Compose UI elements.
 *
 * Rendering is resolution-independent: the view always draws the best cached preview/full bitmap
 * while sharper buckets or visible tiles render asynchronously, so zooming never blanks a page.
 */
class ReaderPageView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
) : View(context, attrs) {

    private val density = resources.displayMetrics.density
    private val renderManager = PageRenderManager(context)
    private val scroller = OverScroller(context)
    private var zoomAnimator: ValueAnimator? = null
    private val gestureDetector: GestureDetector
    private val scaleDetector: ScaleGestureDetector

    private var session: PdfSession? = null
    private var pageSizes: List<PageSizePt> = emptyList()
    private var readerLayout: ReaderLayout? = null
    private var prefs: ReaderPreferences = ReaderPreferences()
    private var rtl: Boolean = false
    private var backgroundArgb: Int = 0xFFF4EFE7.toInt()
    private var pageFilterName: String = PageColorFilters.NONE
    private var pageColorFilter: ColorFilter? = null

    private var zoom: Float = 1f
    private var rotationSteps: Int = 0
    private var contentX: Float = 0f
    private var contentY: Float = 0f
    private var pendingStartPage: Int = 0
    private var pendingStartFraction: Float = 0f
    private var hasPendingPosition: Boolean = false
    private var flingActive: Boolean = false
    private var sizeReady: Boolean = false
    private var renderReleased: Boolean = false
    private var scaleGestureActive: Boolean = false
    private var suppressSnapOnce: Boolean = false
    private var ignoreFlingUntilUp: Boolean = false

    private var lastReportAt: Long = 0L
    private var lastReportedPage: Int = -1
    private var lastReportedFraction: Float = -1f

    /**
     * When false, navigation touches are ignored. The reader sets this to false in annotation,
     * selection, presentation and text-selection modes so an overlay owns the full gesture stream.
     */
    var acceptInput: Boolean = true

    /** Invoked synchronously whenever scroll, zoom, rotation or layout geometry changes. */
    var onGeometryChanged: (() -> Unit)? = null

    var linksByPage: Map<Int, List<PdfLinkInfo>> = emptyMap()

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

    private val paddingPx: Float get() = 20f * density
    private val gapPx: Float get() = 16f * density

    init {
        isFocusable = true
        isClickable = true
        contentDescription = "PDF reader"
        gestureDetector = GestureDetector(context, object : GestureDetector.SimpleOnGestureListener() {
            override fun onDown(e: MotionEvent): Boolean {
                stopAnimations()
                return true
            }

            override fun onSingleTapConfirmed(e: MotionEvent): Boolean {
                performClick()
                handleTap(e.x, e.y)
                return true
            }

            override fun onDoubleTap(e: MotionEvent): Boolean {
                // Staged double-tap zoom: fit -> 2.5x -> 6x -> fit, anchored at the tap point.
                val target = when {
                    zoom <= 1.08f -> 2.5f
                    zoom < 5.5f -> 6f
                    else -> 1f
                }
                suppressSnapOnce = true
                animateZoomTo(target, e.x, e.y)
                return true
            }

            override fun onScroll(e1: MotionEvent?, e2: MotionEvent, distanceX: Float, distanceY: Float): Boolean {
                if (scaleDetector.isInProgress || scaleGestureActive) return false
                scrollByContent(distanceX, distanceY)
                return true
            }

            override fun onFling(e1: MotionEvent?, e2: MotionEvent, velocityX: Float, velocityY: Float): Boolean {
                if (scaleDetector.isInProgress || scaleGestureActive || ignoreFlingUntilUp) return false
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
            override fun onScaleBegin(detector: ScaleGestureDetector): Boolean {
                stopAnimations()
                scaleGestureActive = true
                ignoreFlingUntilUp = true
                return true
            }

            override fun onScale(detector: ScaleGestureDetector): Boolean {
                if (detector.scaleFactor == 1f || !detector.scaleFactor.isFinite()) return true
                val target = (zoom * detector.scaleFactor).coerceIn(MIN_ZOOM, MAX_ZOOM)
                if (abs(target - zoom) > 0.0005f) {
                    setZoomAnchored(target, detector.focusX, detector.focusY, fromGesture = true)
                }
                return true
            }

            override fun onScaleEnd(detector: ScaleGestureDetector) {
                scaleGestureActive = false
                reportViewport(force = true)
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
        stopAnimations()
        renderManager.load(newSession) { invalidateViews(forceReport = false) }
        renderReleased = false
        if (sizeReady) {
            rebuildLayout()
            restorePendingPosition()
            invalidateViews(forceReport = true)
        } else {
            invalidateViews(forceReport = false)
        }
        onZoomChanged?.invoke(zoom)
    }

    fun detachDocument() {
        session = null
        pageSizes = emptyList()
        readerLayout = null
        hasPendingPosition = false
        renderManager.load(null) { }
        invalidateViews(forceReport = false)
    }

    fun applyPreferences(newPrefs: ReaderPreferences, isRtl: Boolean, background: Int) {
        val layoutChanged = newPrefs.layoutMode != prefs.layoutMode || newPrefs.fitMode != prefs.fitMode
        val rtlChanged = isRtl != rtl
        val backgroundChanged = background != backgroundArgb
        val filterChanged = PageColorFilters.normalize(newPrefs.pageFilter) != pageFilterName
        prefs = newPrefs
        rtl = isRtl
        backgroundArgb = background
        if (filterChanged) updatePageColorFilter()
        if (layoutChanged || rtlChanged) {
            if (sizeReady && pageSizes.isNotEmpty()) {
                val page = currentPage()
                val fraction = currentFraction()
                stopAnimations()
                rebuildLayout()
                scrollToPageFraction(page, fraction, smooth = false)
                invalidateViews(forceReport = true)
            }
        } else if (backgroundChanged || filterChanged) {
            invalidateViews(forceReport = false)
        }
    }

    private fun updatePageColorFilter() {
        pageFilterName = PageColorFilters.normalize(prefs.pageFilter)
        val matrix = PageColorFilters.matrixFor(pageFilterName)
        pageColorFilter = matrix?.let { values ->
            ColorMatrixColorFilter(ColorMatrix(values))
        }
        bitmapPaint.colorFilter = pageColorFilter
        pagePlaceholderPaint.colorFilter = pageColorFilter
    }

    fun rotateClockwise() {
        if (!sizeReady || pageSizes.isEmpty()) return
        val page = currentPage()
        val fraction = currentFraction()
        stopAnimations()
        rotationSteps = (rotationSteps + 1) % 4
        rebuildLayout()
        scrollToPageFraction(page, fraction, smooth = false)
        invalidateViews(forceReport = true)
    }

    fun goToPage(pageIndex: Int, fraction: Float = 0f) {
        val l = readerLayout ?: run {
            pendingStartPage = pageIndex
            pendingStartFraction = fraction
            hasPendingPosition = true
            return
        }
        val page = pageIndex.coerceIn(0, (l.pageCount - 1).coerceAtLeast(0))
        stopAnimations()
        scrollToPageFraction(page, fraction, smooth = prefs.pageTransition != PageTransition.NONE, center = true)
        invalidateViews(forceReport = true)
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

    fun setZoom(value: Float) = animateZoomTo(value.coerceIn(MIN_ZOOM, MAX_ZOOM), width / 2f, height / 2f)
    fun zoomIn() = animateZoomTo((zoom * ZOOM_STEP).coerceAtMost(MAX_ZOOM), width / 2f, height / 2f)
    fun zoomOut() = animateZoomTo((zoom / ZOOM_STEP).coerceAtLeast(MIN_ZOOM), width / 2f, height / 2f)
    fun resetZoom() = animateZoomTo(1f, width / 2f, height / 2f)
    fun currentZoom(): Float = zoom

    /**
     * Eases programmatic zoom changes (buttons, double-tap, presets) while keeping the same page
     * point anchored under [focusX]/[focusY]. Disabled automatically when system animations are off.
     */
    private fun animateZoomTo(targetZoom: Float, focusX: Float, focusY: Float, durationMs: Long = 190L) {
        val safe = targetZoom.coerceIn(MIN_ZOOM, MAX_ZOOM)
        if (abs(safe - zoom) < 0.0005f) return
        zoomAnimator?.cancel()
        if (!animationsEnabled() || width <= 0 || height <= 0) {
            setZoomAnchored(safe, focusX, focusY)
            return
        }
        val animator = ValueAnimator.ofFloat(zoom, safe).apply {
            duration = durationMs
            interpolator = DecelerateInterpolator()
            addUpdateListener { anim ->
                val value = (anim.animatedValue as? Float) ?: return@addUpdateListener
                setZoomAnchored(value, focusX, focusY, fromGesture = true)
            }
            addListener(object : AnimatorListenerAdapter() {
                override fun onAnimationEnd(animation: Animator) {
                    if (zoomAnimator === animation) zoomAnimator = null
                }
                override fun onAnimationCancel(animation: Animator) {
                    if (zoomAnimator === animation) zoomAnimator = null
                }
            })
        }
        zoomAnimator = animator
        animator.start()
    }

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
    fun slotAtView(viewX: Float, viewY: Float): PageSlot? {
        val l = readerLayout ?: return null
        return ViewportMath.slotAtView(l, contentX, contentY, viewX, viewY)
    }

    /** True when a view-space point lies inside an actual page (no nearest-slot fallback). */
    fun pageSlotAtView(viewX: Float, viewY: Float): PageSlot? {
        val l = readerLayout ?: return null
        return ReaderLayoutEngine.pageAt(l, contentX + viewX, contentY + viewY)
    }

    fun stopAnimations() {
        zoomAnimator?.cancel()
        zoomAnimator = null
        if (!scroller.isFinished) scroller.forceFinished(true)
        flingActive = false
    }

    /**
     * Applies one two-finger navigation update from [AnnotationOverlayView] while drawing or
     * selecting. Finger movement pans; span change anchors zoom at the moving focal point.
     */
    fun applyNavigationGesture(panDxView: Float, panDyView: Float, scaleFactor: Float, focusX: Float, focusY: Float) {
        stopAnimations()
        var changed = false
        if (panDxView != 0f || panDyView != 0f) {
            contentX = (contentX - panDxView).coerceIn(0f, maxScrollX())
            contentY = (contentY - panDyView).coerceIn(0f, maxScrollY())
            changed = true
        }
        if (scaleFactor.isFinite() && abs(scaleFactor - 1f) > 0.0005f) {
            val currentLayout = readerLayout
            if (currentLayout != null && currentLayout.pageCount > 0) {
                val target = (zoom * scaleFactor).coerceIn(MIN_ZOOM, MAX_ZOOM)
                val result = ViewportMath.zoomAnchored(
                    currentLayout = currentLayout,
                    currentScrollX = contentX,
                    currentScrollY = contentY,
                    targetZoom = target,
                    focusViewX = focusX,
                    focusViewY = focusY,
                    pageSizesPt = pageSizes,
                    mode = prefs.layoutMode,
                    fitMode = prefs.fitMode,
                    rotationSteps = rotationSteps,
                    rtl = rtl,
                    padding = paddingPx,
                    gap = gapPx,
                    minZoom = MIN_ZOOM,
                    maxZoom = MAX_ZOOM,
                )
                if (result != null) {
                    zoom = result.layout.zoom
                    readerLayout = result.layout
                    contentX = result.scrollX
                    contentY = result.scrollY
                    onZoomChanged?.invoke(zoom)
                    changed = true
                }
            }
        }
        if (changed) invalidateViews(forceReport = false)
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

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        if (renderReleased && session != null) {
            renderManager.load(session) { invalidateViews(forceReport = false) }
            renderReleased = false
            invalidateViews(forceReport = false)
        }
    }

    override fun onDetachedFromWindow() {
        stopAnimations()
        renderManager.release()
        renderReleased = true
        super.onDetachedFromWindow()
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        if (w <= 0 || h <= 0) return
        sizeReady = true
        if (oldw == 0 && hasPendingPosition) {
            rebuildLayout()
            restorePendingPosition()
            invalidateViews(forceReport = true)
        } else if (oldw > 0 && pageSizes.isNotEmpty()) {
            val page = if (readerLayout != null) ReaderLayoutEngine.currentPage(readerLayout!!, contentX, contentY) else 0
            val frac = if (readerLayout != null) fractionAtAnchor(readerLayout!!, page) else 0f
            rebuildLayout()
            scrollToPageFraction(page, frac, smooth = false)
            invalidateViews(forceReport = true)
        } else {
            rebuildLayout()
            invalidateViews(forceReport = false)
        }
    }

    private fun rebuildLayout() {
        if (pageSizes.isEmpty()) {
            readerLayout = null
            return
        }
        val vw = width.coerceAtLeast(1).toFloat()
        val vh = height.coerceAtLeast(1).toFloat()
        readerLayout = ReaderLayoutEngine.layout(
            pageSizesPt = pageSizes,
            viewportWidth = vw,
            viewportHeight = vh,
            mode = prefs.layoutMode,
            fitMode = prefs.fitMode,
            zoom = zoom,
            rotationSteps = rotationSteps,
            customScale = null,
            rtl = rtl,
            padding = paddingPx,
            gap = gapPx,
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
        invalidateViews(forceReport = false)
    }

    private fun animationsEnabled(): Boolean = runCatching {
        Settings.Global.getFloat(context.contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, 1f) > 0.01f
    }.getOrDefault(true)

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
                val groupSlots = l.slots.filter { it.groupIndex == slot.groupIndex }
                val left = groupSlots.minOf { it.rect.left }
                val right = groupSlots.maxOf { it.rect.right }
                targetX = if (l.rtl) right + l.padding - width else left - l.padding
            }
        }
        targetX = targetX.coerceIn(0f, maxScrollX())
        targetY = targetY.coerceIn(0f, maxScrollY())
        if (smooth && prefs.pageTransition != PageTransition.NONE && animationsEnabled()) {
            scroller.forceFinished(true)
            scroller.startScroll(contentX.roundToInt(), contentY.roundToInt(), (targetX - contentX).roundToInt(), (targetY - contentY).roundToInt(), 260)
            postInvalidateOnAnimation()
        } else {
            scroller.forceFinished(true)
            contentX = targetX
            contentY = targetY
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
        if (l.pageCount == 0 || l.mode == ReaderLayoutMode.CONTINUOUS) return
        if (zoom > 1.02f) return // Never fight anchored zoom / free panning while zoomed.
        val page = ReaderLayoutEngine.currentPage(l, contentX, contentY)
        val (targetX, targetY) = ViewportMath.pagedSnapTarget(l, contentX, contentY, zoom, page, rtl)
        if (abs(targetX - contentX) > 1f || abs(targetY - contentY) > 1f) {
            scroller.forceFinished(true)
            if (animationsEnabled()) {
                scroller.startScroll(contentX.roundToInt(), contentY.roundToInt(), (targetX - contentX).roundToInt(), (targetY - contentY).roundToInt(), 220)
                flingActive = true
                postInvalidateOnAnimation()
            } else {
                contentX = targetX
                contentY = targetY
                invalidateViews(forceReport = true)
            }
        } else {
            contentX = targetX
            contentY = targetY
            invalidateViews(forceReport = true)
        }
    }

    private fun invalidateViews(forceReport: Boolean = false) {
        invalidate()
        onGeometryChanged?.invoke()
        reportViewport(forceReport)
    }

    private fun reportViewport(force: Boolean = false) {
        val l = readerLayout ?: return
        if (l.pageCount == 0) return
        val now = SystemClock.uptimeMillis()
        val page = ReaderLayoutEngine.currentPage(l, contentX, contentY)
        val frac = fractionAtAnchor(l, page)
        val pageChanged = page != lastReportedPage
        // Page number changes are reported immediately; sub-page fraction changes are throttled.
        if (!force && !pageChanged && now - lastReportAt < REPORT_INTERVAL_MS) return
        if (!force && !pageChanged && abs(frac - lastReportedFraction) < 0.004f) return
        lastReportAt = now
        lastReportedPage = page
        lastReportedFraction = frac
        val progress = ((page + frac) / l.pageCount).coerceIn(0f, 1f)
        onViewportChanged?.invoke(page, frac, progress)
    }

    // ---------------------------------------------------------------------------------------
    // Zoom and tap handling
    // ---------------------------------------------------------------------------------------

    private fun setZoomAnchored(targetZoom: Float, focusX: Float, focusY: Float, fromGesture: Boolean = false) {
        val current = readerLayout ?: return
        if (current.pageCount == 0) return
        val safeTarget = targetZoom.coerceIn(MIN_ZOOM, MAX_ZOOM)
        if (abs(safeTarget - current.zoom) < 0.0005f) return
        scroller.forceFinished(true)
        flingActive = false
        val result = ViewportMath.zoomAnchored(
            currentLayout = current,
            currentScrollX = contentX,
            currentScrollY = contentY,
            targetZoom = safeTarget,
            focusViewX = focusX,
            focusViewY = focusY,
            pageSizesPt = pageSizes,
            mode = prefs.layoutMode,
            fitMode = prefs.fitMode,
            rotationSteps = rotationSteps,
            rtl = rtl,
            padding = paddingPx,
            gap = gapPx,
            minZoom = MIN_ZOOM,
            maxZoom = MAX_ZOOM,
        ) ?: return
        zoom = result.layout.zoom
        readerLayout = result.layout
        contentX = result.scrollX
        contentY = result.scrollY
        clampScroll()
        // Page changes are still reported immediately; fractional updates are throttled so pinch
        // frames don't trigger viewport/Compose churn on every scale event.
        invalidateViews(forceReport = false)
        onZoomChanged?.invoke(zoom)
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
        if (!acceptInput) return false
        if (event.actionMasked == MotionEvent.ACTION_DOWN) {
            // Deliver stylus/finger events immediately instead of batching until the next vsync.
            requestUnbufferedDispatch(event)
        }
        scaleDetector.onTouchEvent(event)
        gestureDetector.onTouchEvent(event)
        when (event.actionMasked) {
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                val wasScale = scaleGestureActive || ignoreFlingUntilUp
                scaleGestureActive = false
                ignoreFlingUntilUp = false
                if (event.actionMasked == MotionEvent.ACTION_UP && !wasScale && !suppressSnapOnce &&
                    readerLayout?.mode != ReaderLayoutMode.CONTINUOUS && scroller.isFinished
                ) {
                    snapToNearestPage()
                }
                suppressSnapOnce = false
                reportViewport(force = true)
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
            onGeometryChanged?.invoke()
            reportViewport(force = false)
            postInvalidateOnAnimation()
        } else if (flingActive) {
            flingActive = false
            if (readerLayout?.mode != ReaderLayoutMode.CONTINUOUS) {
                val beforeX = contentX
                val beforeY = contentY
                val l = readerLayout
                if (l != null) {
                    val page = ReaderLayoutEngine.currentPage(l, contentX, contentY)
                    val (tx, ty) = ViewportMath.pagedSnapTarget(l, contentX, contentY, zoom, page, rtl)
                    if (abs(tx - beforeX) > 1f || abs(ty - beforeY) > 1f) {
                        snapToNearestPage()
                    }
                }
            }
            invalidateViews(forceReport = true)
        }
    }

    // ---------------------------------------------------------------------------------------
    // Drawing
    // ---------------------------------------------------------------------------------------

    override fun onDraw(canvas: Canvas) {
        canvas.drawColor(backgroundArgb)
        val l = readerLayout ?: run {
            renderManager.commitActive(emptySet())
            return
        }
        if (l.pageCount == 0) {
            renderManager.commitActive(emptySet())
            return
        }
        val visible = ReaderLayoutEngine.visiblePages(l, contentX, contentY, overscan = density * 64f)
        val activeKeys = HashSet<String>(visible.size * 4 + 4)
        for (slot in visible) {
            drawPage(canvas, slot, activeKeys)
        }
        renderManager.commitActive(activeKeys)
        drawSearchHighlight(canvas, l)
    }

    private fun drawPage(canvas: Canvas, slot: PageSlot, activeKeys: MutableSet<String>) {
        // Page background placeholder. A rendered preview/full bitmap is drawn on top as soon as it
        // is available, and the previous bucket stays visible while sharper content renders.
        canvas.save()
        canvas.translate(-contentX, -contentY)
        canvas.drawRect(slot.rect.left, slot.rect.top, slot.rect.right, slot.rect.bottom, pagePlaceholderPaint)
        canvas.restore()

        val preview = renderManager.previewSize(slot.baseWidthPt, slot.baseHeightPt)
        val previewKey = renderManager.ensurePreview(slot.pageIndex, slot.baseWidthPt, slot.baseHeightPt)
        activeKeys.add(previewKey)
        renderManager.requestRotation(slot.pageIndex)
        val rotation = renderManager.rotationFor(slot.pageIndex)

        val desiredW = slot.baseWidthPx
        val desiredH = slot.baseHeightPx
        val target = renderManager.detailTarget(desiredW, desiredH, slot.baseWidthPt, slot.baseHeightPt)
        val wantsTiles = target.budgetLimited && rotation == 0 && desiredW > 0f && desiredH > 0f

        canvas.save()
        canvas.translate(-contentX, -contentY)
        canvas.rotate(slot.rotationSteps * 90f, slot.rect.centerX, slot.rect.centerY)
        val base = PageCoordinateMapper.baseRectPx(slot)
        baseRect.set(base.left, base.top, base.right, base.bottom)

        // Always resolve the best cached full/preview bucket at the current desired size. Even
        // while tiles refine the viewport, a previously rendered sharper full page is a much
        // better fallback than the tiny preview bitmap.
        val resolved = renderManager.resolve(slot.pageIndex, target.size.width, target.size.height)
        val fallbackBitmap = resolved.bitmap
        if (fallbackBitmap != null) {
            canvas.drawBitmap(fallbackBitmap, null, baseRect, bitmapPaint)
        }

        if (wantsTiles) {
            val grid = renderManager.tileGrid(slot.baseWidthPt, slot.baseHeightPt, slot.scale)
            val tiles = PageCoordinateMapper.visibleQualityTiles(
                slot = slot,
                scrollX = contentX,
                scrollY = contentY,
                viewportWidth = width.toFloat(),
                viewportHeight = height.toFloat(),
                grid = grid,
                overscanPx = 16f * density,
            )
            // Request the middle of the viewport first so the text under the user's focus becomes
            // crisp before peripheral/prefetch tiles finish.
            val orderedTiles = PageCoordinateMapper.orderQualityTilesByFocus(
                tiles,
                contentX + width * 0.5f,
                contentY + height * 0.5f,
            )
            for (tile in orderedTiles) {
                val key = renderManager.tileKey(slot.pageIndex, tile)
                activeKeys.add(key)
                renderManager.ensureTile(slot.pageIndex, tile)
                val tileBmp = renderManager.getTile(key)
                if (tileBmp != null) {
                    baseRect.set(tile.baseRect.left, tile.baseRect.top, tile.baseRect.right, tile.baseRect.bottom)
                    canvas.drawBitmap(tileBmp, null, baseRect, bitmapPaint)
                }
            }
            baseRect.set(base.left, base.top, base.right, base.bottom)
        } else {
            val needsFull = resolved.entry == null || resolved.needsTarget || resolved.entry.tier != RenderTier.FULL
            if (needsFull && !(resolved.entry != null && !resolved.needsTarget)) {
                val key = renderManager.ensureFullPage(slot.pageIndex, target.size)
                activeKeys.add(key)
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
        /** Super-zoom up to 2400% with tiled PDF rendering keeping pixels sharp. */
        const val MAX_ZOOM = 24f
        private const val ZOOM_STEP = 1.4f
        private const val FRACTION_ANCHOR = 0.30f
        private const val REPORT_INTERVAL_MS = 90L
    }
}
