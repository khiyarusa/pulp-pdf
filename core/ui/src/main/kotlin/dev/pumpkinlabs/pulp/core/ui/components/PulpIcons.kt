package dev.pumpkinlabs.pulp.core.ui.components

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import dev.pumpkinlabs.pulp.core.ui.theme.LocalPulpColors

/** Hand-drawn icon set so Pulp stays light (no icon pack dependency) and visually consistent. */
enum class PulpIcon {
    BACK, SEARCH, CLOSE, PLUS, HEART, BOOKMARK, PEN, PALETTE, SUN, MOON, CHECK, TRASH, SORT, GRID, LIST,
    UNDO, REDO, CHEVRON_START, CHEVRON_END, BOOK, LOCK, WARNING, MORE, PAGED, SCROLL, SPARKLE, RIBBON,
    MINUS, ERASER, SHAPES, NOTE, HIGHLIGHTER, TEXT, CURSOR, PLAY, PAUSE,
}

@Composable
fun PulpIconView(
    icon: PulpIcon,
    contentDescription: String?,
    modifier: Modifier = Modifier,
    size: Dp = 24.dp,
    tint: Color = LocalPulpColors.current.ink,
    filled: Boolean = false,
    strokeWidth: Float = 1.9f,
) {
    val rtl = LocalLayoutDirection.current == LayoutDirection.Rtl
    Canvas(modifier = modifier.size(size)) {
        drawPulpIcon(icon, tint, filled, strokeWidth, rtl)
    }
}

private fun DrawScope.drawPulpIcon(icon: PulpIcon, tint: Color, filled: Boolean, sw: Float, rtl: Boolean) {
    val u = size.minDimension / 24f
    val stroke = sw * u
    val style = Stroke(width = stroke, cap = StrokeCap.Round, join = StrokeJoin.Round)
    fun x(v: Float): Float = if (rtl) (24f - v) * u else v * u
    fun y(v: Float): Float = v * u
    fun o(px: Float, py: Float) = Offset(x(px), y(py))
    fun line(x1: Float, y1: Float, x2: Float, y2: Float, mirror: Boolean = false) {
        val a = if (mirror) o(24f - x1, y1) else Offset(x1 * u, y1 * u)
        val b = if (mirror) o(24f - x2, y2) else Offset(x2 * u, y2 * u)
        drawLine(tint, a, b, strokeWidth = stroke, cap = StrokeCap.Round)
    }
    fun path(block: Path.() -> Unit) = Path().apply(block)

    when (icon) {
        PulpIcon.BACK, PulpIcon.CHEVRON_START -> {
            val p = path {
                moveTo(x(15f), y(5f)); lineTo(x(8f), y(12f)); lineTo(x(15f), y(19f))
            }
            drawPath(p, tint, style = style)
        }
        PulpIcon.CHEVRON_END -> {
            val p = path {
                moveTo(x(9f), y(5f)); lineTo(x(16f), y(12f)); lineTo(x(9f), y(19f))
            }
            drawPath(p, tint, style = style)
        }
        PulpIcon.SEARCH -> {
            drawCircle(tint, radius = 6.2f * u, center = Offset(10.5f * u, 10.5f * u), style = style)
            drawLine(tint, Offset(15.2f * u, 15.2f * u), Offset(20f * u, 20f * u), strokeWidth = stroke, cap = StrokeCap.Round)
        }
        PulpIcon.CLOSE -> {
            drawLine(tint, Offset(6f * u, 6f * u), Offset(18f * u, 18f * u), strokeWidth = stroke, cap = StrokeCap.Round)
            drawLine(tint, Offset(18f * u, 6f * u), Offset(6f * u, 18f * u), strokeWidth = stroke, cap = StrokeCap.Round)
        }
        PulpIcon.PLUS -> {
            drawLine(tint, Offset(12f * u, 5f * u), Offset(12f * u, 19f * u), strokeWidth = stroke, cap = StrokeCap.Round)
            drawLine(tint, Offset(5f * u, 12f * u), Offset(19f * u, 12f * u), strokeWidth = stroke, cap = StrokeCap.Round)
        }
        PulpIcon.MINUS -> {
            drawLine(tint, Offset(5f * u, 12f * u), Offset(19f * u, 12f * u), strokeWidth = stroke, cap = StrokeCap.Round)
        }
        PulpIcon.ERASER -> {
            val p = path {
                moveTo(4f * u, 16.5f * u); lineTo(13.2f * u, 7.3f * u); lineTo(19.4f * u, 13.5f * u)
                lineTo(12.2f * u, 20.7f * u); lineTo(8f * u, 20.7f * u); close()
            }
            drawPath(p, tint, style = style)
            drawLine(tint, Offset(9.5f * u, 11f * u), Offset(15.7f * u, 17.2f * u), strokeWidth = stroke, cap = StrokeCap.Round)
            drawLine(tint, Offset(3.5f * u, 20.7f * u), Offset(20.5f * u, 20.7f * u), strokeWidth = stroke, cap = StrokeCap.Round)
        }
        PulpIcon.SHAPES -> {
            drawRoundRect(tint, Offset(4f * u, 4f * u), Size(10f * u, 10f * u), CornerRadius(2f * u), style = style)
            drawCircle(tint, radius = 4.6f * u, center = Offset(15.4f * u, 15.4f * u), style = style)
        }
        PulpIcon.NOTE -> {
            drawRoundRect(tint, Offset(4f * u, 5f * u), Size(16f * u, 14f * u), CornerRadius(3f * u), style = style)
            line(8f, 10f, 16f, 10f); line(8f, 14f, 13f, 14f)
        }
        PulpIcon.HIGHLIGHTER -> {
            val p = path {
                moveTo(5f * u, 18.6f * u); lineTo(6.4f * u, 13.4f * u); lineTo(14.2f * u, 5.6f * u)
                lineTo(18.4f * u, 9.8f * u); lineTo(10.6f * u, 17.6f * u); close()
            }
            drawPath(p, tint, style = style)
            drawLine(tint, Offset(4f * u, 20.8f * u), Offset(20f * u, 20.8f * u), strokeWidth = stroke * 1.5f, cap = StrokeCap.Round)
        }
        PulpIcon.TEXT -> {
            line(5f, 6f, 19f, 6f); line(12f, 6f, 12f, 19f); line(9f, 19f, 15f, 19f)
        }
        PulpIcon.PLAY -> {
            val p = path {
                moveTo(8f * u, 5.2f * u); lineTo(19f * u, 12f * u); lineTo(8f * u, 18.8f * u); close()
            }
            if (filled) drawPath(p, tint) else drawPath(p, tint, style = style)
        }
        PulpIcon.PAUSE -> {
            drawLine(tint, Offset(9f * u, 5.6f * u), Offset(9f * u, 18.4f * u), strokeWidth = stroke * 1.5f, cap = StrokeCap.Round)
            drawLine(tint, Offset(15f * u, 5.6f * u), Offset(15f * u, 18.4f * u), strokeWidth = stroke * 1.5f, cap = StrokeCap.Round)
        }
        PulpIcon.CURSOR -> {
            val p = path {
                moveTo(6f * u, 4f * u); lineTo(6f * u, 18.4f * u); lineTo(10.1f * u, 14.4f * u)
                lineTo(13f * u, 20.4f * u); lineTo(15.5f * u, 19.2f * u); lineTo(12.6f * u, 13.4f * u)
                lineTo(18f * u, 12.9f * u); close()
            }
            drawPath(p, tint, style = style)
        }
        PulpIcon.HEART -> {
            val p = path {
                moveTo(12f * u, 20f * u)
                cubicTo(12f * u, 20f * u, 3f * u, 14.4f * u, 3f * u, 8.8f * u)
                cubicTo(3f * u, 5.8f * u, 5.3f * u, 3.8f * u, 8f * u, 3.8f * u)
                cubicTo(9.8f * u, 3.8f * u, 11.2f * u, 4.9f * u, 12f * u, 6.2f * u)
                cubicTo(12.8f * u, 4.9f * u, 14.2f * u, 3.8f * u, 16f * u, 3.8f * u)
                cubicTo(18.7f * u, 3.8f * u, 21f * u, 5.8f * u, 21f * u, 8.8f * u)
                cubicTo(21f * u, 14.4f * u, 12f * u, 20f * u, 12f * u, 20f * u)
                close()
            }
            if (filled) drawPath(p, tint) else drawPath(p, tint, style = style)
        }
        PulpIcon.BOOKMARK, PulpIcon.RIBBON -> {
            val p = path {
                moveTo(7f * u, 4f * u); lineTo(17f * u, 4f * u); lineTo(17f * u, 20f * u)
                lineTo(12f * u, 16.2f * u); lineTo(7f * u, 20f * u); close()
            }
            if (filled) drawPath(p, tint) else drawPath(p, tint, style = style)
        }
        PulpIcon.PEN -> {
            val body = path {
                moveTo(4f * u, 20f * u); lineTo(4.9f * u, 15.6f * u); lineTo(15.4f * u, 5.1f * u)
                cubicTo(16.2f * u, 4.3f * u, 17.5f * u, 4.3f * u, 18.3f * u, 5.1f * u)
                lineTo(18.9f * u, 5.7f * u)
                cubicTo(19.7f * u, 6.5f * u, 19.7f * u, 7.8f * u, 18.9f * u, 8.6f * u)
                lineTo(8.4f * u, 19.1f * u); close()
            }
            drawPath(body, tint, style = style)
            drawLine(tint, Offset(13.4f * u, 7.1f * u), Offset(16.9f * u, 10.6f * u), strokeWidth = stroke, cap = StrokeCap.Round)
        }
        PulpIcon.PALETTE -> {
            drawCircle(tint, radius = 8.3f * u, center = Offset(12f * u, 12f * u), style = style)
            drawCircle(tint, radius = 1.35f * u, center = Offset(8.4f * u, 9.4f * u))
            drawCircle(tint, radius = 1.35f * u, center = Offset(12.2f * u, 7.2f * u))
            drawCircle(tint, radius = 1.35f * u, center = Offset(16f * u, 9.8f * u))
            drawCircle(tint, radius = 1.35f * u, center = Offset(9.2f * u, 14.2f * u))
        }
        PulpIcon.SUN -> {
            drawCircle(tint, radius = 3.7f * u, center = Offset(12f * u, 12f * u), style = style)
            val rays = listOf(0f to -8f, 0f to 8f, -8f to 0f, 8f to 0f, -5.7f to -5.7f, 5.7f to -5.7f, -5.7f to 5.7f, 5.7f to 5.7f)
            for ((dx, dy) in rays) {
                drawLine(
                    tint,
                    Offset((12f + dx * 0.82f) * u, (12f + dy * 0.82f) * u),
                    Offset((12f + dx) * u, (12f + dy) * u),
                    strokeWidth = stroke, cap = StrokeCap.Round,
                )
            }
        }
        PulpIcon.MOON -> {
            val p = path {
                moveTo(20f * u, 14.6f * u)
                cubicTo(18.6f * u, 15.3f * u, 17f * u, 15.6f * u, 15.3f * u, 15.4f * u)
                cubicTo(10.8f * u, 14.8f * u, 8.4f * u, 10.8f * u, 9.5f * u, 6.4f * u)
                cubicTo(9.7f * u, 5.6f * u, 9.9f * u, 4.9f * u, 10.2f * u, 4.2f * u)
                cubicTo(6.4f * u, 5.4f * u, 3.8f * u, 9.1f * u, 4.3f * u, 13.1f * u)
                cubicTo(4.9f * u, 17.6f * u, 8.9f * u, 20.6f * u, 13.4f * u, 20f * u)
                cubicTo(16f * u, 19.7f * u, 18.4f * u, 18f * u, 20f * u, 14.6f * u)
                close()
            }
            drawPath(p, tint)
        }
        PulpIcon.CHECK -> {
            val p = path { moveTo(5f * u, 12.5f * u); lineTo(10f * u, 17.5f * u); lineTo(19f * u, 7f * u) }
            drawPath(p, tint, style = style)
        }
        PulpIcon.TRASH -> {
            line(5f, 7f, 19f, 7f); line(9.5f, 7f, 9.5f, 4.6f); line(9.5f, 4.6f, 14.5f, 4.6f); line(14.5f, 4.6f, 14.5f, 7f)
            line(7f, 7f, 8f, 20f); line(8f, 20f, 16f, 20f); line(16f, 20f, 17f, 7f)
            line(10.5f, 11f, 10.5f, 16.5f); line(13.5f, 11f, 13.5f, 16.5f)
        }
        PulpIcon.SORT -> {
            line(5f, 7f, 19f, 7f); line(5f, 12f, 15f, 12f); line(5f, 17f, 11f, 17f)
        }
        PulpIcon.GRID -> {
            val r = CornerRadius(2f * u, 2f * u)
            val s = 6.6f * u
            drawRoundRect(tint, Offset(4f * u, 4f * u), Size(s, s), r, style = style)
            drawRoundRect(tint, Offset(13.4f * u, 4f * u), Size(s, s), r, style = style)
            drawRoundRect(tint, Offset(4f * u, 13.4f * u), Size(s, s), r, style = style)
            drawRoundRect(tint, Offset(13.4f * u, 13.4f * u), Size(s, s), r, style = style)
        }
        PulpIcon.LIST -> {
            for (yy in listOf(6.5f, 12f, 17.5f)) {
                drawCircle(tint, radius = 1.25f * u, center = Offset(5f * u, yy * u))
                drawLine(tint, Offset(9f * u, yy * u), Offset(19f * u, yy * u), strokeWidth = stroke, cap = StrokeCap.Round)
            }
        }
        PulpIcon.UNDO -> {
            val p = path {
                moveTo(8.5f * u, 7f * u); lineTo(4.5f * u, 11f * u); lineTo(8.5f * u, 15f * u)
            }
            drawPath(p, tint, style = style)
            val arc = path {
                moveTo(4.5f * u, 11f * u); lineTo(14f * u, 11f * u)
                cubicTo(17.6f * u, 11f * u, 20f * u, 13.4f * u, 20f * u, 16.6f * u)
            }
            drawPath(arc, tint, style = style)
        }
        PulpIcon.REDO -> {
            val p = path {
                moveTo(15.5f * u, 7f * u); lineTo(19.5f * u, 11f * u); lineTo(15.5f * u, 15f * u)
            }
            drawPath(p, tint, style = style)
            val arc = path {
                moveTo(19.5f * u, 11f * u); lineTo(10f * u, 11f * u)
                cubicTo(6.4f * u, 11f * u, 4f * u, 13.4f * u, 4f * u, 16.6f * u)
            }
            drawPath(arc, tint, style = style)
        }
        PulpIcon.BOOK -> {
            val p = path {
                moveTo(5f * u, 5.2f * u)
                cubicTo(5f * u, 4.2f * u, 6f * u, 3.6f * u, 7f * u, 3.6f * u)
                lineTo(19f * u, 3.6f * u); lineTo(19f * u, 18.4f * u); lineTo(7f * u, 18.4f * u)
                cubicTo(6f * u, 18.4f * u, 5f * u, 18.9f * u, 5f * u, 19.8f * u)
                close()
            }
            drawPath(p, tint, style = style)
            drawLine(tint, Offset(5f * u, 19.8f * u), Offset(19f * u, 19.8f * u), strokeWidth = stroke, cap = StrokeCap.Round)
        }
        PulpIcon.LOCK -> {
            drawRoundRect(tint, Offset(6f * u, 11f * u), Size(12f * u, 9f * u), CornerRadius(2.4f * u, 2.4f * u), style = style)
            val arc = path {
                moveTo(8.5f * u, 11f * u); lineTo(8.5f * u, 8.2f * u)
                cubicTo(8.5f * u, 6f * u, 10f * u, 4.4f * u, 12f * u, 4.4f * u)
                cubicTo(14f * u, 4.4f * u, 15.5f * u, 6f * u, 15.5f * u, 8.2f * u)
                lineTo(15.5f * u, 11f * u)
            }
            drawPath(arc, tint, style = style)
        }
        PulpIcon.WARNING -> {
            val p = path {
                moveTo(12f * u, 4f * u); lineTo(21f * u, 20f * u); lineTo(3f * u, 20f * u); close()
            }
            drawPath(p, tint, style = style)
            drawLine(tint, Offset(12f * u, 9.5f * u), Offset(12f * u, 14f * u), strokeWidth = stroke, cap = StrokeCap.Round)
            drawCircle(tint, radius = 1.05f * u, center = Offset(12f * u, 17f * u))
        }
        PulpIcon.MORE -> {
            drawCircle(tint, radius = 1.5f * u, center = Offset(6f * u, 12f * u))
            drawCircle(tint, radius = 1.5f * u, center = Offset(12f * u, 12f * u))
            drawCircle(tint, radius = 1.5f * u, center = Offset(18f * u, 12f * u))
        }
        PulpIcon.PAGED -> {
            drawRoundRect(tint, Offset(4f * u, 5f * u), Size(10.5f * u, 14f * u), CornerRadius(2f * u, 2f * u), style = style)
            drawRoundRect(tint.copy(alpha = 0.55f), Offset(9.5f * u, 5f * u), Size(10.5f * u, 14f * u), CornerRadius(2f * u, 2f * u), style = style)
        }
        PulpIcon.SCROLL -> {
            line(6f, 6f, 18f, 6f); line(6f, 12f, 18f, 12f); line(6f, 18f, 18f, 18f)
            line(3f, 6f, 3.1f, 6f); line(3f, 12f, 3.1f, 12f); line(3f, 18f, 3.1f, 18f)
        }
        PulpIcon.SPARKLE -> {
            val p = path {
                moveTo(12f * u, 3f * u)
                cubicTo(12.8f * u, 8.2f * u, 15.8f * u, 11.2f * u, 21f * u, 12f * u)
                cubicTo(15.8f * u, 12.8f * u, 12.8f * u, 15.8f * u, 12f * u, 21f * u)
                cubicTo(11.2f * u, 15.8f * u, 8.2f * u, 12.8f * u, 3f * u, 12f * u)
                cubicTo(8.2f * u, 11.2f * u, 11.2f * u, 8.2f * u, 12f * u, 3f * u)
                close()
            }
            drawPath(p, tint)
        }
    }
}
