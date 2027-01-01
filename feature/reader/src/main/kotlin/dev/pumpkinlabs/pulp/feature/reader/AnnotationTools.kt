package dev.pumpkinlabs.pulp.feature.reader

import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import dev.pumpkinlabs.pulp.core.common.model.AnnotationType
import dev.pumpkinlabs.pulp.core.common.model.BrushKind
import dev.pumpkinlabs.pulp.core.common.model.BrushTexture
import dev.pumpkinlabs.pulp.core.rust.AnnotationRecord
import dev.pumpkinlabs.pulp.core.rust.StrokePointRecord
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin

/** Active reader annotation tool. `SELECT` is also the normal reading/navigation mode. */
enum class AnnotationTool { PEN, HIGHLIGHTER, ERASER, SHAPES, TEXT, SELECT }

/**
 * Pen feel: each style maps to a Rust codec brush/texture ordinal and a width/alpha/pressure
 * profile, so the stroke drawn live matches what is persisted and re-rendered later.
 */
enum class PenStyle(
    val brush: BrushKind,
    val texture: BrushTexture,
    val widthFactor: Float,
    val alpha: Float,
    val pressure: Boolean,
    val taper: Boolean,
    val smoothing: Float,
) {
    BALLPOINT(BrushKind.BALLPOINT, BrushTexture.SMOOTH, 1f, 1f, true, true, 0.35f),
    FINE_PEN(BrushKind.FINE_PEN, BrushTexture.SMOOTH, 0.72f, 1f, true, true, 0.30f),
    PENCIL(BrushKind.PENCIL, BrushTexture.GRAINY, 0.95f, 0.88f, true, false, 0.25f),
    BRUSH(BrushKind.BRUSH, BrushTexture.WET, 2.1f, 0.95f, true, true, 0.45f),
    MARKER(BrushKind.MARKER, BrushTexture.SMOOTH, 2.6f, 0.90f, false, false, 0.20f),
}

/** Geometric shapes drawn by dragging from one corner to the opposite one. */
enum class ShapeKind(val type: AnnotationType) {
    LINE(AnnotationType.LINE),
    ARROW(AnnotationType.ARROW),
    RECTANGLE(AnnotationType.RECTANGLE),
    ROUNDED_RECTANGLE(AnnotationType.ROUNDED_RECTANGLE),
    ELLIPSE(AnnotationType.ELLIPSE),
    TRIANGLE(AnnotationType.TRIANGLE),
}

/** A note the user is about to place on a page (page points). */
data class PendingNote(val page: Int, val x: Float, val y: Float, val existingId: String? = null, val initialText: String = "")

/** Highlight colour/width profile for the freeform highlighter. */
object HighlighterProfile {
    const val ALPHA = 0.36f
    const val WIDTH_FACTOR = 4.6f
}

/** Pure geometry helpers shared by live previews and hit-testing. */
object AnnotationGeometry {
    fun normalizedRect(start: Offset, end: Offset): Rect = Rect(
        left = min(start.x, end.x),
        top = min(start.y, end.y),
        right = max(start.x, end.x),
        bottom = max(start.y, end.y),
    )

    fun isBoxShape(type: AnnotationType): Boolean = when (type) {
        AnnotationType.RECTANGLE, AnnotationType.ROUNDED_RECTANGLE, AnnotationType.ELLIPSE,
        AnnotationType.TRIANGLE, AnnotationType.POLYGON, AnnotationType.STICKY_NOTE,
        AnnotationType.TEXT_BOX, AnnotationType.IMAGE, AnnotationType.SIGNATURE, AnnotationType.STAMP,
        -> true
        else -> false
    }
}

private fun jitter(seed: Long, index: Int): Float {
    var x = seed xor (index.toLong() * 0x9E3779B97F4A7C15uL.toLong())
    x = (x xor (x ushr 33)) * -49064778989728563L
    x = (x xor (x ushr 29)) * -4265267296055464877L
    x = x xor (x ushr 32)
    return ((x ushr 40).toInt() and 0xFFFF) / 32767.5f - 1f
}

/**
 * Draws a freehand stroke with pressure-modulated, tapered, midpoint-smoothed segments. The
 * persisted annotation and the live stroke go through the same routine so what the finger draws
 * is exactly what is saved and re-rendered.
 */
internal fun DrawScope.drawInkStroke(
    points: List<StrokePointRecord>,
    sx: Float,
    sy: Float,
    color: Color,
    widthPx: Float,
    pressureEnabled: Boolean,
    taper: Boolean,
    textured: Boolean = false,
    seed: Long = 0L,
) {
    if (points.isEmpty()) return
    if (points.size == 1) {
        val p = points[0]
        val pressure = if (pressureEnabled) 0.6f + 0.4f * p.pressure.coerceIn(0f, 1f) else 1f
        val radius = (widthPx * pressure * 0.5f).coerceAtLeast(0.8f)
        drawCircle(color, radius = radius, center = Offset(p.x * sx, p.y * sy))
        return
    }
    val count = points.size
    val xs = FloatArray(count) { points[it].x * sx }
    val ys = FloatArray(count) { points[it].y * sy }
    val pressures = FloatArray(count) { points[it].pressure.coerceIn(0.05f, 1f) }
    val taperSpan = min(6f, (count - 1) / 2f).coerceAtLeast(1f)
    // Faster strokes thin out slightly, like a real nib; timestamps come from the pointer events.
    val speeds = FloatArray(count) { 1f }
    if (pressureEnabled && count > 1) {
        for (i in 0 until count) {
            val a = points[(i - 1).coerceAtLeast(0)]
            val b = points[(i + 1).coerceAtMost(count - 1)]
            val dx = (b.x - a.x) * sx
            val dy = (b.y - a.y) * sy
            val dt = (b.timestampMs - a.timestampMs).coerceAtLeast(1L).toFloat()
            val speed = kotlin.math.hypot(dx, dy) / dt
            speeds[i] = 1f - 0.28f * ((speed - 0.35f) / 2.2f).coerceIn(0f, 1f)
        }
    }

    fun widthAt(index: Int): Float {
        var w = widthPx * if (pressureEnabled) (0.55f + 0.45f * pressures[index]) * speeds[index] else 1f
        if (taper) {
            val edge = min(index, count - 1 - index).toFloat()
            w *= (0.28f + 0.72f * (edge / taperSpan).coerceIn(0f, 1f))
        }
        return w.coerceAtLeast(0.8f)
    }

    if (!pressureEnabled && !taper && !textured) {
        // Uniform strokes (highlighter, marker) are drawn as one smooth path: overlapping
        // translucent segments would double up their alpha at every joint.
        val path = Path().apply {
            moveTo(xs[0], ys[0])
            if (count == 2) {
                lineTo(xs[1], ys[1])
            } else {
                for (i in 1 until count - 1) {
                    val midX = (xs[i] + xs[i + 1]) * 0.5f
                    val midY = (ys[i] + ys[i + 1]) * 0.5f
                    quadraticTo(xs[i], ys[i], midX, midY)
                }
                quadraticTo(xs[count - 1], ys[count - 1], xs[count - 1], ys[count - 1])
            }
        }
        drawPath(
            path = path,
            color = color,
            style = Stroke(width = widthPx.coerceAtLeast(0.8f), cap = StrokeCap.Round, join = StrokeJoin.Round),
        )
        return
    }

    fun drawPass(alpha: Float, offsetPx: Float, widthScale: Float) {
        val passColor = color.copy(alpha = (color.alpha * alpha).coerceIn(0f, 1f))
        var prevMid = Offset(xs[0], ys[0])
        var prevWidth = widthAt(0) * widthScale
        for (i in 1 until count) {
            val mid = if (i == count - 1) {
                Offset(xs[i], ys[i])
            } else {
                Offset((xs[i] + xs[i + 1]) * 0.5f, (ys[i] + ys[i + 1]) * 0.5f)
            }
            val ox = if (offsetPx == 0f) 0f else jitter(seed, i) * offsetPx
            val oy = if (offsetPx == 0f) 0f else jitter(seed + 7919L, i) * offsetPx
            val path = Path().apply {
                moveTo(prevMid.x + ox, prevMid.y + oy)
                quadraticTo(xs[i] + ox, ys[i] + oy, mid.x + ox, mid.y + oy)
            }
            val w = widthAt(i) * widthScale
            drawPath(
                path = path,
                color = passColor,
                style = Stroke(
                    width = ((prevWidth + w) * 0.5f).coerceAtLeast(0.8f),
                    cap = StrokeCap.Round,
                    join = StrokeJoin.Round,
                ),
            )
            prevMid = mid
            prevWidth = w
        }
    }

    drawPass(alpha = 1f, offsetPx = 0f, widthScale = 1f)
    if (textured) {
        // A lighter, slightly jittered second pass gives pencil/brush strokes their grain.
        drawPass(alpha = 0.45f, offsetPx = widthPx * 0.16f, widthScale = 0.72f)
    }
}

/** Draws a line/arrow/box/ellipse/triangle annotation in screen pixels. */
internal fun DrawScope.drawShapeRecord(annotation: AnnotationRecord, sx: Float, sy: Float, liveAlpha: Float = 1f) {
    val baseColor = Color(annotation.style.colorArgb.toInt())
    val color = baseColor.copy(alpha = (baseColor.alpha * annotation.style.alpha * liveAlpha).coerceIn(0.05f, 1f))
    val widthPx = (annotation.style.widthPt.coerceAtLeast(0.4f) * sx).coerceAtLeast(1.1f)
    val fill = annotation.style.fillColorArgb?.let { Color(it.toInt()).copy(alpha = liveAlpha) }
    val type = annotation.typeOrdinal
    val stroke = Stroke(width = widthPx, cap = StrokeCap.Round, join = StrokeJoin.Round)

    when (type) {
        AnnotationType.LINE.ordinal, AnnotationType.ARROW.ordinal -> {
            val a = annotation.points.firstOrNull() ?: return
            val b = annotation.points.lastOrNull() ?: return
            val start = Offset(a.x * sx, a.y * sy)
            val end = Offset(b.x * sx, b.y * sy)
            drawLine(color, start, end, strokeWidth = widthPx, cap = StrokeCap.Round)
            if (type == AnnotationType.ARROW.ordinal) {
                val angle = atan2(end.y - start.y, end.x - start.x)
                val length = max(widthPx * 4.2f, 14f).coerceAtMost((end - start).getDistance() * 0.6f)
                val spread = 0.46f
                val left = Offset(end.x - length * cos(angle - spread), end.y - length * sin(angle - spread))
                val right = Offset(end.x - length * cos(angle + spread), end.y - length * sin(angle + spread))
                drawLine(color, end, left, strokeWidth = widthPx, cap = StrokeCap.Round)
                drawLine(color, end, right, strokeWidth = widthPx, cap = StrokeCap.Round)
            }
        }
        AnnotationType.RECTANGLE.ordinal, AnnotationType.ROUNDED_RECTANGLE.ordinal -> {
            val rect = annotation.rects.firstOrNull() ?: return
            val topLeft = Offset(rect.left * sx, rect.top * sy)
            val size = Size((rect.right - rect.left) * sx, (rect.bottom - rect.top) * sy)
            if (size.width <= 0f || size.height <= 0f) return
            val radius = if (type == AnnotationType.ROUNDED_RECTANGLE.ordinal) {
                CornerRadius(min(size.width, size.height) * 0.16f)
            } else {
                CornerRadius(0f)
            }
            if (fill != null) drawRoundRect(fill, topLeft, size, radius)
            drawRoundRect(color, topLeft, size, radius, style = stroke)
        }
        AnnotationType.ELLIPSE.ordinal, AnnotationType.CIRCLE.ordinal -> {
            val rect = annotation.rects.firstOrNull() ?: return
            val topLeft = Offset(rect.left * sx, rect.top * sy)
            val size = Size((rect.right - rect.left) * sx, (rect.bottom - rect.top) * sy)
            if (size.width <= 0f || size.height <= 0f) return
            if (fill != null) drawOval(fill, topLeft, size)
            drawOval(color, topLeft, size, style = stroke)
        }
        AnnotationType.TRIANGLE.ordinal -> {
            val rect = annotation.rects.firstOrNull() ?: return
            val left = rect.left * sx
            val top = rect.top * sy
            val right = rect.right * sx
            val bottom = rect.bottom * sy
            val path = Path().apply {
                moveTo((left + right) * 0.5f, top)
                lineTo(right, bottom)
                lineTo(left, bottom)
                close()
            }
            if (fill != null) drawPath(path, fill)
            drawPath(path, color, style = stroke)
        }
        AnnotationType.POLYGON.ordinal -> {
            if (annotation.points.size < 3) return
            val path = Path().apply {
                val first = annotation.points.first()
                moveTo(first.x * sx, first.y * sy)
                for (i in 1 until annotation.points.size) {
                    lineTo(annotation.points[i].x * sx, annotation.points[i].y * sy)
                }
                close()
            }
            if (fill != null) drawPath(path, fill)
            drawPath(path, color, style = stroke)
        }
    }
}

/** Draws a dashed selection frame with corner handles around [rect] (page points). */
internal fun DrawScope.drawSelectionFrame(rect: Rect, sx: Float, sy: Float, color: Color) {
    val left = rect.left * sx
    val top = rect.top * sy
    val right = rect.right * sx
    val bottom = rect.bottom * sy
    val padding = 8f
    val l = left - padding
    val t = top - padding
    val r = right + padding
    val b = bottom + padding
    val dash = PathEffect.dashPathEffect(floatArrayOf(14f, 9f), 0f)
    drawRoundRect(
        color = color,
        topLeft = Offset(l, t),
        size = Size((r - l).coerceAtLeast(2f), (b - t).coerceAtLeast(2f)),
        cornerRadius = CornerRadius(10f, 10f),
        style = Stroke(width = 2.2f, pathEffect = dash),
    )
    val handleRadius = 6.5f
    for (corner in listOf(Offset(l, t), Offset(r, t), Offset(l, b), Offset(r, b))) {
        drawCircle(color, radius = handleRadius, center = corner)
    }
}

/** Bounding rectangle of an annotation in page points. */
internal fun annotationBoundsRect(annotation: AnnotationRecord): Rect {
    var left = Float.MAX_VALUE
    var top = Float.MAX_VALUE
    var right = -Float.MAX_VALUE
    var bottom = -Float.MAX_VALUE
    for (p in annotation.points) {
        left = min(left, p.x); top = min(top, p.y); right = max(right, p.x); bottom = max(bottom, p.y)
    }
    for (r in annotation.rects) {
        left = min(left, r.left); top = min(top, r.top); right = max(right, r.right); bottom = max(bottom, r.bottom)
    }
    if (left > right || top > bottom) return Rect.Zero
    val half = annotation.style.widthPt * 0.5f
    return Rect(left - half, top - half, right + half, bottom + half)
}
