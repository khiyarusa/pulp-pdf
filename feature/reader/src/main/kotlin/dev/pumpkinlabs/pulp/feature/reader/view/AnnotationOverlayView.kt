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
    private var textBoxStart: Pair<Float, Float>? = null
    private var lastPreviewSnapshotAt: Long = 0L
    private var lastErasePoint: Pair<Float, Float>? = null

    private var previewOverrides: LinkedHashMap<String, Annotation> = LinkedHashMap()
    private var hiddenIds: Set<String> = emptySet()
    private var gestureOriginals: List<Annotation> = emptyList()
    private var resizeOriginal: Annotation? = null
    private var rotateLastAngle: Float = 0f

    private var lassoPoints = ArrayList<Pair<Float, Float>>()
    private var lassoStart: Pair<Float, Float>? = null

    private var textDragSlot: PageSlot? = null
    private var textDragStartPage: Pair<Float, Float>? = null
    private var textDragCurrentView: Pair<Float, Float>? = null
    private var textSelection: TextSelection? = null
    private var textSelectionRects: List<PageBox> = emptyList()

    private var polygonActive: Boolean = false
    private var polygonSlot: PageSlot? = null
    private var polygonPageW: Float = 595f
    private var polygonPageH: Float = 842f
    private var polygonPoints = ArrayList<StrokePoint>()
    private var lastPolygonTapAt: Long = 0L
    private var lastPolygonTapView: Pair<Float, Float>? = null

    private var laserPoints = ArrayList<Pair<Float, Float>>()
    private var lastEraseCursor: Pair<Float, Float>? = null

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
        annotationsByPage = if (list.isEmpty()) emptyMap() else list.groupBy { it.pageIndex }
        invalidate()
    }

    fun setSelection(ids: Set<String>) {
        if (selectedIds != ids) {
            selectedIds = ids
            invalidate()
        }
    }

    fun setMode(newMode: AnnotationMode, newTool: Tool?, newStyle: AnnotationStyle, newTextSelectEnabled: Boolean) {
        val changed = mode != newMode || tool != newTool
        if (newMode != AnnotationMode.DRAWING && polygonActive) finishPolygon(commit = false)
        if (changed) cancelGesture()
        mode = newMode
        tool = newTool
        style = newStyle
        textSelectEnabled = newTextSelectEnabled
        if (mode != AnnotationMode.READING && !textSelectEnabled) {
            // keep any existing text selection objects until ViewModel clears them
        }
        invalidate()
    }

    fun updateStyle(newStyle: AnnotationStyle) {
        style = newStyle
    }

    fun setInputOptions(stylusOnlyDrawing: Boolean, palmRejectionEnabled: Boolean) {
        stylusOnly = stylusOnlyDrawing
        palmRejection = palmRejectionEnabled
    }

    fun setTextSelection(selection: TextSelection?) {
        textSelection = selection
        textSelectionRects = selection?.rects?.mapNotNull { r ->
            if (r.size == 4) PageBox(r[0], r[1], r[2], r[3]) else null
        }?.filter { it.width > 0.1f && it.height > 0.1f } ?: emptyList()
        invalidate()
    }

    fun cancelActiveGesture() = cancelGesture()

    fun clearTransientState() {
        activeStroke = null
        previewOverrides.clear()
        hiddenIds = emptySet()
        lassoPoints.clear()
        lassoStart = null
        lastEraseCursor = null
        laserPoints.clear()
        if (polygonActive) finishPolygon(commit = false)
        textDragSlot = null
        textSelection = null
        textSelectionRects = emptyList()
        listener?.onActiveStrokeChanged(null)
        invalidate()
    }

    override fun onDetachedFromWindow() {
        removeCallbacks(laserClearRunnable)
        renderer.clear()
        super.onDetachedFromWindow()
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

    private fun pagePoint(slot: PageSlot, viewX: Float, viewY: Float): Pair<Float, Float> {
        val (cx, cy) = toContent(viewX, viewY)
        val p = PageCoordinateMapper.viewToPage(slot, cx, cy)
        return p.x.coerceIn(0f, slot.baseWidthPt) to p.y.coerceIn(0f, slot.baseHeightPt)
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
        if (r.layoutOrNull == null) return false
        return when (mode) {
            AnnotationMode.PRESENTATION -> {
                handleLaser(event)
                true
            }
            AnnotationMode.READING -> {
                if (!textSelectEnabled) return false
                handleTextSelect(event)
            }
            AnnotationMode.DRAWING, AnnotationMode.SELECTION, AnnotationMode.EDIT -> handleActiveMode(event)
        }
    }

    private fun handleLaser(event: MotionEvent): Boolean {
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                removeCallbacks(laserClearRunnable)
                laserPoints.clear()
                if (reader?.slotAtView(event.x, event.y) != null) laserPoints.add(event.x to event.y)
                listener?.onInteractionStarted()
                invalidate()
            }
            MotionEvent.ACTION_MOVE -> {
                removeCallbacks(laserClearRunnable)
                val slot = reader?.slotAtView(event.x, event.y)
                if (slot != null) {
                    laserPoints.add(event.x to event.y)
                    if (laserPoints.size > 400) laserPoints.removeAt(0)
                    invalidate()
                }
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                postDelayed(laserClearRunnable, 650)
            }
        }
        return true
    }

    private fun handleTextSelect(event: MotionEvent): Boolean {
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                val slot = slotAt(event.x, event.y) ?: return false
                textDragSlot = slot
                textDragStartPage = pagePoint(slot, event.x, event.y)
                textDragCurrentView = event.x to event.y
                gesture = Gesture.TEXT_SELECT
                invalidate()
                return true
            }
            MotionEvent.ACTION_MOVE -> {
                if (gesture != Gesture.TEXT_SELECT) return true
                textDragCurrentView = event.x to event.y
                invalidate()
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                if (gesture == Gesture.TEXT_SELECT) {
                    val slot = textDragSlot
                    val start = textDragStartPage
                    if (event.actionMasked == MotionEvent.ACTION_UP && slot != null && start != null) {
                        val end = pagePoint(slot, event.x, event.y)
                        listener?.onTextRangeRequested(slot.pageIndex, start.first, start.second, end.first, end.second)
                    }
                    textDragSlot = null
                    textDragStartPage = null
                    textDragCurrentView = null
                    gesture = Gesture.NONE
                    invalidate()
                }
            }
            else -> Unit
        }
        return true
    }

    private fun handleActiveMode(event: MotionEvent): Boolean {
        val action = event.actionMasked
        if (action == MotionEvent.ACTION_DOWN) {
            val pointerType = event.getToolType(0)
            val now = SystemClock.uptimeMillis()
            if (pointerType == MotionEvent.TOOL_TYPE_STYLUS || pointerType == MotionEvent.TOOL_TYPE_ERASER) {
                lastStylusTime = now
            } else if (pointerType == MotionEvent.TOOL_TYPE_FINGER && gesture == Gesture.NONE) {
                if (stylusOnly && !(mode == AnnotationMode.DRAWING && tool?.isEraser == true)) return false
                if (palmRejection && now - lastStylusTime < PALM_WINDOW_MS) return false
            }
            // Polygon building consumes taps only.
            if (polygonActive) {
                handlePolygonTap(event.x, event.y)
                return true
            }
        }

        if (gesture == Gesture.NONE && action != MotionEvent.ACTION_DOWN) return true
        if (gesture == Gesture.LASER) {
            handleLaser(event)
            return true
        }

        when (action) {
            MotionEvent.ACTION_DOWN -> {
                activePointerId = event.getPointerId(0)
                downViewX = event.x
                downViewY = event.y
                listener?.onInteractionStarted()
                return if (mode == AnnotationMode.DRAWING) startDrawingGesture(event, event.getToolType(0))
                else startSelectionGesture(event)
            }
            MotionEvent.ACTION_POINTER_DOWN -> {
                // Extra fingers/palms are ignored while an annotation gesture is active.
                return true
            }
            MotionEvent.ACTION_MOVE -> {
                val index = event.findPointerIndex(activePointerId)
                if (index < 0) return true
                val x = event.getX(index)
                val y = event.getY(index)
                val pressure = event.getPressure(index).coerceIn(0f, 1f)
                val tilt = runCatching { (event.getAxisValue(MotionEvent.AXIS_TILT, index) / (Math.PI.toFloat() / 2f)).coerceIn(-1f, 1f) }.getOrDefault(0f)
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
                return true
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                val index = event.findPointerIndex(activePointerId)
                val cancelled = action == MotionEvent.ACTION_CANCEL
                if (index >= 0 && gesture == Gesture.STROKE && !cancelled) {
                    moveStroke(event, index, event.getX(index), event.getY(index), event.getPressure(index).coerceIn(0f, 1f), 0f)
                }
                if (gesture == Gesture.TEXT_SELECT) {
                    val slot = textDragSlot
                    val start = textDragStartPage
                    if (!cancelled && slot != null && start != null && index >= 0) {
                        val end = pagePoint(slot, event.getX(index), event.getY(index))
                        listener?.onTextRangeRequested(slot.pageIndex, start.first, start.second, end.first, end.second)
                    }
                    textDragSlot = null
                    textDragStartPage = null
                    textDragCurrentView = null
                    gesture = Gesture.NONE
                    activePointerId = -1
                    invalidate()
                    return true
                }
                finishGesture(cancelled)
                activePointerId = -1
                return true
            }
            else -> return true
        }
    }

    // ---------------------------------------------------------------------------------------
    // Drawing gestures
    // ---------------------------------------------------------------------------------------

    private fun startDrawingGesture(event: MotionEvent, pointerType: Int): Boolean {
        val x = event.x
        val y = event.y
        // Stylus eraser button temporarily erases strokes.
        if (pointerType == MotionEvent.TOOL_TYPE_ERASER) {
            val slot = slotAt(x, y) ?: return false
            gesture = Gesture.STYLUS_ERASE
            gestureSlot = slot
            gesturePageW = slot.baseWidthPt
            gesturePageH = slot.baseHeightPt
            lastErasePoint = null
            moveErase(x, y)
            return true
        }
        val currentTool = tool ?: return false
        if (currentTool == Tool.LASER_POINTER) {
            gesture = Gesture.LASER
            handleLaser(event)
            return true
        }
        if (currentTool == Tool.HIGHLIGHTER_TEXT) {
            val slot = slotAt(x, y) ?: return false
            textDragSlot = slot
            textDragStartPage = pagePoint(slot, x, y)
            textDragCurrentView = x to y
            gesture = Gesture.TEXT_SELECT
            invalidate()
            return true
        }
        val slot = slotAt(x, y) ?: return false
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
                return true
            }
            currentTool == Tool.POLYGON -> {
                polygonActive = true
                polygonSlot = slot
                polygonPageW = slot.baseWidthPt
                polygonPageH = slot.baseHeightPt
                polygonPoints.clear()
                polygonPoints.add(StrokePoint(pp.first, pp.second))
                lastPolygonTapAt = event.eventTime
                lastPolygonTapView = x to y
                gesture = Gesture.NONE
                listener?.onPolygonActiveChanged(true)
                invalidate()
                return true
            }
            currentTool.isDrawingStroke -> {
                gesture = Gesture.STROKE
                currentPoints = ArrayList()
                val p = StrokePoint(pp.first, pp.second, pressureFor(event, 0), tiltFor(event, 0), 0L)
                currentPoints.add(p)
                val type = if (currentTool == Tool.HIGHLIGHTER_FREEFORM) AnnotationType.HIGHLIGHT_FREEFORM else if (currentTool == Tool.SPRAY) AnnotationType.SPRAY else AnnotationType.INK
                activeStroke = buildStrokeAnnotation(type, currentPoints, slot)
                notifyPreviewSnapshot(force = true)
                invalidate()
                return true
            }
            currentTool.isShape -> {
                gesture = Gesture.SHAPE
                val type = AnnotationPresets.typeFor(currentTool) ?: return false
                activeShapeType = type
                activeShapeStyle = styleForTool(currentTool)
                shapeOriginalPoints = listOf(StrokePoint(pp.first, pp.second), StrokePoint(pp.first, pp.second))
                activeStroke = buildShapeAnnotation(type, pp.first, pp.first, slot, activeShapeStyle)
                notifyPreviewSnapshot(force = true)
                invalidate()
                return true
            }
            currentTool == Tool.STICKY_NOTE -> {
                val hit = annotationsOn(slot.pageIndex).lastOrNull { it.type == AnnotationType.STICKY_NOTE && AnnotationGeometry.hitTest(it, pp.first, pp.second, 8f / slot.scale) }
                listener?.onStickyNoteRequested(hit, slot.pageIndex, pp.first, pp.second, slot.baseWidthPt, slot.baseHeightPt)
                gesture = Gesture.NONE
                return true
            }
            currentTool == Tool.TEXT_BOX -> {
                val hit = annotationsOn(slot.pageIndex).lastOrNull { it.type == AnnotationType.TEXT_BOX && !it.locked && AnnotationGeometry.hitTest(it, pp.first, pp.second, 8f / slot.scale) }
                if (hit != null) {
                    listener?.onTextBoxRequested(hit, hit.bounds, slot.pageIndex, slot.baseWidthPt, slot.baseHeightPt)
                    gesture = Gesture.NONE
                    return true
                }
                gesture = Gesture.TEXT_BOX
                textBoxStart = pp
                activeStroke = buildBoxPreview(AnnotationType.TEXT_BOX, pp.first, pp.first, slot, style.copy(fontSizePt = style.fontSizePt.coerceAtLeast(11f)))
                invalidate()
                return true
            }
            currentTool == Tool.STAMP -> {
                listener?.onStampRequested(slot.pageIndex, pp.first, pp.second, slot.baseWidthPt, slot.baseHeightPt)
                gesture = Gesture.NONE
                return true
            }
            else -> return false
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
        val type = if (t == Tool.HIGHLIGHTER_FREEFORM) AnnotationType.HIGHLIGHT_FREEFORM else if (t == Tool.SPRAY) AnnotationType.SPRAY else AnnotationType.INK
        val preview = buildStrokeAnnotation(type, currentPoints, slot)
        activeStroke = preview
        notifyPreviewSnapshot(force = false)
        invalidate()
    }

    private fun appendStrokePoint(slot: PageSlot, viewX: Float, viewY: Float, pressure: Float, tilt: Float) {
        val pp = pagePoint(slot, viewX, viewY)
        val last = currentPoints.lastOrNull()
        val minDist = 0.35f
        if (last != null && hypot(pp.first - last.x, pp.second - last.y) < minDist) return
        currentPoints.add(StrokePoint(pp.first, pp.second, pressure, tilt, SystemClock.uptimeMillis()))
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
        val pp = pagePoint(slot, x, y)
        lastEraseCursor = x to y
        val last = lastErasePoint
        val minStep = 2.5f
        if (last != null && hypot(pp.first - last.first, pp.second - last.second) < minStep) return
        lastErasePoint = pp
        val pixel = gesture == Gesture.ERASE && tool == Tool.ERASER_PIXEL
        val radiusDp = when {
            gesture == Gesture.STYLUS_ERASE -> 10f
            pixel -> 7f
            else -> 12f
        }
        val radiusPt = radiusDp * density / slot.scale
        listener?.onEraseAt(slot.pageIndex, pp.first, pp.second, radiusPt, pixel)
        invalidate()
    }

    private fun moveLasso(x: Float, y: Float) {
        lassoPoints.add(x to y)
        invalidate()
    }

    // ---------------------------------------------------------------------------------------
    // Selection gestures
    // ---------------------------------------------------------------------------------------

    private fun startSelectionGesture(event: MotionEvent): Boolean {
        val slot = slotAt(event.x, event.y) ?: run {
            // Tapping outside pages clears the selection.
            if (selectedIds.isNotEmpty()) listener?.onSelectionChanged(emptySet())
            return false
        }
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
                val b = single.bounds
                val center = viewPoint(slot, b.centerX, b.centerY)
                rotateLastAngle = atan2((event.y - center.second).toDouble(), (event.x - center.first).toDouble()).toFloat()
                beginOverrides(listOf(single))
                return true
            }
            if (handle == Handle.RESIZE) {
                gesture = Gesture.RESIZE
                resizeOriginal = single
                beginOverrides(listOf(single))
                return true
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
            return true
        }
        // 3. Lasso / empty tap.
        gesture = Gesture.LASSO
        lassoStart = event.x to event.y
        lassoPoints = ArrayList()
        lassoPoints.add(event.x to event.y)
        return true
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
        gestureOriginals.forEach { original ->
            previewOverrides[original.id] = AnnotationGeometry.translate(original, dx, dy)
        }
        invalidate()
    }

    private fun resizeSelection(x: Float, y: Float) {
        val slot = gestureSlot ?: return
        val original = resizeOriginal ?: return
        val pp = pagePoint(slot, x, y)
        val old = original.bounds
        // Resize from bottom-right; keep top-left fixed (rotation is disabled for resize handles).
        val proposed = PageBox(old.left, old.top, pp.first.coerceAtLeast(old.left + 4f), pp.second.coerceAtLeast(old.top + 4f))
        previewOverrides[original.id] = AnnotationGeometry.resize(original, old, proposed)
        invalidate()
    }

    private fun rotateSelection(x: Float, y: Float) {
        val slot = gestureSlot ?: return
        val original = resizeOriginal ?: return
        val b = original.bounds
        val center = viewPoint(slot, b.centerX, b.centerY)
        val angle = atan2((y - center.second).toDouble(), (x - center.first).toDouble()).toFloat()
        var delta = Math.toDegrees((angle - rotateLastAngle).toDouble()).toFloat()
        if (delta > 180f) delta -= 360f
        if (delta < -180f) delta += 360f
        rotateLastAngle = angle
        val current = previewOverrides[original.id] ?: original
        previewOverrides[original.id] = AnnotationGeometry.rotate(current, delta)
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
                if (!cancelled) {
                    val slot = textDragSlot
                    val start = textDragStartPage
                    if (slot != null && start != null) {
                        listener?.onTextRangeRequested(slot.pageIndex, start.first, start.second, start.second, start.second)
                    }
                }
                textDragSlot = null
                textDragStartPage = null
                textDragCurrentView = null
            }
            Gesture.LASER -> postDelayed(laserClearRunnable, 650)
            Gesture.NONE -> Unit
        }
        gesture = Gesture.NONE
        activePointerId = -1
        previewOverrides = LinkedHashMap()
        hiddenIds = emptySet()
        gestureOriginals = emptyList()
        resizeOriginal = null
        gestureSlot = null
        downPagePoint = null
        activeShapeType = null
        if (finished != Gesture.STROKE && finished != Gesture.SHAPE && finished != Gesture.TEXT_BOX) {
            // Ensure no stale preview survives an unexpected cancellation.
            activeStroke = null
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
        if (!force && now - lastPreviewSnapshotAt < 180L) return
        lastPreviewSnapshotAt = now
        val preview = activeStroke ?: return
        // Hand the ViewModel an immutable snapshot for crash-recovery drafts.
        listener?.onActiveStrokeChanged(preview.copy(points = preview.points.toList()))
    }

    private fun cancelGesture() {
        if (gesture == Gesture.LASER) return
        val had = gesture != Gesture.NONE || activeStroke != null || previewOverrides.isNotEmpty()
        gesture = Gesture.NONE
        activePointerId = -1
        activeStroke = null
        currentPoints = ArrayList()
        previewOverrides = LinkedHashMap()
        hiddenIds = emptySet()
        gestureOriginals = emptyList()
        resizeOriginal = null
        lassoPoints.clear()
        lassoStart = null
        lastEraseCursor = null
        lastErasePoint = null
        textDragSlot = null
        textDragStartPage = null
        textDragCurrentView = null
        if (had) {
            listener?.onActiveStrokeChanged(null)
            invalidate()
        }
    }

    // ---------------------------------------------------------------------------------------
    // Polygon tool
    // ---------------------------------------------------------------------------------------

    private fun handlePolygonTap(x: Float, y: Float) {
        val slot = polygonSlot ?: return
        val pp = pagePoint(slot, x, y)
        val now = SystemClock.uptimeMillis()
        val first = polygonPoints.firstOrNull()
        val lastView = lastPolygonTapView
        val isDoubleTap = lastView != null && now - lastPolygonTapAt < 330L && hypot(x - lastView.first, y - lastView.second) < 24f * density
        if (isDoubleTap) {
            // Remove the duplicate point added by the second tap of the double-tap.
            if (polygonPoints.size > 0) polygonPoints.removeAt(polygonPoints.size - 1)
            finishPolygon(commit = polygonPoints.size >= 3)
            return
        }
        if (first != null && polygonPoints.size >= 3) {
            val firstView = viewPoint(slot, first.x, first.y)
            if (hypot(x - firstView.first, y - firstView.second) < 18f * density) {
                finishPolygon(commit = true)
                return
            }
        }
        polygonPoints.add(StrokePoint(pp.first, pp.second))
        lastPolygonTapAt = now
        lastPolygonTapView = x to y
        invalidate()
    }

    private fun finishPolygon(commit: Boolean) {
        val slot = polygonSlot
        val points = polygonPoints.toList()
        polygonActive = false
        polygonSlot = null
        polygonPoints = ArrayList()
        lastPolygonTapView = null
        listener?.onPolygonActiveChanged(false)
        if (commit && slot != null && points.size >= 3) {
            val now = System.currentTimeMillis()
            val annotation = Annotation(
                id = UUID.randomUUID().toString(),
                documentId = documentId,
                pageIndex = slot.pageIndex,
                type = AnnotationType.INK,
                style = styleForTool(Tool.POLYGON).copy(seed = java.security.SecureRandom().nextLong()),
                points = points,
                pageWidthPt = slot.baseWidthPt,
                pageHeightPt = slot.baseHeightPt,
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
            val overrides = previewOverrides.values.filter { it.pageIndex == slot.pageIndex }
            if (overrides.isNotEmpty()) renderer.drawForView(canvas, slot, overrides, viewport)
            activeStroke?.takeIf { it.pageIndex == slot.pageIndex }?.let { preview ->
                renderer.drawForView(canvas, slot, listOf(preview), viewport)
            }
        }
        canvas.restoreToCount(save)

        // Polygon preview
        val polySlot = polygonSlot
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
            val selectedVisible = selectedIds.mapNotNull { id -> annotationsByPage.values.asSequence().flatten().firstOrNull { it.id == id } }
            for (a in selectedVisible) {
                val slot = layout.slots.firstOrNull { it.pageIndex == a.pageIndex } ?: continue
                val rendered = previewOverrides[a.id] ?: a
                if (hiddenIds.contains(a.id) && previewOverrides[a.id] == null) continue
                drawSelection(canvas, rendered, slot, sx, sy, single = selectedIds.size == 1 && selectedOnPageCount(layout) == 1)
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
        lastEraseCursor?.let { (x, y) ->
            val radius = (if (tool == Tool.ERASER_PIXEL) 7f else 12f) * density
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
            canvas.drawCircle(x, y, 12f * density, laserGlowPaint)
            canvas.drawCircle(x, y, 4f * density, laserCorePaint)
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
        for ((cx, cy) in corners) {
            canvas.drawRect(cx - half, cy - half, cx + half, cy + half, handleFillPaint)
            canvas.drawRect(cx - half, cy - half, cx + half, cy + half, handleStrokePaint)
        }
        val b = a.bounds
        val center = viewPoint(slot, b.centerX, b.centerY)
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
