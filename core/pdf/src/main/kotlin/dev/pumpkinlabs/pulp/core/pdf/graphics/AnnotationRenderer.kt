package dev.pumpkinlabs.pulp.core.pdf.graphics

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Typeface
import android.text.Layout
import android.text.StaticLayout
import android.text.TextPaint
import dev.pumpkinlabs.pulp.core.common.model.Annotation
import dev.pumpkinlabs.pulp.core.common.model.AnnotationStyle
import dev.pumpkinlabs.pulp.core.common.model.AnnotationType
import dev.pumpkinlabs.pulp.core.common.model.BrushKind
import dev.pumpkinlabs.pulp.core.common.model.BrushTexture
import dev.pumpkinlabs.pulp.core.common.model.PageBox
import dev.pumpkinlabs.pulp.core.common.model.StrokePoint
import dev.pumpkinlabs.pulp.core.common.reader.PageSlot
import dev.pumpkinlabs.pulp.core.common.reader.PixelRect
import java.util.Random
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sin

/**
 * Canvas renderer shared by the live reader overlay, the editor preview, PDF flattening and
 * rasterized exports. It draws in annotation page space (PDF points, base orientation); callers
 * apply DPI scaling and viewer rotation.
 */
class AnnotationCanvasRenderer(
    private val maxImageCacheBytes: Int = 8 * 1024 * 1024,
) {
    private data class CachedImage(val key: Int, val bitmap: Bitmap)

    private val imageCache = object : LinkedHashMap<String, CachedImage>(8, 0.75f, true) {}
    private var imageCacheBytes = 0

    private class StrokeGeometry(
        val pointsRef: List<StrokePoint>,
        val pointCount: Int,
        val smoothed: List<StrokePoint>,
    ) {
        var path: Path? = null
    }

    /**
     * Committed annotations keep the same immutable points list across frames. Cache their
     * smoothed points and Path so scrolling/zooming does not re-allocate or re-smooth long strokes
     * on every draw. Preview/active strokes use a new list (or the preview id) and bypass reuse.
     */
    private val strokeGeometryCache = object : LinkedHashMap<String, StrokeGeometry>(32, 0.75f, true) {}

    private val strokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
    }
    private val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
        typeface = Typeface.create("sans-serif", Typeface.NORMAL)
    }

    /** Renders annotations into a view-space canvas, applying the slot's zoom, rotation and position. */
    fun drawForView(canvas: Canvas, slot: PageSlot, annotations: List<Annotation>, clip: PixelRect? = null) {
        if (annotations.isEmpty()) return
        val save = canvas.save()
        if (clip != null) canvas.clipRect(clip.left, clip.top, clip.right, clip.bottom)
        canvas.translate(slot.rect.centerX, slot.rect.centerY)
        canvas.rotate(slot.rotationSteps * 90f)
        canvas.translate(-slot.baseWidthPx / 2f, -slot.baseHeightPx / 2f)
        canvas.scale(slot.scale, slot.scale)
        drawAnnotations(canvas, annotations)
        canvas.restoreToCount(save)
    }

    /** Draws annotations with the canvas currently mapped to page points (1 unit = 1 PDF point). */
    fun drawAnnotations(canvas: Canvas, annotations: List<Annotation>) {
        val ordered = if (isDrawOrdered(annotations)) annotations else annotations.sortedWith(DRAW_ORDER)
        for (annotation in ordered) {
            try {
                drawAnnotation(canvas, annotation)
            } catch (_: RuntimeException) {
                // A single malformed annotation must never prevent the rest of the page from drawing.
            }
        }
    }

    private fun isDrawOrdered(annotations: List<Annotation>): Boolean {
        for (i in 1 until annotations.size) {
            val previous = annotations[i - 1]
            val current = annotations[i]
            if (previous.zIndex > current.zIndex) return false
            if (previous.zIndex == current.zIndex && previous.createdAt > current.createdAt) return false
        }
        return true
    }

    private fun geometryFor(id: String, points: List<StrokePoint>, smoothing: Float, closed: Boolean): StrokeGeometry {
        if (id == PREVIEW_ID || points.size < 3 || smoothing <= 0.01f) {
            return StrokeGeometry(points, points.size, smoothPoints(points, smoothing, closed))
        }
        val key = buildString(24) {
            append(id).append('|').append(closed).append('|').append((smoothing * 10000f).roundToInt())
        }
        val cached = strokeGeometryCache[key]
        if (cached != null && cached.pointsRef === points && cached.pointCount == points.size) {
            return cached
        }
        val geometry = StrokeGeometry(points, points.size, smoothPoints(points, smoothing, closed))
        strokeGeometryCache[key] = geometry
        if (strokeGeometryCache.size > MAX_CACHED_STROKES) {
            val iterator = strokeGeometryCache.entries.iterator()
            val target = (MAX_CACHED_STROKES * 3) / 4
            while (iterator.hasNext() && strokeGeometryCache.size > target) {
                iterator.next()
                iterator.remove()
            }
        }
        return geometry
    }

    private fun pathFor(geometry: StrokeGeometry): Path =
        geometry.path ?: buildSmoothPath(geometry.smoothed).also { geometry.path = it }

    fun renderPageBitmap(
        annotations: List<Annotation>,
        pageWidthPt: Float,
        pageHeightPt: Float,
        scale: Float,
        backgroundColorArgb: Int = Color.TRANSPARENT,
    ): Bitmap? {
        val width = (pageWidthPt * scale).roundToInt().coerceAtLeast(1)
        val height = (pageHeightPt * scale).roundToInt().coerceAtLeast(1)
        if (width.toLong() * height.toLong() > MAX_OVERLAY_PIXELS) return null
        return try {
            val bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
            if (backgroundColorArgb != Color.TRANSPARENT) bitmap.eraseColor(backgroundColorArgb)
            val canvas = Canvas(bitmap)
            canvas.scale(width / pageWidthPt, height / pageHeightPt)
            drawAnnotations(canvas, annotations)
            bitmap
        } catch (e: OutOfMemoryError) {
            null
        }
    }

    fun clear() {
        imageCache.values.forEach { it.bitmap.recycle() }
        imageCache.clear()
        imageCacheBytes = 0
        strokeGeometryCache.clear()
    }

    private fun drawAnnotation(canvas: Canvas, a: Annotation) {
        val save = canvas.save()
        if (a.rotationDeg != 0f) {
            val b = a.bounds
            canvas.rotate(a.rotationDeg, b.centerX, b.centerY)
        }
        when (a.type) {
            AnnotationType.INK -> drawInk(canvas, a)
            AnnotationType.HIGHLIGHT_FREEFORM -> drawHighlighter(canvas, a)
            AnnotationType.HIGHLIGHT_TEXT -> drawTextHighlight(canvas, a)
            AnnotationType.SPRAY -> drawSpray(canvas, a)
            AnnotationType.LINE -> drawLine(canvas, a, arrow = false)
            AnnotationType.ARROW -> drawLine(canvas, a, arrow = true)
            AnnotationType.RECTANGLE -> drawRect(canvas, a, rounded = false)
            AnnotationType.ROUNDED_RECTANGLE -> drawRect(canvas, a, rounded = true)
            AnnotationType.CIRCLE -> drawCircle(canvas, a)
            AnnotationType.ELLIPSE -> drawEllipse(canvas, a)
            AnnotationType.TRIANGLE -> drawTriangle(canvas, a)
            AnnotationType.STICKY_NOTE -> drawStickyNote(canvas, a)
            AnnotationType.TEXT_BOX -> drawTextBox(canvas, a)
            AnnotationType.STAMP -> drawStamp(canvas, a)
            AnnotationType.IMAGE, AnnotationType.SIGNATURE -> drawImage(canvas, a)
            AnnotationType.POLYGON -> Unit
        }
        canvas.restoreToCount(save)
    }

    private fun argb(style: AnnotationStyle): Int {
        val base = style.colorArgb.toInt()
        val baseAlpha = Color.alpha(base) / 255f
        val alpha = (baseAlpha * style.alpha.coerceIn(0f, 1f) * 255f).roundToInt().coerceIn(0, 255)
        return (base and 0x00FFFFFF) or (alpha shl 24)
    }

    private fun fillArgb(style: AnnotationStyle): Int {
        val fill = style.fillColorArgb ?: return Color.TRANSPARENT
        val base = fill.toInt()
        val alpha = (Color.alpha(base) / 255f * style.alpha.coerceIn(0f, 1f) * 255f).roundToInt().coerceIn(0, 255)
        return (base and 0x00FFFFFF) or (alpha shl 24)
    }

    private fun isClosedShape(a: Annotation): Boolean = a.style.brush == BrushKind.SHAPE && a.type == AnnotationType.INK

    private fun drawInk(canvas: Canvas, a: Annotation) {
        if (a.points.isEmpty()) return
        if (isClosedShape(a)) {
            drawClosedShape(canvas, a)
            return
        }
        val paint = Paint(strokePaint)
        val color = argb(a.style)
        paint.color = color
        paint.strokeWidth = a.style.widthPt.coerceAtLeast(0.2f)
        val brush = a.style.brush
        val geometry = geometryFor(a.id, a.points, a.style.smoothing, closed = false)
        val smoothed = geometry.smoothed
        when (brush) {
            BrushKind.PENCIL -> drawPencil(canvas, a, smoothed, paint)
            BrushKind.SPRAY -> drawSpray(canvas, a)
            BrushKind.BRUSH, BrushKind.INK_PEN, BrushKind.MARKER, BrushKind.HIGHLIGHTER -> {
                if (brush == BrushKind.BRUSH || (brush == BrushKind.INK_PEN)) {
                    drawPressureStroke(canvas, a, smoothed, paint)
                } else {
                    val path = pathFor(geometry)
                    if (brush == BrushKind.MARKER) {
                        paint.strokeCap = Paint.Cap.SQUARE
                        paint.strokeJoin = Paint.Join.ROUND
                    }
                    canvas.drawPath(path, paint)
                    if (brush == BrushKind.HIGHLIGHTER && smoothed.size > 2) {
                        // Two passes mimic the slight overlap of a chisel highlighter without darkening too much.
                        paint.alpha = (Color.alpha(color) * 0.65f).roundToInt()
                        paint.strokeWidth = a.style.widthPt * 0.82f
                        canvas.drawPath(path, paint)
                    }
                }
            }
            else -> {
                if (a.style.pressureEnabled && a.points.any { it.pressure != 0.5f }) {
                    drawPressureStroke(canvas, a, smoothed, paint)
                } else {
                    canvas.drawPath(pathFor(geometry), paint)
                }
            }
        }
    }

    private fun drawPressureStroke(canvas: Canvas, a: Annotation, points: List<StrokePoint>, paint: Paint) {
        if (points.size < 2) {
            if (points.size == 1) {
                paint.style = Paint.Style.FILL
                canvas.drawCircle(points[0].x, points[0].y, a.style.widthPt * 0.5f * pressureFactor(a, 0, points.size, points[0].pressure), paint)
            }
            return
        }
        val base = a.style.widthPt.coerceAtLeast(0.2f)
        val usePressure = a.style.pressureEnabled && points.any { it.pressure != 0.5f }
        for (i in 0 until points.size - 1) {
            val p0 = points[i]
            val p1 = points[i + 1]
            // Subdivide each segment into two so width changes look organic rather than stepped.
            val w0 = base * widthFactor(a, i, points.size, p0.pressure, usePressure)
            val w1 = base * widthFactor(a, i + 1, points.size, p1.pressure, usePressure)
            val wm = (w0 + w1) * 0.5f
            val mx = (p0.x + p1.x) * 0.5f
            val my = (p0.y + p1.y) * 0.5f
            paint.strokeWidth = w0
            canvas.drawLine(p0.x, p0.y, mx, my, paint)
            paint.strokeWidth = wm.coerceAtLeast(0.25f)
            canvas.drawLine(mx, my, p1.x, p1.y, paint)
        }
    }

    private fun widthFactor(a: Annotation, index: Int, count: Int, pressure: Float, usePressure: Boolean): Float {
        var factor = 1f
        if (usePressure) factor *= 0.32f + 0.68f * pressure.coerceIn(0f, 1f)
        if (a.style.taper && count > 4) {
            val edge = minOf(index, count - 1 - index)
            if (edge < 2) factor *= 0.55f + 0.225f * edge
        }
        return factor.coerceIn(0.2f, 1.2f)
    }

    private fun pressureFactor(a: Annotation, index: Int, count: Int, pressure: Float): Float =
        0.5f * widthFactor(a, index, count, pressure, a.style.pressureEnabled && pressure != 0.5f)

    private fun drawPencil(canvas: Canvas, a: Annotation, points: List<StrokePoint>, paint: Paint) {
        // Grainy double pass with deterministic jitter.
        val random = Random(a.style.seed xor 0x50454E43L)
        val jitter = max(0.25f, a.style.widthPt * 0.22f)
        val first = ArrayList<StrokePoint>(points.size)
        val second = ArrayList<StrokePoint>(points.size)
        for (p in points) {
            first.add(p.copy(x = p.x + (random.nextFloat() - 0.5f) * jitter, y = p.y + (random.nextFloat() - 0.5f) * jitter))
            second.add(p.copy(x = p.x + (random.nextFloat() - 0.5f) * jitter * 1.6f, y = p.y + (random.nextFloat() - 0.5f) * jitter * 1.6f))
        }
        paint.strokeWidth = a.style.widthPt
        paint.alpha = (Color.alpha(paint.color) * 0.72f).roundToInt()
        canvas.drawPath(buildSmoothPath(first), paint)
        paint.strokeWidth = max(0.35f, a.style.widthPt * 0.55f)
        paint.alpha = (Color.alpha(paint.color) * 0.55f).roundToInt()
        canvas.drawPath(buildSmoothPath(second), paint)
    }

    private fun drawHighlighter(canvas: Canvas, a: Annotation) {
        if (a.points.isEmpty()) return
        val paint = Paint(strokePaint)
        paint.color = argb(a.style)
        paint.strokeWidth = a.style.widthPt.coerceAtLeast(1f)
        paint.strokeCap = Paint.Cap.ROUND
        paint.strokeJoin = Paint.Join.ROUND
        val geometry = geometryFor(a.id, a.points, max(a.style.smoothing, 0.25f), closed = false)
        val path = pathFor(geometry)
        canvas.drawPath(path, paint)
        // Soft inner pass to give the marker a slightly translucent, layered edge.
        paint.color = (paint.color and 0x00FFFFFF) or ((Color.alpha(paint.color) * 0.55f).roundToInt() shl 24)
        paint.strokeWidth *= 0.7f
        canvas.drawPath(path, paint)
    }

    private fun drawTextHighlight(canvas: Canvas, a: Annotation) {
        val paint = Paint().apply {
            style = Paint.Style.FILL
            color = argb(a.style)
        }
        val radius = min(2.5f, a.style.fontSizePt * 0.14f)
        for (r in a.rects) {
            canvas.drawRoundRect(RectF(r.left, r.top, r.right, r.bottom), radius, radius, paint)
        }
    }

    private fun drawClosedShape(canvas: Canvas, a: Annotation) {
        if (a.points.size < 2) return
        val paint = Paint(strokePaint)
        paint.color = argb(a.style)
        paint.strokeWidth = a.style.widthPt.coerceAtLeast(0.2f)
        val fill = fillArgb(a.style)
        val path = Path()
        if (a.style.texture == BrushTexture.TEXTURED) {
            val pts = smoothPoints(a.points, max(a.style.smoothing, 0.4f), closed = true)
            if (pts.isNotEmpty()) {
                path.moveTo(pts[0].x, pts[0].y)
                var i = 1
                while (i + 1 < pts.size) {
                    val midX = (pts[i].x + pts[i + 1].x) / 2f
                    val midY = (pts[i].y + pts[i + 1].y) / 2f
                    path.quadTo(pts[i].x, pts[i].y, midX, midY)
                    i++
                }
                path.lineTo(pts.last().x, pts.last().y)
            }
        } else {
            path.moveTo(a.points[0].x, a.points[0].y)
            for (i in 1 until a.points.size) path.lineTo(a.points[i].x, a.points[i].y)
        }
        path.close()
        if (fill != Color.TRANSPARENT) {
            val fillPaint = Paint(fillPaint).apply { color = fill }
            canvas.drawPath(path, fillPaint)
        }
        canvas.drawPath(path, paint)
    }

    private fun drawSpray(canvas: Canvas, a: Annotation) {
        if (a.points.isEmpty()) return
        val random = Random(a.style.seed xor 0x53505241L)
        val radius = a.style.widthPt * 0.5f
        val paint = Paint(fillPaint)
        paint.color = argb(a.style)
        val dotsPerPoint = 9
        for (p in a.points) {
            for (i in 0 until dotsPerPoint) {
                val r = radius * kotlin.math.sqrt(random.nextFloat()) * 0.95f
                val angle = random.nextFloat() * (Math.PI * 2.0)
                val dotRadius = radius * (0.045f + random.nextFloat() * 0.085f)
                paint.alpha = (Color.alpha(paint.color) * (0.45f + random.nextFloat() * 0.55f)).roundToInt().coerceIn(1, 255)
                canvas.drawCircle((p.x + cos(angle) * r).toFloat(), (p.y + sin(angle) * r).toFloat(), dotRadius.coerceAtLeast(0.15f), paint)
            }
        }
    }

    private fun drawLine(canvas: Canvas, a: Annotation, arrow: Boolean) {
        if (a.points.size < 2) return
        val start = a.points.first()
        val end = a.points.last()
        val paint = Paint(strokePaint)
        paint.color = argb(a.style)
        paint.strokeWidth = a.style.widthPt.coerceAtLeast(0.2f)
        canvas.drawLine(start.x, start.y, end.x, end.y, paint)
        if (arrow) {
            val angle = atan2((end.y - start.y).toDouble(), (end.x - start.x).toDouble())
            val length = max(8f, a.style.widthPt * 3.6f)
            val spread = Math.toRadians(26.0)
            val x1 = end.x - (length * cos(angle - spread)).toFloat()
            val y1 = end.y - (length * sin(angle - spread)).toFloat()
            val x2 = end.x - (length * cos(angle + spread)).toFloat()
            val y2 = end.y - (length * sin(angle + spread)).toFloat()
            val head = Path().apply {
                moveTo(end.x, end.y)
                lineTo(x1, y1)
                lineTo(x2, y2)
                close()
            }
            val fill = Paint(fillPaint).apply { color = argb(a.style) }
            canvas.drawPath(head, fill)
        }
    }

    private fun drawRect(canvas: Canvas, a: Annotation, rounded: Boolean) {
        val b = a.bounds
        val paint = Paint(strokePaint).apply {
            color = argb(a.style)
            strokeWidth = a.style.widthPt.coerceAtLeast(0.2f)
        }
        val rect = RectF(b.left, b.top, b.right, b.bottom)
        val fill = fillArgb(a.style)
        if (fill != Color.TRANSPARENT) {
            val fp = Paint(fillPaint).apply { color = fill }
            if (rounded) canvas.drawRoundRect(rect, min(rect.width(), rect.height()) * 0.16f, min(rect.width(), rect.height()) * 0.16f, fp)
            else canvas.drawRect(rect, fp)
        }
        if (rounded) {
            val r = min(rect.width(), rect.height()) * 0.16f
            canvas.drawRoundRect(rect, r, r, paint)
        } else {
            canvas.drawRect(rect, paint)
        }
    }

    private fun drawCircle(canvas: Canvas, a: Annotation) {
        val b = a.bounds
        val paint = Paint(strokePaint).apply {
            color = argb(a.style)
            strokeWidth = a.style.widthPt.coerceAtLeast(0.2f)
        }
        val radius = min(b.width, b.height) * 0.5f
        val fill = fillArgb(a.style)
        if (fill != Color.TRANSPARENT) canvas.drawCircle(b.centerX, b.centerY, radius, Paint(fillPaint).apply { color = fill })
        canvas.drawCircle(b.centerX, b.centerY, radius, paint)
    }

    private fun drawEllipse(canvas: Canvas, a: Annotation) {
        val b = a.bounds
        val paint = Paint(strokePaint).apply {
            color = argb(a.style)
            strokeWidth = a.style.widthPt.coerceAtLeast(0.2f)
        }
        val rect = RectF(b.left, b.top, b.right, b.bottom)
        val fill = fillArgb(a.style)
        if (fill != Color.TRANSPARENT) canvas.drawOval(rect, Paint(fillPaint).apply { color = fill })
        canvas.drawOval(rect, paint)
    }

    private fun drawTriangle(canvas: Canvas, a: Annotation) {
        val b = a.bounds
        val path = Path().apply {
            moveTo(b.centerX, b.top)
            lineTo(b.right, b.bottom)
            lineTo(b.left, b.bottom)
            close()
        }
        val fill = fillArgb(a.style)
        if (fill != Color.TRANSPARENT) canvas.drawPath(path, Paint(fillPaint).apply { color = fill })
        val paint = Paint(strokePaint).apply {
            color = argb(a.style)
            strokeWidth = a.style.widthPt.coerceAtLeast(0.2f)
            strokeJoin = Paint.Join.MITER
        }
        canvas.drawPath(path, paint)
    }

    private fun drawStickyNote(canvas: Canvas, a: Annotation) {
        val b = a.bounds
        val rect = RectF(b.left, b.top, b.right, b.bottom)
        val base = a.style.colorArgb.toInt()
        val fill = (base and 0x00FFFFFF) or ((a.style.alpha.coerceIn(0.2f, 1f) * 255f).roundToInt() shl 24)
        val shadow = Paint(fillPaint).apply { color = 0x22000000; setShadowLayer(3f, 1f, 2f, 0x55000000) }
        canvas.drawRect(rect, shadow)
        canvas.drawRect(rect, Paint(fillPaint).apply { color = fill })
        // Folded corner
        val fold = min(rect.width(), rect.height()) * 0.18f
        val foldPath = Path().apply {
            moveTo(rect.right - fold, rect.top)
            lineTo(rect.right, rect.top + fold)
            lineTo(rect.right - fold, rect.top + fold)
            close()
        }
        canvas.drawPath(foldPath, Paint(fillPaint).apply { color = 0x33000000 })
        val border = Paint(strokePaint).apply {
            color = darken(fill)
            strokeWidth = max(0.5f, a.style.widthPt)
        }
        canvas.drawRect(rect, border)
        val pad = min(rect.width(), rect.height()) * 0.09f
        val tp = TextPaint(textPaint).apply {
            color = 0xFF2B2419.toInt()
            textSize = a.style.fontSizePt.coerceAtLeast(4f)
            typeface = Typeface.create("sans-serif", Typeface.NORMAL)
        }
        val text = a.text.ifBlank { "Note" }
        canvas.save()
        canvas.clipRect(rect.left + pad, rect.top + pad, rect.right - pad, rect.bottom - pad)
        drawShapedText(canvas, text, tp, rect.left + pad, rect.top + pad, (rect.width() - pad * 2f).coerceAtLeast(4f), (rect.height() - pad * 2f).coerceAtLeast(4f))
        canvas.restore()
    }

    private fun drawTextBox(canvas: Canvas, a: Annotation) {
        val b = a.bounds
        val tp = TextPaint(textPaint).apply {
            color = argb(a.style)
            textSize = a.style.fontSizePt.coerceAtLeast(4f)
            typeface = Typeface.create("sans-serif", Typeface.NORMAL)
        }
        canvas.save()
        canvas.clipRect(b.left, b.top, b.right, maxOf(b.bottom, b.top + tp.textSize * 1.3f))
        drawShapedText(canvas, a.text, tp, b.left, b.top, b.width.coerceAtLeast(4f), b.height.coerceAtLeast(tp.textSize * 1.3f))
        canvas.restore()
    }

    private fun drawStamp(canvas: Canvas, a: Annotation) {
        val b = a.bounds
        val rect = RectF(b.left, b.top, b.right, b.bottom)
        val color = argb(a.style)
        val stroke = Paint(strokePaint).apply {
            this.color = color
            strokeWidth = a.style.widthPt.coerceAtLeast(0.5f)
            strokeJoin = Paint.Join.ROUND
        }
        val radius = min(rect.width(), rect.height()) * 0.18f
        canvas.drawRoundRect(rect, radius, radius, stroke)
        val inner = RectF(rect.left + stroke.strokeWidth, rect.top + stroke.strokeWidth, rect.right - stroke.strokeWidth, rect.bottom - stroke.strokeWidth)
        canvas.drawRoundRect(inner, radius * 0.8f, radius * 0.8f, Paint(stroke).apply { strokeWidth = max(0.4f, stroke.strokeWidth * 0.45f) })
        val tp = TextPaint(textPaint).apply {
            this.color = color
            textSize = a.style.fontSizePt.coerceAtLeast(4f)
            typeface = Typeface.create("sans-serif", Typeface.BOLD)
            textAlign = Paint.Align.CENTER
        }
        val text = a.text.ifBlank { "STAMP" }.uppercase()
        val textWidth = (rect.width() * 0.84f).coerceAtLeast(4f)
        val layout = buildTextLayout(text, tp, textWidth, maxLines = 3, align = Layout.Alignment.ALIGN_CENTER)
        val textHeight = layout.height.toFloat()
        val ty = rect.centerY() - textHeight * 0.5f
        canvas.save()
        canvas.clipRect(rect.left + stroke.strokeWidth, rect.top + stroke.strokeWidth, rect.right - stroke.strokeWidth, rect.bottom - stroke.strokeWidth)
        canvas.translate(rect.centerX() - textWidth * 0.5f, ty)
        layout.draw(canvas)
        canvas.restore()
    }

    /** Draws text with Android's full bidi/shaping (Persian/Arabic/Indic) and line wrapping. */
    private fun drawShapedText(canvas: Canvas, text: String, paint: TextPaint, left: Float, top: Float, width: Float, height: Float) {
        if (text.isEmpty() || width <= 1f || height <= 1f) return
        val maxLines = maxOf(1, (height / (paint.textSize * 1.25f)).toInt() + 1)
        val layout = buildTextLayout(text, paint, width, maxLines = maxLines)
        canvas.save()
        canvas.translate(left, top)
        canvas.clipRect(0f, 0f, width, height)
        layout.draw(canvas)
        canvas.restore()
    }

    private fun buildTextLayout(text: String, paint: TextPaint, width: Float, maxLines: Int, align: Layout.Alignment = Layout.Alignment.ALIGN_NORMAL): StaticLayout {
        val builder = StaticLayout.Builder.obtain(text, 0, text.length, paint, width.toInt().coerceAtLeast(1))
            .setAlignment(align)
            .setIncludePad(false)
            .setLineSpacing(paint.textSize * 0.28f, 1f)
            .setMaxLines(maxLines.coerceAtLeast(1))
            .setEllipsize(android.text.TextUtils.TruncateAt.END)
        return builder.build()
    }

    private fun drawImage(canvas: Canvas, a: Annotation) {
        val bitmap = getImage(a) ?: run {
            // Placeholder when an image payload is missing.
            val b = a.bounds
            val border = Paint(strokePaint).apply { color = 0xFF9E9E9E.toInt(); strokeWidth = 1f }
            canvas.drawRect(RectF(b.left, b.top, b.right, b.bottom), border)
            return
        }
        val b = a.bounds
        val dst = RectF(b.left, b.top, b.right, b.bottom)
        val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG).apply {
            alpha = (a.style.alpha.coerceIn(0f, 1f) * 255f).roundToInt()
        }
        canvas.drawBitmap(bitmap, null, dst, paint)
    }

    private fun getImage(a: Annotation): Bitmap? {
        val bytes = a.imageBytes ?: return null
        val keyHash = bytes.contentHashCode()
        val cached = imageCache[a.id]
        if (cached != null && cached.key == keyHash) return cached.bitmap
        if (cached != null) {
            imageCache.remove(a.id)
            imageCacheBytes -= cached.bitmap.byteCount
            cached.bitmap.recycle()
        }
        val bitmap = try {
            decodeSampled(bytes, 2048)
        } catch (e: OutOfMemoryError) {
            null
        } ?: return null
        imageCache[a.id] = CachedImage(keyHash, bitmap)
        imageCacheBytes += bitmap.byteCount
        val iterator = imageCache.entries.iterator()
        while (imageCacheBytes > maxImageCacheBytes && iterator.hasNext()) {
            val entry = iterator.next()
            if (entry.key == a.id) continue
            imageCacheBytes -= entry.value.bitmap.byteCount
            entry.value.bitmap.recycle()
            iterator.remove()
        }
        return bitmap
    }

    private fun decodeSampled(bytes: ByteArray, maxDimension: Int): Bitmap? {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
        var sample = 1
        while (bounds.outWidth / sample > maxDimension || bounds.outHeight / sample > maxDimension) sample *= 2
        val opts = BitmapFactory.Options().apply { inSampleSize = sample }
        return BitmapFactory.decodeByteArray(bytes, 0, bytes.size, opts)
    }

    private fun buildSmoothPath(points: List<StrokePoint>): Path {
        val path = Path()
        if (points.isEmpty()) return path
        path.moveTo(points[0].x, points[0].y)
        if (points.size == 1) {
            path.lineTo(points[0].x + 0.01f, points[0].y)
            return path
        }
        if (points.size == 2) {
            path.lineTo(points[1].x, points[1].y)
            return path
        }
        var i = 1
        while (i < points.size - 1) {
            val midX = (points[i].x + points[i + 1].x) * 0.5f
            val midY = (points[i].y + points[i + 1].y) * 0.5f
            path.quadTo(points[i].x, points[i].y, midX, midY)
            i++
        }
        val last = points.last()
        path.lineTo(last.x, last.y)
        return path
    }

    private fun smoothPoints(points: List<StrokePoint>, smoothing: Float, closed: Boolean = false): List<StrokePoint> {
        if (points.size < 3 || smoothing <= 0.01f) return points
        // Iterative weighted midpoint smoothing; deterministic and stable for noisy touch input.
        val strength = smoothing.coerceIn(0f, 0.9f) * 0.5f
        var current = points
        val passes = if (points.size > 600) 1 else 2
        repeat(passes) {
            val next = ArrayList<StrokePoint>(current.size)
            for (i in current.indices) {
                val prev = if (i == 0) {
                    if (closed) current.last() else current[0]
                } else current[i - 1]
                val p = current[i]
                val following = if (i == current.lastIndex) {
                    if (closed) current[0] else current.last()
                } else current[i + 1]
                val tangentX = (following.x - prev.x) * strength * 0.25f
                val tangentY = (following.y - prev.y) * strength * 0.25f
                next.add(p.copy(x = p.x - tangentX, y = p.y - tangentY))
            }
            current = next
        }
        return current
    }

    private fun wrapText(text: String, paint: Paint, maxWidth: Float): List<String> {
        if (maxWidth <= 1f) return text.lines()
        val result = ArrayList<String>()
        for (rawLine in text.split('\n')) {
            if (rawLine.isEmpty()) {
                result.add("")
                continue
            }
            val words = rawLine.split(Regex("\\s+")).filter { it.isNotEmpty() }
            if (words.isEmpty()) {
                result.add("")
                continue
            }
            var current = StringBuilder()
            for (word in words) {
                val candidate = if (current.isEmpty()) word else "$current $word"
                if (paint.measureText(candidate) <= maxWidth) {
                    current = StringBuilder(candidate)
                } else {
                    if (current.isNotEmpty()) result.add(current.toString())
                    // Break very long words manually.
                    var rest = word
                    while (paint.measureText(rest) > maxWidth && rest.length > 1) {
                        val count = paint.breakText(rest, true, maxWidth, null).coerceAtLeast(1)
                        result.add(rest.substring(0, count))
                        rest = rest.substring(count)
                    }
                    current = StringBuilder(rest)
                }
            }
            if (current.isNotEmpty()) result.add(current.toString())
        }
        return result
    }

    private fun darken(color: Int): Int {
        val r = (Color.red(color) * 0.62f).roundToInt()
        val g = (Color.green(color) * 0.62f).roundToInt()
        val b = (Color.blue(color) * 0.62f).roundToInt()
        return Color.argb(Color.alpha(color), r, g, b)
    }

    companion object {
        private const val MAX_OVERLAY_PIXELS = 24_000_000L
        private const val MAX_CACHED_STROKES = 192
        private const val PREVIEW_ID = "__pulp_preview__"
        private val DRAW_ORDER: Comparator<Annotation> = compareBy<Annotation> { it.zIndex }.thenBy { it.createdAt }
    }
}
