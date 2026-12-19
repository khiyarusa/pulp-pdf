package dev.pumpkinlabs.pulp.feature.reader.ui

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color as ComposeColor
import androidx.compose.ui.graphics.Path as ComposePath
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.unit.dp
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import java.io.ByteArrayOutputStream
import kotlin.math.max
import kotlin.math.min

/**
 * Minimal vector signature pad. Strokes are kept in memory and rendered to a transparent PNG on
 * request; nothing leaves the device. The saved signature can be reused as a SIGNATURE annotation.
 */
@Composable
fun SignaturePad(
    modifier: Modifier = Modifier,
    strokeColor: ComposeColor = MaterialTheme.colorScheme.onSurface,
    captureRequest: Int = 0,
    onStrokesChanged: (Boolean) -> Unit = {},
    onCaptured: (ByteArray, Int, Int) -> Unit = { _, _, _ -> },
) {
    val strokes = remember { mutableStateListOf<MutableList<Offset>>() }
    var canvasSize by remember { mutableStateOf(Offset(1f, 1f)) }
    val currentOnCaptured by rememberUpdatedState(onCaptured)
    val currentColor by rememberUpdatedState(strokeColor)

    LaunchedEffect(captureRequest) {
        if (captureRequest <= 0) return@LaunchedEffect
        if (strokes.none { it.size >= 2 }) return@LaunchedEffect
        val width = 900
        val height = 360
        val bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeCap = Paint.Cap.ROUND
            strokeJoin = Paint.Join.ROUND
            strokeWidth = 6f * width / 900f
            color = android.graphics.Color.argb(
                255,
                (currentColor.red * 255).toInt().coerceIn(0, 255),
                (currentColor.green * 255).toInt().coerceIn(0, 255),
                (currentColor.blue * 255).toInt().coerceIn(0, 255),
            )
        }
        val sx = width / max(1f, canvasSize.x)
        val sy = height / max(1f, canvasSize.y)
        for (stroke in strokes) {
            if (stroke.size < 2) continue
            val path = Path()
            path.moveTo(stroke[0].x * sx, stroke[0].y * sy)
            var i = 1
            while (i < stroke.size - 1) {
                val mx = (stroke[i].x + stroke[i + 1].x) * 0.5f * sx
                val my = (stroke[i].y + stroke[i + 1].y) * 0.5f * sy
                path.quadTo(stroke[i].x * sx, stroke[i].y * sy, mx, my)
                i++
            }
            val last = stroke.last()
            path.lineTo(last.x * sx, last.y * sy)
            canvas.drawPath(path, paint)
        }
        val out = ByteArrayOutputStream()
        bitmap.compress(Bitmap.CompressFormat.PNG, 100, out)
        bitmap.recycle()
        currentOnCaptured(out.toByteArray(), width, height)
    }

    Box(
        modifier = modifier
            .clip(RoundedCornerShape(16.dp))
            .background(MaterialTheme.colorScheme.surfaceContainerLowest)
            .border(1.dp, MaterialTheme.colorScheme.outlineVariant, RoundedCornerShape(16.dp)),
    ) {
        Canvas(
            modifier = Modifier
                .fillMaxSize()
                .pointerInput(Unit) {
                    detectDragGestures(
                        onDragStart = { start ->
                            strokes.add(mutableListOf(start))
                            onStrokesChanged(strokes.any { it.size >= 2 })
                        },
                        onDrag = { change, _ ->
                            change.consume()
                            strokes.lastOrNull()?.add(change.position)
                            onStrokesChanged(strokes.any { it.size >= 2 })
                        },
                        onDragEnd = { onStrokesChanged(strokes.any { it.size >= 2 }) },
                        onDragCancel = { onStrokesChanged(strokes.any { it.size >= 2 }) },
                    )
                },
        ) {
            canvasSize = Offset(size.width.coerceAtLeast(1f), size.height.coerceAtLeast(1f))
            // Baseline
            drawLine(
                color = ComposeColor(0x33837A6E),
                start = Offset(28.dp.toPx(), size.height - 30.dp.toPx()),
                end = Offset(size.width - 28.dp.toPx(), size.height - 30.dp.toPx()),
                strokeWidth = 1.dp.toPx(),
            )
            for (stroke in strokes) {
                if (stroke.size < 2) {
                    stroke.firstOrNull()?.let { drawCircle(strokeColor, radius = 2.5.dp.toPx(), center = it) }
                    continue
                }
                val path = ComposePath().apply {
                    moveTo(stroke[0].x, stroke[0].y)
                    var i = 1
                    while (i < stroke.size - 1) {
                        val mid = Offset((stroke[i].x + stroke[i + 1].x) * 0.5f, (stroke[i].y + stroke[i + 1].y) * 0.5f)
                        quadraticTo(stroke[i].x, stroke[i].y, mid.x, mid.y)
                        i++
                    }
                    lineTo(stroke.last().x, stroke.last().y)
                }
                drawPath(
                    path = path,
                    color = strokeColor,
                    style = Stroke(width = 2.6.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round),
                )
            }
        }
    }
}
