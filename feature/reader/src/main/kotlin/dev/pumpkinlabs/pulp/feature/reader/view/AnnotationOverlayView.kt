package dev.pumpkinlabs.pulp.feature.reader.view

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.DashPathEffect
import android.graphics.Paint
import android.graphics.Path
import android.os.SystemClock
import android.util.AttributeSet
import android.view.MotionEvent
import android.view.View
import dev.pumpkinlabs.pulp.core.common.annotation.AnnotationGeometry
import dev.pumpkinlabs.pulp.core.common.model.Annotation
import dev.pumpkinlabs.pulp.core.common.model.AnnotationMode
import dev.pumpkinlabs.pulp.core.common.model.AnnotationPresets
import dev.pumpkinlabs.pulp.core.common.model.AnnotationStyle
import dev.pumpkinlabs.pulp.core.common.model.AnnotationType
import dev.pumpkinlabs.pulp.core.common.model.BrushKind
import dev.pumpkinlabs.pulp.core.common.model.BrushTexture
import dev.pumpkinlabs.pulp.core.common.model.PageBox
import dev.pumpkinlabs.pulp.core.common.model.StrokePoint
import dev.pumpkinlabs.pulp.core.common.model.TextSelection
import dev.pumpkinlabs.pulp.core.common.model.Tool
import dev.pumpkinlabs.pulp.core.common.reader.PageCoordinateMapper
import dev.pumpkinlabs.pulp.core.common.reader.PageSlot
import dev.pumpkinlabs.pulp.core.common.reader.PixelRect
import dev.pumpkinlabs.pulp.core.pdf.graphics.AnnotationCanvasRenderer
import java.util.UUID
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * Transparent interaction surface above [ReaderPageView]. It renders vector annotations in page
 * coordinates, handles stylus/finger input for all drawing tools, and implements selection,
 * lasso, move/resize/rotate, erasing, text selection and the transient laser pointer.
 */
class AnnotationOverlayView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
) : View(context, attrs) {

    interface Listener {
        fun onAnnotationAdded(annotation: Annotation)
        fun onAnnotationsUpdated(annotations: List<Annotation>)
        fun onEraseAt(pageIndex: Int, pageX: Float, pageY: Float, radiusPt: Float, pixelEraser: Boolean)
        fun onSelectionChanged(ids: Set<String>)
        fun onStickyNoteRequested(existing: Annotation?, pageIndex: Int, pageX: Float, pageY: Float, pageWidth: Float, pageHeight: Float)
        fun onTextBoxRequested(existing: Annotation?, bounds: PageBox, pageIndex: Int, pageWidth: Float, pageHeight: Float)
        fun onStampRequested(pageIndex: Int, pageX: Float, pageY: Float, pageWidth: Float, pageHeight: Float)
        fun onTextRangeRequested(pageIndex: Int, startX: Float, startY: Float, endX: Float, endY: Float)
        fun onActiveStrokeChanged(preview: Annotation?)
        fun onPolygonActiveChanged(active: Boolean)
        fun onInteractionStarted()
    }

    private enum class Gesture { NONE, STROKE, SHAPE, TEXT_BOX, ERASE, LASSO, MOVE, RESIZE, ROTATE, TEXT_SELECT, LASER, STYLUS_ERASE }

    private val density = resources.displayMetrics.density
    private val renderer = AnnotationCanvasRenderer(maxImageCacheBytes = 10 * 1024 * 1024)

    private var reader: ReaderPageView? = null
    private var listener: Listener? = null
    private var documentId: String = ""
    private var annotationsByPage: Map<Int, List<Annotation>> = emptyMap()
    private var annotationById: Map<String, Annotation> = emptyMap()
    private var lastAnnotationsList: List<Annotation>? = null
    private var selectedIds: Set<String> = emptySet()

    private var mode: AnnotationMode = AnnotationMode.READING
    private var tool: Tool? = null
    private var style: AnnotationStyle = AnnotationStyle()
    private var textSelectEnabled: Boolean = false
    private var stylusOnly: Boolean = false
    private var palmRejection: Boolean = true
    private var lastStylusTime: Long = 0L

    private var gesture: Gesture = Gesture.NONE
    private var activePointerId: Int = -1
    private var gestureSlot: PageSlot? = null
    private var gestureLayoutRef: Any? = null
    private var gesturePageW: Float = 595f
    private var gesturePageH: Float = 842f
    private var downViewX: Float = 0f
    private var downViewY: Float = 0f
    private var downPagePoint: Pair<Float, Float>? = null
    private var currentPoints = ArrayList<StrokePoint>()
    private var activeStroke: Annotation? = null
    private var shapeOriginalPoints: List<StrokePoint> = emptyList()
    private var activeShapeType: AnnotationType? = null
    private var activeShapeStyle: AnnotationStyle = AnnotationStyle()
    private var lastPreviewSnapshotAt: Long = 0L
    private var lastErasePoint: Pair<Float, Float>? = null

    private var previewOverrides: LinkedHashMap<String, Annotation> = LinkedHashMap()
    private var hiddenIds: Set<String> = emptySet()
    private var gestureOriginals: List<Annotation> = emptyList()
    private var resizeOriginal: Annotation? = null
    private var rotateLastAngle: Float = 0f
    private var rotatePivot: Pair<Float, Float>? = null
    private var rotateStartAngle: Float = 0f

    private var lassoPoints = ArrayList<Pair<Float, Float>>()
    private var lassoStart: Pair<Float, Float>? = null

    private var textDragSlot: PageSlot? = null
    private var textDragStartPage: Pair<Float, Float>? = null
    private var textDragCurrentView: Pair<Float, Float>? = null
    private var textDragPointerId: Int = -1
    private var textSelection: TextSelection? = null
    private var textSelectionRects: List<PageBox> = emptyList()

    private var polygonActive: Boolean = false
    private var polygonPageIndex: Int = -1
    private var polygonPageW: Float = 595f
    private var polygonPageH: Float = 842f
    private var polygonPoints = ArrayList<StrokePoint>()
    private var lastPolygonTapAt: Long = 0L
    private var lastPolygonTapView: Pair<Float, Float>? = null

    private var laserPoints = ArrayList<Pair<Float, Float>>()
    private var lastEraseCursor: Triple<Float, Float, Float>? = null

    // Incremental live-stroke path: O(1) per new point with zero per-frame smoothing allocations.
    private val liveStrokePath = Path()
    private val liveStrokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
    }
    private var livePathPoints: List<StrokePoint>? = null
    private var livePathCount: Int = 0
    private var livePathPage: Int = -1
    private var livePathStyle: AnnotationStyle? = null
    private var livePathBrush: BrushKind? = null
    private var liveHasPressure: Boolean = false

    // Multi-pointer arbitration: two-finger gestures in annotate modes navigate the reader while
    // one-finger gestures draw/select. Rejected palms/fingers are consumed until lifted.
    private var navActive: Boolean = false
    private var navPointerId1: Int = -1
    private var navPointerId2: Int = -1
    private var navPrevFocusX: Float = 0f
    private var navPrevFocusY: Float = 0f
    private var navPrevSpan: Float = 0f
    private var rejectUntilUp: Boolean = false
    private var ignoreUntilAllUp: Boolean = false

    private val selectionFramePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 1.5f * density
        color = 0xFFD96B1F.toInt()
    }
    private val handleFillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
        color = Color.WHITE
    }
    private val handleStrokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 1.8f * density
        color = 0xFFD96B1F.toInt()
    }
    private val lassoPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 1.6f * density
        color = 0xFFD96B1F.toInt()
        pathEffect = DashPathEffect(floatArrayOf(7f * density, 5f * density), 0f)
    }
    private val lassoFillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
        color = 0x14D96B1F
    }
    private val textSelectionPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
        color = 0x553F8CFF
    }
    private val eraserCursorPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 1.4f * density
        color = 0xAA50463C.toInt()
    }
    private val laserGlowPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
        strokeWidth = 11f * density
        color = 0x33FF1744
    }
    private val laserCorePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
        strokeWidth = 3.5f * density
        color = 0xFFFF1744.toInt()
    }
    private val laserGlowDotPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
        color = 0x33FF1744
    }
    private val laserCoreDotPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
        color = 0xFFFF1744.toInt()
    }
    private val polygonPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 1.6f * density
        color = 0xFFD96B1F.toInt()
        pathEffect = DashPathEffect(floatArrayOf(6f * density, 4f * density), 0f)
    }

    private val laserClearRunnable = Runnable {
        laserPoints.clear()
        invalidate()
    }

    // ---------------------------------------------------------------------------------------
    // Configuration from Compose / ViewModel
    // ---------------------------------------------------------------------------------------

    fun setup(reader: ReaderPageView, listener: Listener) {
        this.reader = reader
        this.listener = listener
    }

    fun setDocumentId(id: String) {
        if (documentId != id) {
            documentId = id
            cancelGesture()
            clearTransientState()
        }
    }

    fun setAnnotations(list: List<Annotation>) {
        if (list === lastAnnotationsList) return
        lastAnnotationsList = list
        if (list.isEmpty()) {
            annotationsByPage = emptyMap()
            annotationById = emptyMap()
        } else {
            // Store each page's annotations in draw order so the renderer does not re-sort every
            // frame while scrolling or drawing on low-end devices.
            val ordered = list.sortedWith(compareBy<Annotation> { it.zIndex }.thenBy { it.createdAt })
            annotationsByPage = ordered.groupBy { it.pageIndex }
            annotationById = ordered.associateBy { it.id }
        }
        invalidate()
    }

    fun setSelection(ids: Set<String>) {
        if (selectedIds != ids) {
            selectedIds = ids
            invalidate()
        }
    }

    fun setMode(newMode: AnnotationMode, newTool: Tool?, newStyle: AnnotationStyle, newTextSelectEnabled: Boolean) {
        if (mode == newMode && tool == newTool && style == newStyle && textSelectEnabled == newTextSelectEnabled) return
        val changed = mode != newMode || tool != newTool || textSelectEnabled != newTextSelectEnabled
        if (polygonActive && (newMode != AnnotationMode.DRAWING || newTool != Tool.POLYGON)) {
            // ViewModel resets polygonActive in the same state transition; discard local preview
            // without mutating Compose state from inside the AndroidView update callback.
            finishPolygon(commit = false, notify = false)
        }
        if (changed) {
            cancelGesture()
            if (newMode != AnnotationMode.DRAWING) clearLaser(clearMode = false)
        }
        mode = newMode
        tool = newTool
        style = newStyle
        textSelectEnabled = newTextSelectEnabled
        invalidate()
    }

    fun updateStyle(newStyle: AnnotationStyle) {
        if (style != newStyle) {
            style = newStyle
            invalidate()
        }
    }

    fun setInputOptions(stylusOnlyDrawing: Boolean, palmRejectionEnabled: Boolean) {
        if (stylusOnly == stylusOnlyDrawing && palmRejection == palmRejectionEnabled) return
        stylusOnly = stylusOnlyDrawing
        palmRejection = palmRejectionEnabled
    }

    fun setTextSelection(selection: TextSelection?) {
        if (textSelection === selection) return
        textSelection = selection
        textSelectionRects = selection?.rects?.mapNotNull { r ->
            if (r.size == 4) PageBox(r[0], r[1], r[2], r[3]) else null
        }?.filter { it.width > 0.1f && it.height > 0.1f } ?: emptyList()
        invalidate()
    }

    fun cancelActiveGesture() = cancelGesture()

    /** Called synchronously when the reader scrolls/zooms so annotations never lag the page. */
    fun onReaderGeometryChanged() {
        invalidate()
    }

    fun clearTransientState() {
        resetLiveStrokePath()
        activeStroke = null
        previewOverrides.clear()
        hiddenIds = emptySet()
        lassoPoints.clear()
        lassoStart = null
        lastEraseCursor = null
        lastErasePoint = null
        clearLaser(clearMode = false)
        if (polygonActive) finishPolygon(commit = false, notify = true)
        textDragSlot = null
        textDragStartPage = null
        textDragCurrentView = null
        textSelection = null
        textSelectionRects = emptyList()
        listener?.onActiveStrokeChanged(null)
        invalidate()
    }

    override fun onDetachedFromWindow() {
        cancelGesture()
        clearLaser(clearMode = false)
        removeCallbacks(laserClearRunnable)
        renderer.clear()
        listener?.onActiveStrokeChanged(null)
        super.onDetachedFromWindow()
    }

    override fun onWindowFocusChanged(hasWindowFocus: Boolean) {
        super.onWindowFocusChanged(hasWindowFocus)
        if (!hasWindowFocus) cancelGesture()
    }

    // ---------------------------------------------------------------------------------------
    // Coordinate helpers
    // ---------------------------------------------------------------------------------------

    private fun contentX(): Float = reader?.contentScrollX ?: 0f
    private fun contentY(): Float = reader?.contentScrollY ?: 0f

    private fun toContent(viewX: Float, viewY: Float): Pair<Float, Float> = (viewX + contentX()) to (viewY + contentY())

    private fun slotAt(viewX: Float, viewY: Float): PageSlot? {
        val r = reader ?: return null
        val l = r.layoutOrNull ?: return null
        val (cx, cy) = toContent(viewX, viewY)
        return dev.pumpkinlabs.pulp.core.common.reader.ReaderLayoutEngine.pageAt(l, cx, cy)
    }

    /** Strict page hit (no nearest-page fallback); used so margins/toolbars never draw. */
    private fun pageSlotAt(viewX: Float, viewY: Float): PageSlot? = slotAt(viewX, viewY)

    private fun rawPagePoint(slot: PageSlot, viewX: Float, viewY: Float): Pair<Float, Float> {
        val (cx, cy) = toContent(viewX, viewY)
        val p = PageCoordinateMapper.viewToPage(slot, cx, cy)
        return p.x to p.y
    }

    private fun pagePoint(slot: PageSlot, viewX: Float, viewY: Float): Pair<Float, Float> {
        val (x, y) = rawPagePoint(slot, viewX, viewY)
        return x.coerceIn(0f, slot.baseWidthPt) to y.coerceIn(0f, slot.baseHeightPt)
    }

    private fun viewPoint(slot: PageSlot, pageX: Float, pageY: Float): Pair<Float, Float> {
        val v = PageCoordinateMapper.pageToView(slot, pageX, pageY)
        return (v.x - contentX()) to (v.y - contentY())
    }

    private fun annotationsOn(pageIndex: Int): List<Annotation> = annotationsByPage[pageIndex].orEmpty()

    private fun expandGroups(pageIndex: Int, seed: List<Annotation>): Set<String> {
        val all = annotationsOn(pageIndex)
        val groups = seed.mapNotNull { it.groupId }.toSet()
        val ids = LinkedHashSet<String>()
        seed.forEach { ids.add(it.id) }
        all.filter { it.groupId != null && it.groupId in groups }.forEach { ids.add(it.id) }
        return ids
    }

    // ---------------------------------------------------------------------------------------
    // Touch handling
    // ---------------------------------------------------------------------------------------

    override fun onTouchEvent(event: MotionEvent): Boolean {
        val r = reader ?: return false
        if (r.layoutOrNull == null) return true
        if (event.actionMasked == MotionEvent.ACTION_DOWN) {
            // Ask Android to deliver this touch/stylus stream immediately instead of batching.
            requestUnbufferedDispatch(event)
        }
        return when (mode) {
            AnnotationMode.PRESENTATION -> {
                handleLaserGesture(event)
                true
            }
            AnnotationMode.READING -> {
                if (!textSelectEnabled) return false
                handleTextSelect(event)
                true
            }
            AnnotationMode.DRAWING, AnnotationMode.SELECTION, AnnotationMode.EDIT -> {
                handleActiveMode(event)
                true
            }
        }
    }

    private fun trackStylus(event: MotionEvent) {
        val now = SystemClock.uptimeMillis()
        for (i in 0 until event.pointerCount) {
            val type = event.getToolType(i)
            if (type == MotionEvent.TOOL_TYPE_STYLUS || type == MotionEvent.TOOL_TYPE_ERASER) {
                lastStylusTime = now
            }
        }
    }

    private fun shouldRejectFinger(pointerType: Int): Boolean {
        if (pointerType != MotionEvent.TOOL_TYPE_FINGER) return false
        if (mode == AnnotationMode.DRAWING && stylusOnly && tool?.isEraser != true) return true
        return palmRejection && SystemClock.uptimeMillis() - lastStylusTime < PALM_WINDOW_MS
    }

    private fun clearLaser(clearMode: Boolean) {
        removeCallbacks(laserClearRunnable)
        laserPoints.clear()
        if (clearMode) postDelayed(laserClearRunnable, 650)
        invalidate()
    }

    private fun handleLaserGesture(event: MotionEvent) {
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                removeCallbacks(laserClearRunnable)
                laserPoints.clear()
                activePointerId = event.getPointerId(0)
                listener?.onInteractionStarted()
                reader?.stopAnimations()
                addLaserPoint(event.x, event.y)
                invalidate()
            }
            MotionEvent.ACTION_MOVE -> {
                val index = event.findPointerIndex(activePointerId).takeIf { it >= 0 } ?: event.actionIndex
                val count = event.historySize.coerceAtMost(16)
                for (h in 0 until count) {
                    addLaserPoint(event.getHistoricalX(index, h), event.getHistoricalY(index, h))
                }
                addLaserPoint(event.getX(index), event.getY(index))
                invalidate()
            }
            MotionEvent.ACTION_POINTER_UP -> Unit
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                activePointerId = -1
                if (laserPoints.isNotEmpty()) postDelayed(laserClearRunnable, 650)
            }
        }
    }

    private fun addLaserPoint(x: Float, y: Float) {
        if (pageSlotAt(x, y) == null && mode != AnnotationMode.PRESENTATION) return
        if (laserPoints.isNotEmpty()) {
            val last = laserPoints.last()
            if (hypot(x - last.first, y - last.second) < 1.5f) return
        }
        laserPoints.add(x to y)
        while (laserPoints.size > 800) laserPoints.removeAt(0)
    }

    private fun handleTextSelect(event: MotionEvent) {
        val action = event.actionMasked
        trackStylus(event)
        when (action) {
            MotionEvent.ACTION_DOWN -> {
                rejectUntilUp = false
                ignoreUntilAllUp = false
                if (gesture != Gesture.NONE) cancelGesture()
                activePointerId = event.getPointerId(0)
                if (shouldRejectFinger(event.getToolType(0))) {
                    rejectUntilUp = true
                    activePointerId = -1
                    return
                }
                val slot = pageSlotAt(event.x, event.y) ?: run {
                    activePointerId = -1
                    return
                }
                listener?.onInteractionStarted()
                reader?.stopAnimations()
                textDragSlot = slot
                textDragPointerId = activePointerId
                textDragStartPage = pagePoint(slot, event.x, event.y)
                textDragCurrentView = event.x to event.y
                gesture = Gesture.TEXT_SELECT
                invalidate()
            }
            MotionEvent.ACTION_POINTER_DOWN -> Unit
            MotionEvent.ACTION_MOVE -> {
                if (rejectUntilUp || ignoreUntilAllUp) return
                if (gesture != Gesture.TEXT_SELECT) return
                val index = event.findPointerIndex(textDragPointerId)
                if (index < 0) return
                textDragCurrentView = event.getX(index) to event.getY(index)
                invalidate()
            }
            MotionEvent.ACTION_POINTER_UP -> {
                val liftedId = event.getPointerId(event.actionIndex)
                if (gesture == Gesture.TEXT_SELECT && liftedId == textDragPointerId) {
                    finishTextSelection(event, event.actionIndex, cancelled = false)
                    ignoreUntilAllUp = true
                }
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                if (rejectUntilUp) {
                    rejectUntilUp = false
                    ignoreUntilAllUp = false
                    return
                }
                if (ignoreUntilAllUp) {
                    ignoreUntilAllUp = false
                    cleanupTextSelectState()
                    return
                }
                if (gesture == Gesture.TEXT_SELECT) {
                    val index = event.findPointerIndex(textDragPointerId).takeIf { it >= 0 } ?: event.actionIndex
                    finishTextSelection(event, index, cancelled = action == MotionEvent.ACTION_CANCEL)
                }
            }
            else -> Unit
        }
    }

    private fun finishTextSelection(event: MotionEvent, pointerIndex: Int, cancelled: Boolean) {
        val slot = textDragSlot
        val start = textDragStartPage
        if (!cancelled && slot != null && start != null && pointerIndex in 0 until event.pointerCount) {
            val end = pagePoint(slot, event.getX(pointerIndex), event.getY(pointerIndex))
            listener?.onTextRangeRequested(slot.pageIndex, start.first, start.second, end.first, end.second)
        }
        cleanupTextSelectState()
    }

    private fun cleanupTextSelectState() {
        textDragSlot = null
        textDragStartPage = null
        textDragCurrentView = null
        textDragPointerId = -1
        if (gesture == Gesture.TEXT_SELECT) gesture = Gesture.NONE
        activePointerId = -1
        invalidate()
    }

    private fun handleActiveMode(event: MotionEvent) {
        val action = event.actionMasked
        trackStylus(event)
        when (action) {
            MotionEvent.ACTION_DOWN -> {
                rejectUntilUp = false
                ignoreUntilAllUp = false
                navActive = false
                if (gesture != Gesture.NONE || activeStroke != null) cancelGesture()
                activePointerId = event.getPointerId(0)
                downViewX = event.x
                downViewY = event.y
                val pointerType = event.getToolType(0)
                if (shouldRejectFinger(pointerType)) {
                    rejectUntilUp = true
                    activePointerId = -1
                    return
                }
                if (polygonActive) {
                    handlePolygonTap(event.x, event.y)
                    activePointerId = -1
                    return
                }
                val slot = pageSlotAt(event.x, event.y)
                if (slot == null) {
                    if (mode == AnnotationMode.SELECTION || mode == AnnotationMode.EDIT) {
                        if (selectedIds.isNotEmpty()) listener?.onSelectionChanged(emptySet())
                    }
                    activePointerId = -1
                    return
                }
                listener?.onInteractionStarted()
                reader?.stopAnimations()
                gestureLayoutRef = reader?.layoutOrNull
                if (mode == AnnotationMode.DRAWING) {
                    startDrawingGesture(event, pointerType, slot)
                } else {
                    startSelectionGesture(event, slot)
                }
                if (gesture == Gesture.NONE) activePointerId = -1
            }

            MotionEvent.ACTION_POINTER_DOWN -> {
                if (rejectUntilUp || ignoreUntilAllUp) return
                if (navActive) return
                val primaryIndex = event.findPointerIndex(activePointerId).takeIf { it >= 0 } ?: 0
                val primaryType = event.getToolType(primaryIndex)
                if (primaryType == MotionEvent.TOOL_TYPE_STYLUS || primaryType == MotionEvent.TOOL_TYPE_ERASER) {
                    // Extra fingers are palms while a stylus gesture is active.
                    return
                }
                if (event.pointerCount >= 2) {
                    if (gesture == Gesture.LASER) clearLaser(clearMode = false)
                    if (gesture != Gesture.NONE || activeStroke != null || previewOverrides.isNotEmpty()) {
                        cancelGesture()
                    }
                    startNavigation(event, event.getPointerId(primaryIndex), event.getPointerId(event.actionIndex))
                }
            }

            MotionEvent.ACTION_MOVE -> {
                if (navActive) {
                    processNavigation(event)
                    return
                }
                if (rejectUntilUp || ignoreUntilAllUp) return
                if (gesture == Gesture.LASER) {
                    handleLaserGesture(event)
                    return
                }
                if (gesture == Gesture.NONE || activePointerId < 0) return
                if (gestureLayoutRef !== reader?.layoutOrNull) {
                    cancelGesture()
                    ignoreUntilAllUp = true
                    return
                }
                val index = event.findPointerIndex(activePointerId)
                if (index < 0) return
                val x = event.getX(index)
                val y = event.getY(index)
                val pressure = event.getPressure(index).coerceIn(0f, 1f)
                val tilt = tiltFor(event, index)
                updateActiveGesture(event, index, x, y, pressure, tilt)
            }

            MotionEvent.ACTION_POINTER_UP -> {
                val liftedId = event.getPointerId(event.actionIndex)
                if (navActive) {
                    if (liftedId == navPointerId1 || liftedId == navPointerId2) {
                        endNavigationState()
                    }
                    return
                }
                if (rejectUntilUp || ignoreUntilAllUp) return
                if (gesture == Gesture.LASER) return
                if (liftedId == activePointerId) {
                    val index = event.actionIndex
                    if (gesture == Gesture.TEXT_SELECT) {
                        finishTextSelection(event, index, cancelled = false)
                        activePointerId = -1
                        ignoreUntilAllUp = true
                        return
                    }
                    if (gesture != Gesture.NONE) {
                        updateActiveGesture(
                            event, index, event.getX(index), event.getY(index),
                            event.getPressure(index).coerceIn(0f, 1f), tiltFor(event, index),
                        )
                    }
                    finishGesture(cancelled = false)
                    activePointerId = -1
                    ignoreUntilAllUp = true
                }
            }

            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                val cancelled = action == MotionEvent.ACTION_CANCEL
                if (navActive) {
                    navActive = false
                    navPointerId1 = -1
                    navPointerId2 = -1
                    navPrevSpan = 0f
                    ignoreUntilAllUp = false
                    activePointerId = -1
                    return
                }
                if (rejectUntilUp) {
                    rejectUntilUp = false
                    ignoreUntilAllUp = false
                    activePointerId = -1
                    return
                }
                if (ignoreUntilAllUp) {
                    ignoreUntilAllUp = false
                    activePointerId = -1
                    gesture = Gesture.NONE
                    return
                }
                if (gesture == Gesture.LASER) {
                    handleLaserGesture(event)
                    gesture = Gesture.NONE
                    activePointerId = -1
                    return
                }
                if (gesture == Gesture.NONE || activePointerId < 0) {
                    activePointerId = -1
                    return
                }
                val index = event.findPointerIndex(activePointerId)
                if (index >= 0 && !cancelled) {
                    updateActiveGesture(
                        event, index, event.getX(index), event.getY(index),
                        event.getPressure(index).coerceIn(0f, 1f), tiltFor(event, index),
                    )
                }
                if (!cancelled && gesture == Gesture.TEXT_SELECT) {
                    val slot = textDragSlot
                    val start = textDragStartPage
                    if (slot != null && start != null && index >= 0) {
                        val end = pagePoint(slot, event.getX(index), event.getY(index))
                        listener?.onTextRangeRequested(slot.pageIndex, start.first, start.second, end.first, end.second)
                    }
                    cleanupTextSelectState()
                    return
                }
                finishGesture(cancelled)
                activePointerId = -1
            }

            else -> Unit
        }
    }

    private fun updateActiveGesture(
        event: MotionEvent,
        index: Int,
        x: Float,
        y: Float,
        pressure: Float,
        tilt: Float,
    ) {
        when (gesture) {
            Gesture.STROKE -> moveStroke(event, index, x, y, pressure, tilt)
            Gesture.SHAPE -> moveShape(x, y)
            Gesture.TEXT_BOX -> moveTextBox(x, y)
            Gesture.ERASE, Gesture.STYLUS_ERASE -> moveErase(x, y)
            Gesture.MOVE -> moveSelection(x, y)
            Gesture.RESIZE -> resizeSelection(x, y)
            Gesture.ROTATE -> rotateSelection(x, y)
            Gesture.LASSO -> moveLasso(x, y)
            Gesture.TEXT_SELECT -> {
                textDragCurrentView = x to y
                invalidate()
            }
            else -> Unit
        }
    }

    private fun startNavigation(event: MotionEvent, id1: Int, id2: Int) {
        val i1 = event.findPointerIndex(id1)
        val i2 = event.findPointerIndex(id2)
        if (i1 < 0 || i2 < 0) return
        navActive = true
        navPointerId1 = id1
        navPointerId2 = id2
        navPrevFocusX = (event.getX(i1) + event.getX(i2)) * 0.5f
        navPrevFocusY = (event.getY(i1) + event.getY(i2)) * 0.5f
        navPrevSpan = hypot(event.getX(i2) - event.getX(i1), event.getY(i2) - event.getY(i1))
        ignoreUntilAllUp = true
        gesture = Gesture.NONE
        activePointerId = -1
    }

    private fun processNavigation(event: MotionEvent) {
        val i1 = event.findPointerIndex(navPointerId1)
        val i2 = event.findPointerIndex(navPointerId2)
        if (i1 < 0 || i2 < 0) return
        val x1 = event.getX(i1)
        val y1 = event.getY(i1)
        val x2 = event.getX(i2)
        val y2 = event.getY(i2)
        val focusX = (x1 + x2) * 0.5f
        val focusY = (y1 + y2) * 0.5f
        val span = hypot(x2 - x1, y2 - y1)
        if (navPrevSpan > 1f && span > 1f) {
            val scale = (span / navPrevSpan).coerceIn(0.5f, 2f)
            reader?.applyNavigationGesture(
                panDxView = focusX - navPrevFocusX,
                panDyView = focusY - navPrevFocusY,
                scaleFactor = scale,
                focusX = focusX,
                focusY = focusY,
            )
        } else {
            reader?.applyNavigationGesture(
                panDxView = focusX - navPrevFocusX,
                panDyView = focusY - navPrevFocusY,
                scaleFactor = 1f,
                focusX = focusX,
                focusY = focusY,
            )
        }
        navPrevFocusX = focusX
        navPrevFocusY = focusY
        navPrevSpan = span
    }

    private fun endNavigationState() {
        navActive = false
        navPointerId1 = -1
        navPointerId2 = -1
        navPrevSpan = 0f
        ignoreUntilAllUp = true
        gesture = Gesture.NONE
        activePointerId = -1
    }

    // ---------------------------------------------------------------------------------------
    // Drawing gestures
    // ---------------------------------------------------------------------------------------

    private fun startDrawingGesture(event: MotionEvent, pointerType: Int, slot: PageSlot) {
        val x = event.x
        val y = event.y
        // Stylus eraser button temporarily erases strokes.
        if (pointerType == MotionEvent.TOOL_TYPE_ERASER) {
            gesture = Gesture.STYLUS_ERASE
            gestureSlot = slot
            gesturePageW = slot.baseWidthPt
            gesturePageH = slot.baseHeightPt
            lastErasePoint = null
            moveErase(x, y)
            return
        }
        val currentTool = tool ?: return
        if (currentTool == Tool.LASER_POINTER) {
            gesture = Gesture.LASER
            handleLaserGesture(event)
            return
        }
        if (currentTool == Tool.HIGHLIGHTER_TEXT) {
            textDragSlot = slot
            textDragPointerId = activePointerId
            textDragStartPage = pagePoint(slot, x, y)
            textDragCurrentView = x to y
            gesture = Gesture.TEXT_SELECT
            invalidate()
            return
        }
        gestureSlot = slot
        gesturePageW = slot.baseWidthPt
        gesturePageH = slot.baseHeightPt
        val pp = pagePoint(slot, x, y)
        downPagePoint = pp
        when {
            currentTool.isEraser -> {
                gesture = Gesture.ERASE
                lastErasePoint = null
                moveErase(x, y)
            }
            currentTool == Tool.POLYGON -> {
                polygonActive = true
                polygonPageIndex = slot.pageIndex
                polygonPageW = slot.baseWidthPt
                polygonPageH = slot.baseHeightPt
                polygonPoints.clear()
                polygonPoints.add(StrokePoint(pp.first, pp.second))
                lastPolygonTapAt = event.eventTime
                lastPolygonTapView = x to y
                gesture = Gesture.NONE
                listener?.onPolygonActiveChanged(true)
                invalidate()
            }
            currentTool.isDrawingStroke -> {
                gesture = Gesture.STROKE
                liveHasPressure = false
                currentPoints = ArrayList()
                val p = StrokePoint(pp.first, pp.second, pressureFor(event, 0), tiltFor(event, 0), 0L)
                currentPoints.add(p)
                val type = if (currentTool == Tool.SPRAY) AnnotationType.SPRAY else AnnotationPresets.typeFor(currentTool) ?: AnnotationType.INK
                activeStroke = buildStrokeAnnotation(type, currentPoints, slot)
                notifyPreviewSnapshot(force = true)
                invalidate()
            }
            currentTool.isShape -> {
                gesture = Gesture.SHAPE
                val type = AnnotationPresets.typeFor(currentTool) ?: run {
                    gesture = Gesture.NONE
                    return
                }
                activeShapeType = type
                activeShapeStyle = styleForTool(currentTool)
                shapeOriginalPoints = listOf(StrokePoint(pp.first, pp.second), StrokePoint(pp.first, pp.second))
                activeStroke = buildShapeAnnotation(type, pp.first, pp.second, slot, activeShapeStyle)
                notifyPreviewSnapshot(force = true)
                invalidate()
            }
            currentTool == Tool.STICKY_NOTE -> {
                val hit = annotationsOn(slot.pageIndex).lastOrNull {
                    it.type == AnnotationType.STICKY_NOTE && !it.locked &&
                        AnnotationGeometry.hitTest(it, pp.first, pp.second, 8f * density / slot.scale)
                }
                listener?.onStickyNoteRequested(hit, slot.pageIndex, pp.first, pp.second, slot.baseWidthPt, slot.baseHeightPt)
                gesture = Gesture.NONE
            }
            currentTool == Tool.TEXT_BOX -> {
                val hit = annotationsOn(slot.pageIndex).lastOrNull {
                    it.type == AnnotationType.TEXT_BOX && !it.locked &&
                        AnnotationGeometry.hitTest(it, pp.first, pp.second, 8f * density / slot.scale)
                }
                if (hit != null) {
                    listener?.onTextBoxRequested(hit, hit.bounds, slot.pageIndex, slot.baseWidthPt, slot.baseHeightPt)
                    gesture = Gesture.NONE
                    return
                }
                gesture = Gesture.TEXT_BOX
                activeStroke = buildBoxPreview(AnnotationType.TEXT_BOX, pp.first, pp.second, slot, style.copy(fontSizePt = style.fontSizePt.coerceAtLeast(11f)))
                invalidate()
            }
            currentTool == Tool.STAMP -> {
                listener?.onStampRequested(slot.pageIndex, pp.first, pp.second, slot.baseWidthPt, slot.baseHeightPt)
                gesture = Gesture.NONE
            }
            else -> {
                gesture = Gesture.NONE
            }
        }
    }

    private fun pressureFor(event: MotionEvent, index: Int): Float =
        if (event.getToolType(index) == MotionEvent.TOOL_TYPE_FINGER) 0.5f else event.getPressure(index).coerceIn(0.02f, 1f)

    private fun tiltFor(event: MotionEvent, index: Int): Float =
        runCatching { (event.getAxisValue(MotionEvent.AXIS_TILT, index) / (Math.PI.toFloat() / 2f)).coerceIn(-1f, 1f) }.getOrDefault(0f)

    private fun styleForTool(t: Tool): AnnotationStyle {
        val base = style.normalized()
        return when (t) {
            Tool.FREEFORM_SHAPE -> base.copy(brush = BrushKind.SHAPE, texture = BrushTexture.TEXTURED, smoothing = max(base.smoothing, 0.35f))
            Tool.POLYGON -> base.copy(brush = BrushKind.SHAPE, texture = BrushTexture.SMOOTH, taper = false)
            Tool.LINE, Tool.RULER, Tool.ARROW, Tool.RECTANGLE, Tool.ROUNDED_RECTANGLE, Tool.CIRCLE, Tool.ELLIPSE, Tool.TRIANGLE -> base.copy(brush = BrushKind.SHAPE, taper = false)
            else -> base
        }
    }

    private fun buildStrokeAnnotation(type: AnnotationType, points: List<StrokePoint>, slot: PageSlot): Annotation {
        val t = tool
        val st = styleForTool(t ?: Tool.BALLPOINT)
        return Annotation(
            id = PREVIEW_ID,
            documentId = documentId,
            pageIndex = slot.pageIndex,
            type = type,
            style = st,
            points = points,
            pageWidthPt = slot.baseWidthPt,
            pageHeightPt = slot.baseHeightPt,
            createdAt = System.currentTimeMillis(),
        )
    }

    private fun buildShapeAnnotation(type: AnnotationType, x1: Float, y2: Float, slot: PageSlot, st: AnnotationStyle): Annotation {
        val start = shapeOriginalPoints.firstOrNull() ?: StrokePoint(x1, y2)
        return Annotation(
            id = PREVIEW_ID,
            documentId = documentId,
            pageIndex = slot.pageIndex,
            type = type,
            style = st,
            points = listOf(start, StrokePoint(x1, y2)),
            pageWidthPt = slot.baseWidthPt,
            pageHeightPt = slot.baseHeightPt,
        )
    }

    private fun buildBoxPreview(type: AnnotationType, x: Float, y: Float, slot: PageSlot, st: AnnotationStyle): Annotation {
        val start = downPagePoint ?: (x to y)
        return Annotation(
            id = PREVIEW_ID,
            documentId = documentId,
            pageIndex = slot.pageIndex,
            type = type,
            style = st,
            points = listOf(StrokePoint(start.first, start.second), StrokePoint(x, y)),
            pageWidthPt = slot.baseWidthPt,
            pageHeightPt = slot.baseHeightPt,
        )
    }

    private fun moveStroke(event: MotionEvent, index: Int, x: Float, y: Float, pressure: Float, tilt: Float) {
        val slot = gestureSlot ?: return
        val histCount = min(event.historySize, 16)
        for (h in 0 until histCount) {
            val hx = event.getHistoricalX(index, h)
            val hy = event.getHistoricalY(index, h)
            appendStrokePoint(slot, hx, hy, pressure, tilt)
        }
        appendStrokePoint(slot, x, y, pressure, tilt)
        val t = tool ?: return
        val type = if (t == Tool.SPRAY) AnnotationType.SPRAY else AnnotationPresets.typeFor(t) ?: AnnotationType.INK
        val preview = buildStrokeAnnotation(type, currentPoints, slot)
        activeStroke = preview
        notifyPreviewSnapshot(force = false)
        invalidate()
    }

    private fun appendStrokePoint(slot: PageSlot, viewX: Float, viewY: Float, pressure: Float, tilt: Float) {
        val pp = pagePoint(slot, viewX, viewY)
        val last = currentPoints.lastOrNull()
        // Keep roughly sub-pixel spacing in screen space: dense enough at high zoom, but avoid
        // accumulating huge stroke point lists while zoomed out on low-end devices.
        val minDist = 0.65f / slot.scale.coerceAtLeast(0.05f)
        if (last != null && hypot(pp.first - last.x, pp.second - last.y) < minDist) return
        currentPoints.add(StrokePoint(pp.first, pp.second, pressure, tilt, SystemClock.uptimeMillis()))
        if (pressure != 0.5f) liveHasPressure = true
    }

    private fun moveShape(x: Float, y: Float) {
        val slot = gestureSlot ?: return
        val type = activeShapeType ?: return
        val start = shapeOriginalPoints.firstOrNull() ?: return
        var pp = pagePoint(slot, x, y)
        if (tool == Tool.CIRCLE) {
            // Constrain Circle tool to a square bounding box.
            val dx = pp.first - start.x
            val dy = pp.second - start.y
            val side = max(abs(dx), abs(dy))
            pp = (start.x + if (dx < 0) -side else side).coerceIn(0f, slot.baseWidthPt) to (start.y + if (dy < 0) -side else side).coerceIn(0f, slot.baseHeightPt)
        }
        activeStroke = Annotation(
            id = PREVIEW_ID, documentId = documentId, pageIndex = slot.pageIndex, type = type,
            style = activeShapeStyle, points = listOf(start, StrokePoint(pp.first, pp.second)),
            pageWidthPt = slot.baseWidthPt, pageHeightPt = slot.baseHeightPt,
        )
        invalidate()
    }

    private fun moveTextBox(x: Float, y: Float) {
        val slot = gestureSlot ?: return
        val pp = pagePoint(slot, x, y)
        activeStroke = buildBoxPreview(AnnotationType.TEXT_BOX, pp.first, pp.second, slot, style.copy(fontSizePt = style.fontSizePt.coerceAtLeast(11f)))
        invalidate()
    }

    private fun moveErase(x: Float, y: Float) {
        val slot = gestureSlot ?: return
        if (pageSlotAt(x, y)?.pageIndex != slot.pageIndex) return
        val pp = rawPagePoint(slot, x, y)
        if (pp.first < -0.5f || pp.second < -0.5f || pp.first > slot.baseWidthPt + 0.5f || pp.second > slot.baseHeightPt + 0.5f) return
        val pixel = gesture == Gesture.ERASE && tool == Tool.ERASER_PIXEL
        val radiusPt = when (gesture) {
            Gesture.STYLUS_ERASE -> 10f * density / slot.scale
            else -> (style.widthPt.coerceIn(2f, 144f) * 0.5f)
        }
        val cursorRadiusView = radiusPt * slot.scale
        lastEraseCursor = Triple(x, y, cursorRadiusView)
        val clamped = pp.first.coerceIn(0f, slot.baseWidthPt) to pp.second.coerceIn(0f, slot.baseHeightPt)
        val last = lastErasePoint
        if (last != null) {
            val dist = hypot(clamped.first - last.first, clamped.second - last.second)
            if (dist < 1.5f) {
                invalidate()
                return
            }
            // Interpolate eraser samples on fast drags so a quick swipe does not skip thin strokes.
            val step = max(1.5f, radiusPt * 0.45f)
            val segments = minOf(32, kotlin.math.ceil(dist / step).toInt().coerceAtLeast(1))
            for (i in 1..segments) {
                val t = i.toFloat() / segments
                val px = last.first + (clamped.first - last.first) * t
                val py = last.second + (clamped.second - last.second) * t
                listener?.onEraseAt(slot.pageIndex, px, py, radiusPt, pixel)
            }
        } else {
            listener?.onEraseAt(slot.pageIndex, clamped.first, clamped.second, radiusPt, pixel)
        }
        lastErasePoint = clamped
        invalidate()
    }

    private fun moveLasso(x: Float, y: Float) {
        val last = lassoPoints.lastOrNull()
        if (last != null && hypot(x - last.first, y - last.second) < 1.5f) return
        lassoPoints.add(x to y)
        invalidate()
    }

    // ---------------------------------------------------------------------------------------
    // Selection gestures
    // ---------------------------------------------------------------------------------------

    private fun startSelectionGesture(event: MotionEvent, slot: PageSlot) {
        gestureSlot = slot
        gesturePageW = slot.baseWidthPt
        gesturePageH = slot.baseHeightPt
        val selectedOnPage = annotationsOn(slot.pageIndex).filter { it.id in selectedIds }
        // 1. Handles (single selection).
        val single = selectedOnPage.singleOrNull()?.takeIf { !it.locked }
        if (single != null) {
            val handle = handleHit(single, slot, event.x, event.y)
            if (handle == Handle.ROTATE) {
                gesture = Gesture.ROTATE
                resizeOriginal = single
                val pivot = AnnotationGeometry.rotationPivot(single)
                rotatePivot = pivot
                val pp = pagePoint(slot, event.x, event.y)
                rotateStartAngle = atan2((pp.second - pivot.second).toDouble(), (pp.first - pivot.first).toDouble()).toFloat()
                rotateLastAngle = rotateStartAngle
                beginOverrides(listOf(single))
                return
            }
            if (handle == Handle.RESIZE) {
                gesture = Gesture.RESIZE
                resizeOriginal = single
                beginOverrides(listOf(single))
                return
            }
        }
        // 2. Annotation hit.
        val pp = pagePoint(slot, event.x, event.y)
        val tolerance = 8f * density / slot.scale
        val hit = annotationsOn(slot.pageIndex).lastOrNull { AnnotationGeometry.hitTest(it, pp.first, pp.second, tolerance) }
        if (hit != null) {
            val ids = expandGroups(slot.pageIndex, listOf(hit))
            val already = hit.id in selectedIds
            if (!already) listener?.onSelectionChanged(ids)
            val effectiveIds = if (already) selectedIds else ids
            val movable = annotationsOn(slot.pageIndex).filter { it.id in effectiveIds && !it.locked }
            if (movable.isNotEmpty()) {
                gesture = Gesture.MOVE
                downPagePoint = pp
                gestureOriginals = movable
                previewOverrides = LinkedHashMap()
                movable.forEach { previewOverrides[it.id] = it }
                hiddenIds = movable.map { it.id }.toSet()
                invalidate()
            }
            return
        }
        // 3. Lasso / empty tap.
        gesture = Gesture.LASSO
        lassoStart = event.x to event.y
        lassoPoints = ArrayList()
        lassoPoints.add(event.x to event.y)
    }

    private fun beginOverrides(list: List<Annotation>) {
        gestureOriginals = list
        previewOverrides = LinkedHashMap()
        list.forEach { previewOverrides[it.id] = it }
        hiddenIds = list.map { it.id }.toSet()
        invalidate()
    }

    private fun moveSelection(x: Float, y: Float) {
        val slot = gestureSlot ?: return
        val start = downPagePoint ?: return
        val pp = pagePoint(slot, x, y)
        val dx = pp.first - start.first
        val dy = pp.second - start.second
        val moved = AnnotationGeometry.translateGroup(gestureOriginals, dx, dy, slot.baseWidthPt, slot.baseHeightPt)
        moved.forEach { previewOverrides[it.id] = it }
        invalidate()
    }

    private fun resizeSelection(x: Float, y: Float) {
        val slot = gestureSlot ?: return
        val original = resizeOriginal ?: return
        val pp = pagePoint(slot, x, y)
        val old = original.bounds
        // Resize from bottom-right; keep top-left fixed.
        val proposed = PageBox(
            old.left,
            old.top,
            pp.first.coerceIn(old.left + 4f, slot.baseWidthPt.coerceAtLeast(old.left + 4f)),
            pp.second.coerceIn(old.top + 4f, slot.baseHeightPt.coerceAtLeast(old.top + 4f)),
        )
        previewOverrides[original.id] = AnnotationGeometry.resize(original, old, proposed)
        invalidate()
    }

    private fun rotateSelection(x: Float, y: Float) {
        val slot = gestureSlot ?: return
        val original = resizeOriginal ?: return
        val pivot = rotatePivot ?: AnnotationGeometry.rotationPivot(original)
        val pp = pagePoint(slot, x, y)
        val angle = atan2((pp.second - pivot.second).toDouble(), (pp.first - pivot.first).toDouble()).toFloat()
        var delta = Math.toDegrees((angle - rotateStartAngle).toDouble()).toFloat()
        if (delta > 180f) delta -= 360f
        if (delta < -180f) delta += 360f
        rotateLastAngle = angle
        previewOverrides[original.id] = AnnotationGeometry.rotateAround(original, delta, pivot)
        invalidate()
    }

    private enum class Handle { NONE, RESIZE, ROTATE }

    private fun handlePositions(a: Annotation, slot: PageSlot): Triple<Pair<Float, Float>, Pair<Float, Float>, Pair<Float, Float>>? {
        // Returns (bottomRightResize, rotateHandle, topLeft) in view coords.
        val vb = AnnotationGeometry.visualBounds(a)
        val tl = viewPoint(slot, vb.left, vb.top)
        val tr = viewPoint(slot, vb.right, vb.top)
        val br = viewPoint(slot, vb.right, vb.bottom)
        val center = viewPoint(slot, vb.centerX, vb.centerY)
        val topMid = ((tl.first + tr.first) / 2f) to ((tl.second + tr.second) / 2f)
        val vx = topMid.first - center.first
        val vy = topMid.second - center.second
        val len = hypot(vx, vy).coerceAtLeast(0.001f)
        val off = 30f * density
        val rotate = (topMid.first + vx / len * off) to (topMid.second + vy / len * off)
        return Triple(br, rotate, tl)
    }

    private fun handleHit(a: Annotation, slot: PageSlot, viewX: Float, viewY: Float): Handle {
        if (a.rotationDeg.mod(360f) == 0f) {
            val vb = AnnotationGeometry.visualBounds(a)
            val br = viewPoint(slot, vb.right, vb.bottom)
            if (hypot(viewX - br.first, viewY - br.second) <= 24f * density) return Handle.RESIZE
        }
        val (_, rotate, _) = handlePositions(a, slot) ?: return Handle.NONE
        if (hypot(viewX - rotate.first, viewY - rotate.second) <= 24f * density) return Handle.ROTATE
        return Handle.NONE
    }

    private fun finishGesture(cancelled: Boolean) {
        val finished = gesture
        when (finished) {
            Gesture.STROKE -> {
                val draft = activeStroke
                if (!cancelled && draft != null && currentPoints.isNotEmpty()) {
                    val type = draft.type
                    val final = finalizeNewAnnotation(draft.copy(points = currentPoints.toList()), gestureSlot?.baseWidthPt ?: gesturePageW, gestureSlot?.baseHeightPt ?: gesturePageH)
                    listener?.onAnnotationAdded(final)
                }
                activeStroke = null
                currentPoints = ArrayList()
                listener?.onActiveStrokeChanged(null)
            }
            Gesture.SHAPE -> {
                val draft = activeStroke
                if (!cancelled && draft != null && draft.points.size >= 2) {
                    val a = draft.points[0]
                    val b = draft.points[1]
                    val dist = hypot(a.x - b.x, a.y - b.y)
                    val minSize = if (draft.type == AnnotationType.LINE || draft.type == AnnotationType.ARROW) 1.5f else 3f
                    if (abs(a.x - b.x) >= minSize || abs(a.y - b.y) >= minSize || dist >= minSize) {
                        listener?.onAnnotationAdded(finalizeNewAnnotation(draft, gesturePageW, gesturePageH))
                    }
                }
                activeStroke = null
                activeShapeType = null
            }
            Gesture.TEXT_BOX -> {
                val draft = activeStroke
                val slot = gestureSlot
                if (!cancelled && slot != null) {
                    var b = draft?.bounds ?: PageBox(0f, 0f, 0f, 0f)
                    val minW = 160f * density / slot.scale
                    val minH = 44f * density / slot.scale
                    if (b.width < 24f * density / slot.scale || b.height < 16f * density / slot.scale) {
                        val start = downPagePoint ?: (b.left to b.top)
                        val x0 = start.first.coerceIn(0f, max(0f, slot.baseWidthPt - minW))
                        val y0 = start.second.coerceIn(0f, max(0f, slot.baseHeightPt - minH * 0.6f))
                        b = PageBox(x0, y0, minOf(slot.baseWidthPt, x0 + minW), minOf(slot.baseHeightPt, y0 + minH))
                    } else {
                        b = b.normalized()
                        // Keep box inside page.
                        if (b.left < 0f || b.top < 0f || b.right > slot.baseWidthPt || b.bottom > slot.baseHeightPt) {
                            b = PageBox(b.left.coerceIn(0f, slot.baseWidthPt), b.top.coerceIn(0f, slot.baseHeightPt), b.right.coerceIn(0f, slot.baseWidthPt), b.bottom.coerceIn(0f, slot.baseHeightPt))
                        }
                    }
                    listener?.onTextBoxRequested(null, b, slot.pageIndex, slot.baseWidthPt, slot.baseHeightPt)
                }
                activeStroke = null
            }
            Gesture.ERASE, Gesture.STYLUS_ERASE -> {
                lastEraseCursor = null
                lastErasePoint = null
            }
            Gesture.MOVE, Gesture.RESIZE, Gesture.ROTATE -> {
                val previews = previewOverrides.values.toList()
                val changed = !cancelled && previews.any { p -> gestureOriginals.firstOrNull { it.id == p.id } != p }
                if (changed) listener?.onAnnotationsUpdated(previews)
            }
            Gesture.LASSO -> {
                val slot = gestureSlot
                val start = lassoStart
                if (!cancelled && slot != null && start != null && lassoPoints.size > 2) {
                    val moved = lassoPoints.any { hypot(it.first - start.first, it.second - start.second) > 6f * density }
                    if (moved) {
                        val pagePoly = ArrayList<Pair<Float, Float>>(lassoPoints.size)
                        for ((vx, vy) in lassoPoints) {
                            // Lasso is stored in view coords; convert through current scroll (scroll doesn't change during gesture).
                            val (cx, cy) = toContent(vx, vy)
                            val p = PageCoordinateMapper.viewToPage(slot, cx, cy)
                            pagePoly.add(p.x to p.y)
                        }
                        val hits = AnnotationGeometry.lassoSelect(annotationsOn(slot.pageIndex), pagePoly)
                        listener?.onSelectionChanged(expandGroups(slot.pageIndex, hits))
                    } else {
                        listener?.onSelectionChanged(emptySet())
                    }
                } else if (!cancelled) {
                    listener?.onSelectionChanged(emptySet())
                }
                lassoPoints.clear()
                lassoStart = null
            }
            Gesture.TEXT_SELECT -> {
                cleanupTextSelectState()
            }
            Gesture.LASER -> clearLaser(clearMode = true)
            Gesture.NONE -> Unit
        }
        if (finished == Gesture.SHAPE || finished == Gesture.TEXT_BOX) {
            listener?.onActiveStrokeChanged(null)
        }
        gesture = Gesture.NONE
        activePointerId = -1
        previewOverrides = LinkedHashMap()
        hiddenIds = emptySet()
        gestureOriginals = emptyList()
        resizeOriginal = null
        gestureSlot = null
        gestureLayoutRef = null
        downPagePoint = null
        activeShapeType = null
        rotatePivot = null
        if (finished != Gesture.STROKE && finished != Gesture.SHAPE && finished != Gesture.TEXT_BOX) {
            // Ensure no stale preview survives an unexpected cancellation.
            activeStroke = null
        }
        if (finished == Gesture.STROKE) {
            activeStroke = null
            resetLiveStrokePath()
        }
        invalidate()
    }

    private fun finalizeNewAnnotation(a: Annotation, pageW: Float, pageH: Float): Annotation {
        val now = System.currentTimeMillis()
        val needsSeed = a.type == AnnotationType.SPRAY || a.style.brush == BrushKind.PENCIL || a.style.brush == BrushKind.BRUSH
        return a.copy(
            id = UUID.randomUUID().toString(),
            documentId = documentId,
            style = a.style.copy(seed = if (needsSeed && a.style.seed == 0L) java.security.SecureRandom().nextLong() else a.style.seed).normalized(),
            pageWidthPt = pageW,
            pageHeightPt = pageH,
            createdAt = now,
            updatedAt = now,
            zIndex = 0,
        )
    }

    private fun notifyPreviewSnapshot(force: Boolean) {
        val now = SystemClock.uptimeMillis()
        val minInterval = when {
            currentPoints.size > 4000 -> 650L
            currentPoints.size > 1500 -> 400L
            else -> 240L
        }
        if (!force && now - lastPreviewSnapshotAt < minInterval) return
        lastPreviewSnapshotAt = now
        val preview = activeStroke ?: return
        // Hand the ViewModel an immutable snapshot for crash-recovery drafts.
        listener?.onActiveStrokeChanged(preview.copy(points = preview.points.toList()))
    }

    private fun resetLiveStrokePath() {
        liveStrokePath.rewind()
        livePathPoints = null
        livePathCount = 0
        livePathPage = -1
        livePathStyle = null
        livePathBrush = null
        liveHasPressure = false
    }

    /**
     * Draws the in-progress freehand stroke from an incrementally appended Path. The committed
     * renderer applies full smoothing/pressure/grain/spray styles when the stroke is lifted; during
     * writing this path adds one line segment per new sampled point instead of re-smoothing and
     * re-allocating the entire stroke every frame.
     */
    private fun drawLiveStroke(canvas: Canvas, slot: PageSlot, a: Annotation) {
        val points = a.points
        if (points.isEmpty()) return
        if (livePathPoints !== points || livePathCount > points.size || livePathPage != slot.pageIndex ||
            livePathStyle != a.style || livePathBrush != a.style.brush
        ) {
            liveStrokePath.rewind()
            liveStrokePath.moveTo(points[0].x, points[0].y)
            livePathPoints = points
            livePathCount = 1
            livePathPage = slot.pageIndex
            livePathStyle = a.style
            livePathBrush = a.style.brush
        }
        while (livePathCount < points.size) {
            val p = points[livePathCount]
            liveStrokePath.lineTo(p.x, p.y)
            livePathCount++
        }
        val save = canvas.save()
        canvas.translate(slot.rect.centerX, slot.rect.centerY)
        canvas.rotate(slot.rotationSteps * 90f)
        canvas.translate(-slot.baseWidthPx / 2f, -slot.baseHeightPx / 2f)
        canvas.scale(slot.scale, slot.scale)
        val base = a.style.colorArgb.toInt()
        val baseAlpha = Color.alpha(base) / 255f
        val alpha = (baseAlpha * a.style.alpha.coerceIn(0f, 1f) * 255f).roundToInt().coerceIn(0, 255)
        liveStrokePaint.color = (base and 0x00FFFFFF) or (alpha shl 24)
        val brush = a.style.brush
        liveStrokePaint.strokeWidth = a.style.widthPt.coerceAtLeast(0.2f) * if (liveHasPressure) 0.72f else 1f
        liveStrokePaint.strokeCap = if (brush == BrushKind.MARKER) Paint.Cap.BUTT else Paint.Cap.ROUND
        if (livePathCount == 1) {
            liveStrokePaint.style = Paint.Style.FILL
            canvas.drawCircle(points[0].x, points[0].y, liveStrokePaint.strokeWidth * 0.5f, liveStrokePaint)
            liveStrokePaint.style = Paint.Style.STROKE
        } else {
            canvas.drawPath(liveStrokePath, liveStrokePaint)
        }
        canvas.restoreToCount(save)
    }

    private fun cancelGesture() {
        resetLiveStrokePath()
        val had = gesture != Gesture.NONE || activeStroke != null || previewOverrides.isNotEmpty() ||
            gestureOriginals.isNotEmpty() || navActive
        gesture = Gesture.NONE
        activePointerId = -1
        activeStroke = null
        currentPoints = ArrayList()
        previewOverrides = LinkedHashMap()
        hiddenIds = emptySet()
        gestureOriginals = emptyList()
        resizeOriginal = null
        rotatePivot = null
        lassoPoints.clear()
        lassoStart = null
        lastEraseCursor = null
        lastErasePoint = null
        textDragSlot = null
        textDragStartPage = null
        textDragCurrentView = null
        textDragPointerId = -1
        activeShapeType = null
        gestureSlot = null
        gestureLayoutRef = null
        downPagePoint = null
        navActive = false
        navPointerId1 = -1
        navPointerId2 = -1
        navPrevSpan = 0f
        rejectUntilUp = false
        ignoreUntilAllUp = false
        clearLaser(clearMode = false)
        if (had) {
            listener?.onActiveStrokeChanged(null)
        }
        invalidate()
    }

    // ---------------------------------------------------------------------------------------
    // Polygon tool
    // ---------------------------------------------------------------------------------------

    private fun polygonSlot(): PageSlot? {
        if (!polygonActive || polygonPageIndex < 0) return null
        return reader?.layoutOrNull?.slots?.firstOrNull { it.pageIndex == polygonPageIndex }
    }

    private fun handlePolygonTap(x: Float, y: Float) {
        val slot = reader?.pageSlotAtView(x, y) ?: return
        if (slot.pageIndex != polygonPageIndex) return
        val pp = pagePoint(slot, x, y)
        val now = SystemClock.uptimeMillis()
        val first = polygonPoints.firstOrNull()
        val lastView = lastPolygonTapView
        val isDoubleTap = lastView != null && now - lastPolygonTapAt < 330L &&
            hypot(x - lastView.first, y - lastView.second) < 24f * density
        if (isDoubleTap) {
            if (polygonPoints.size >= 3) {
                finishPolygon(commit = true)
            } else if (polygonPoints.isNotEmpty()) {
                // A quick second tap while building is treated as a duplicate tap, not a vertex.
                lastPolygonTapAt = now
                lastPolygonTapView = x to y
            }
            return
        }
        if (first != null && polygonPoints.size >= 3) {
            val firstView = viewPoint(slot, first.x, first.y)
            if (hypot(x - firstView.first, y - firstView.second) < 18f * density) {
                finishPolygon(commit = true)
                return
            }
        }
        val lastPoint = polygonPoints.lastOrNull()
        if (lastPoint == null || hypot(pp.first - lastPoint.x, pp.second - lastPoint.y) > 0.75f) {
            polygonPoints.add(StrokePoint(pp.first, pp.second))
        }
        lastPolygonTapAt = now
        lastPolygonTapView = x to y
        invalidate()
    }

    private fun finishPolygon(commit: Boolean, notify: Boolean = true) {
        val pageIndex = polygonPageIndex
        val pageW = polygonPageW
        val pageH = polygonPageH
        val currentSlot = polygonSlot()
        val points = polygonPoints.toList()
        polygonActive = false
        polygonPageIndex = -1
        polygonPoints = ArrayList()
        lastPolygonTapView = null
        if (notify) listener?.onPolygonActiveChanged(false)
        if (commit && pageIndex >= 0 && points.size >= 3) {
            val now = System.currentTimeMillis()
            val annotation = Annotation(
                id = UUID.randomUUID().toString(),
                documentId = documentId,
                pageIndex = pageIndex,
                type = AnnotationType.INK,
                style = styleForTool(Tool.POLYGON).copy(seed = java.security.SecureRandom().nextLong()),
                points = points,
                pageWidthPt = currentSlot?.baseWidthPt ?: pageW,
                pageHeightPt = currentSlot?.baseHeightPt ?: pageH,
                createdAt = now,
                updatedAt = now,
            )
            listener?.onAnnotationAdded(annotation)
        }
        invalidate()
    }

    // ---------------------------------------------------------------------------------------
    // Drawing
    // ---------------------------------------------------------------------------------------

    override fun onDraw(canvas: Canvas) {
        val r = reader ?: return
        val layout = r.layoutOrNull ?: return
        val sx = r.contentScrollX
        val sy = r.contentScrollY

        // Text selection highlight rects (page coordinates).
        val selection = textSelection
        if (selection != null && textSelectionRects.isNotEmpty()) {
            val slot = layout.slots.firstOrNull { it.pageIndex == selection.pageIndex }
            if (slot != null) {
                for (rect in textSelectionRects) drawPageRect(canvas, slot, rect, sx, sy, textSelectionPaint)
            }
        }

        // Annotations + previews, drawn in content coordinates.
        val save = canvas.save()
        canvas.translate(-sx, -sy)
        val visible = dev.pumpkinlabs.pulp.core.common.reader.ReaderLayoutEngine.visiblePages(layout, sx, sy, overscan = 48f * density)
        val viewport = PixelRect(sx, sy, width.toFloat(), height.toFloat())
        for (slot in visible) {
            val pageAnns = annotationsByPage[slot.pageIndex].orEmpty()
            val normal = if (hiddenIds.isEmpty()) pageAnns else pageAnns.filter { it.id !in hiddenIds }
            if (normal.isNotEmpty()) renderer.drawForView(canvas, slot, normal, viewport)
            if (previewOverrides.isNotEmpty()) {
                val overrides = previewOverrides.values.filter { it.pageIndex == slot.pageIndex }
                if (overrides.isNotEmpty()) renderer.drawForView(canvas, slot, overrides, viewport, fastPreview = true)
            }
            activeStroke?.takeIf { it.pageIndex == slot.pageIndex }?.let { preview ->
                if (gesture == Gesture.STROKE) {
                    drawLiveStroke(canvas, slot, preview)
                } else {
                    renderer.drawForView(canvas, slot, listOf(preview), viewport, fastPreview = true)
                }
            }
        }
        canvas.restoreToCount(save)

        // Polygon preview
        val polySlot = polygonSlot()
        if (polygonActive && polySlot != null && polygonPoints.isNotEmpty()) {
            val path = Path()
            val pts = polygonPoints.map { viewPoint(polySlot, it.x, it.y) }
            path.moveTo(pts[0].first, pts[0].second)
            for (i in 1 until pts.size) path.lineTo(pts[i].first, pts[i].second)
            canvas.drawPath(path, polygonPaint)
            for (p in pts) {
                canvas.drawCircle(p.first, p.second, 4f * density, handleFillPaint)
                canvas.drawCircle(p.first, p.second, 4f * density, handleStrokePaint)
            }
        }

        // Selection frames and handles
        if (mode == AnnotationMode.SELECTION || mode == AnnotationMode.EDIT) {
            val selectedVisible = selectedIds.mapNotNull { annotationById[it] }
            for (a in selectedVisible) {
                val slot = layout.slots.firstOrNull { it.pageIndex == a.pageIndex } ?: continue
                val rendered = previewOverrides[a.id] ?: a
                if (hiddenIds.contains(a.id) && previewOverrides[a.id] == null) continue
                drawSelection(canvas, rendered, slot, sx, sy, single = selectedIds.size == 1)
            }
        }

        // Lasso
        if (gesture == Gesture.LASSO && lassoPoints.size > 1) {
            val path = Path()
            path.moveTo(lassoPoints[0].first, lassoPoints[0].second)
            for (i in 1 until lassoPoints.size) path.lineTo(lassoPoints[i].first, lassoPoints[i].second)
            if (lassoPoints.size >= 3) {
                path.close()
                canvas.drawPath(path, lassoFillPaint)
            }
            canvas.drawPath(path, lassoPaint)
        }

        // Text drag feedback
        val dragStart = textDragStartPage
        val dragSlot = textDragSlot
        val dragNow = textDragCurrentView
        if (gesture == Gesture.TEXT_SELECT && dragStart != null && dragSlot != null && dragNow != null) {
            val s = viewPoint(dragSlot, dragStart.first, dragStart.second)
            val top = min(s.second, dragNow.second)
            val bottom = max(s.second, dragNow.second)
            val left = min(s.first, dragNow.first)
            val right = max(s.first, dragNow.first)
            canvas.drawRect(left, top, max(right, left + 2f * density), max(bottom, top + 18f * density), textSelectionPaint)
        }

        // Eraser cursor
        lastEraseCursor?.let { (x, y, radius) ->
            canvas.drawCircle(x, y, radius, eraserCursorPaint)
        }

        // Laser pointer
        if (laserPoints.size > 1) {
            val path = Path()
            path.moveTo(laserPoints[0].first, laserPoints[0].second)
            for (i in 1 until laserPoints.size) path.lineTo(laserPoints[i].first, laserPoints[i].second)
            canvas.drawPath(path, laserGlowPaint)
            canvas.drawPath(path, laserCorePaint)
        } else if (laserPoints.size == 1) {
            val (x, y) = laserPoints[0]
            canvas.drawCircle(x, y, 12f * density, laserGlowDotPaint)
            canvas.drawCircle(x, y, 4f * density, laserCoreDotPaint)
        }
    }

    private fun selectedOnPageCount(layout: dev.pumpkinlabs.pulp.core.common.reader.ReaderLayout): Int {
        // Number of selected annotations on the page of the first selected annotation.
        val first = selectedIds.firstOrNull() ?: return 0
        val ann = annotationsByPage.values.asSequence().flatten().firstOrNull { it.id == first } ?: return 0
        return annotationsByPage[ann.pageIndex].orEmpty().count { it.id in selectedIds }
    }

    private fun drawPageRect(canvas: Canvas, slot: PageSlot, box: PageBox, sx: Float, sy: Float, paint: Paint) {
        val a = PageCoordinateMapper.pageToView(slot, box.left, box.top)
        val b = PageCoordinateMapper.pageToView(slot, box.right, box.top)
        val c = PageCoordinateMapper.pageToView(slot, box.right, box.bottom)
        val d = PageCoordinateMapper.pageToView(slot, box.left, box.bottom)
        val path = Path().apply {
            moveTo(a.x - sx, a.y - sy); lineTo(b.x - sx, b.y - sy); lineTo(c.x - sx, c.y - sy); lineTo(d.x - sx, d.y - sy); close()
        }
        canvas.drawPath(path, paint)
    }

    private fun drawSelection(canvas: Canvas, a: Annotation, slot: PageSlot, sx: Float, sy: Float, single: Boolean) {
        val vb = AnnotationGeometry.visualBounds(a)
        val corners = listOf(
            viewPoint(slot, vb.left, vb.top),
            viewPoint(slot, vb.right, vb.top),
            viewPoint(slot, vb.right, vb.bottom),
            viewPoint(slot, vb.left, vb.bottom),
        )
        val path = Path().apply {
            moveTo(corners[0].first, corners[0].second)
            for (i in 1..3) lineTo(corners[i].first, corners[i].second)
            close()
        }
        canvas.drawPath(path, selectionFramePaint)
        if (!single || a.locked) return
        val half = 5f * density
        // Draw only handles that are actually interactive: bottom-right resize (unrotated) and
        // the rotation handle above the top edge.
        if (a.rotationDeg.mod(360f) == 0f) {
            val br = corners[2]
            canvas.drawRect(br.first - half, br.second - half, br.first + half, br.second + half, handleFillPaint)
            canvas.drawRect(br.first - half, br.second - half, br.first + half, br.second + half, handleStrokePaint)
        }
        val center = viewPoint(slot, vb.centerX, vb.centerY)
        val topMid = ((corners[0].first + corners[1].first) / 2f) to ((corners[0].second + corners[1].second) / 2f)
        val vx = topMid.first - center.first
        val vy = topMid.second - center.second
        val len = hypot(vx, vy).coerceAtLeast(0.001f)
        val rotate = (topMid.first + vx / len * 30f * density) to (topMid.second + vy / len * 30f * density)
        canvas.drawLine(topMid.first, topMid.second, rotate.first, rotate.second, handleStrokePaint)
        canvas.drawCircle(rotate.first, rotate.second, 7f * density, handleFillPaint)
        canvas.drawCircle(rotate.first, rotate.second, 7f * density, handleStrokePaint)
    }

    companion object {
        private const val PREVIEW_ID = "__pulp_preview__"
        private const val PALM_WINDOW_MS = 2200L
    }
}
