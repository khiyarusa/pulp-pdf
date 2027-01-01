@file:OptIn(androidx.compose.animation.ExperimentalSharedTransitionApi::class)

package dev.pumpkinlabs.pulp.feature.reader

import androidx.compose.animation.AnimatedVisibilityScope
import androidx.compose.animation.SharedTransitionScope
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.pumpkinlabs.pulp.core.common.model.PageSizePt
import dev.pumpkinlabs.pulp.core.rust.AnnotationRecord
import dev.pumpkinlabs.pulp.core.rust.StrokePointRecord
import dev.pumpkinlabs.pulp.core.ui.i18n.PulpStrings
import dev.pumpkinlabs.pulp.core.ui.motion.LocalReduceMotion
import dev.pumpkinlabs.pulp.core.ui.theme.ReadingPalette
import kotlin.math.roundToInt

/**
 * One page sheet in the reader: renders the PDF page bitmap (bounded cache), applies the
 * animated comfort filter, draws persisted annotations (including legacy PLPA v1 ink decoded by
 * the Rust core), and captures pen strokes when pen mode is on.
 */
@Composable
fun ReaderPage(
    page: Int,
    initialPageSize: PageSizePt,
    state: ReaderUiState,
    viewModel: ReaderViewModel,
    strings: PulpStrings,
    palette: ReadingPalette,
    colorFilter: ColorFilter?,
    renderWidthPx: Float,
    continuous: Boolean,
    sharedTransitionScope: SharedTransitionScope?,
    animatedVisibilityScope: AnimatedVisibilityScope?,
    modifier: Modifier = Modifier,
) {
    val density = LocalDensity.current
    // The page's own size is resolved lazily off the main thread (cached after the first lookup).
    val pageSize by produceState(initialValue = initialPageSize, key1 = page) {
        value = viewModel.pageSizeFor(page)
    }
    val targetWidth = renderWidthPx.roundToInt()
    val bitmap by produceState<ImageBitmap?>(
        initialValue = viewModel.cachedPage(page, targetWidth)?.asImageBitmap(),
        key1 = page,
        key2 = targetWidth,
        key3 = state.pageCount,
    ) {
        value = viewModel.renderPage(page, targetWidth)?.asImageBitmap()
    }
    val pageAnnotations = remember(state.annotations, page) {
        state.annotations.filter { it.pageIndex == page }.sortedBy { it.zIndex }
    }
    val livePoints = remember(page) { mutableStateListOf<StrokePointRecord>() }

    BoxWithConstraints(modifier = if (continuous) modifier.fillMaxWidth() else modifier.fillMaxSize()) {
        val aspect = (pageSize.width / pageSize.height).coerceAtLeast(0.05f)
        val horizontalPadding: Dp = if (continuous) 12.dp else 10.dp
        val availableWidthPx = with(density) { (maxWidth - horizontalPadding * 2f).coerceAtLeast(1.dp).toPx() }
        val availableHeightPx = if (continuous) Float.MAX_VALUE else with(density) { (maxHeight - 20.dp).coerceAtLeast(1.dp).toPx() }
        val sheetWidthPx = if (continuous) availableWidthPx else minOf(availableWidthPx, availableHeightPx * aspect)
        val sheetHeightPx = sheetWidthPx / aspect
        val sheetWidthDp = with(density) { sheetWidthPx.toDp() }
        val sheetHeightDp = with(density) { sheetHeightPx.toDp() }

        Box(
            modifier = if (continuous) Modifier.fillMaxWidth() else Modifier.fillMaxSize(),
            contentAlignment = Alignment.Center,
        ) {
            val shape = RoundedCornerShape(if (palette.isDark) 8.dp else 12.dp)
            var sheetModifier = Modifier
                .size(sheetWidthDp, sheetHeightDp)
                .shadow(
                    elevation = if (palette.isDark) 4.dp else 14.dp,
                    shape = shape,
                    ambientColor = palette.sheetShadow,
                    spotColor = palette.sheetShadow,
                )
                .clip(shape)
                .background(palette.sheet)
            if (sharedTransitionScope != null && animatedVisibilityScope != null && page == state.currentPage) {
                sheetModifier = with(sharedTransitionScope) {
                    sheetModifier.sharedElement(
                        sharedContentState = rememberSharedContentState(key = "cover-${state.document?.id ?: "doc"}"),
                        animatedVisibilityScope = animatedVisibilityScope,
                    )
                }
            }
            if (state.penMode) {
                sheetModifier = sheetModifier
                    .testTag("draw_surface_$page")
                    .pointerInput(page, sheetWidthPx, sheetHeightPx, pageSize) {
                        if (sheetWidthPx <= 0f || sheetHeightPx <= 0f) return@pointerInput
                        fun toPoint(position: Offset, pressure: Float): StrokePointRecord = StrokePointRecord(
                            x = (position.x / sheetWidthPx * pageSize.width).coerceIn(0f, pageSize.width),
                            y = (position.y / sheetHeightPx * pageSize.height).coerceIn(0f, pageSize.height),
                            pressure = pressure.coerceIn(0.05f, 1f),
                            tilt = 0f,
                            timestampMs = System.currentTimeMillis(),
                        )
                        detectDragGestures(
                            onDragStart = { start ->
                                livePoints.clear()
                                livePoints.add(toPoint(start, 0.55f))
                            },
                            onDrag = { change, _ ->
                                change.consume()
                                livePoints.add(toPoint(change.position, change.pressure))
                            },
                            onDragEnd = {
                                if (livePoints.size >= 2) viewModel.addStroke(page, livePoints.toList())
                                livePoints.clear()
                            },
                            onDragCancel = { livePoints.clear() },
                        )
                    }
            }
            Box(modifier = sheetModifier) {
                if (bitmap != null) {
                    Image(
                        bitmap = bitmap!!,
                        contentDescription = strings.pageContentDescription(page + 1, state.pageCount),
                        modifier = Modifier.fillMaxSize(),
                        contentScale = ContentScale.Fit,
                        colorFilter = colorFilter,
                    )
                } else {
                    PageSkeleton(palette = palette, label = strings.readerLoading)
                }
                Canvas(
                    modifier = Modifier
                        .fillMaxSize()
                        .semantics { contentDescription = strings.pageContentDescription(page + 1, state.pageCount) },
                ) {
                    drawAnnotations(pageAnnotations, pageSize)
                    if (state.penMode && livePoints.size >= 2) {
                        drawStroke(
                            points = livePoints,
                            sx = size.width / pageSize.width,
                            sy = size.height / pageSize.height,
                            color = Color(state.penColorArgb.toInt()).copy(alpha = 0.92f),
                            widthPx = state.penWidthPt * (size.width / pageSize.width),
                            pressureEnabled = true,
                        )
                    }
                }
                if (state.bookmarks.contains(page)) {
                    BookmarkRibbon(
                        modifier = Modifier.align(Alignment.TopEnd).padding(top = 0.dp, end = 12.dp),
                        color = palette.accent,
                    )
                }
            }
        }
    }
}

@Composable
private fun PageSkeleton(palette: ReadingPalette, label: String) {
    val reduce = LocalReduceMotion.current
    val alpha = if (reduce) null else rememberInfiniteTransition(label = "skeleton").animateFloat(
        initialValue = 0.35f,
        targetValue = 0.75f,
        animationSpec = infiniteRepeatable(tween(900, easing = LinearEasing), RepeatMode.Reverse),
        label = "skeletonAlpha",
    )
    Box(modifier = Modifier.fillMaxSize().background(palette.sheet), contentAlignment = Alignment.Center) {
        Text(
            text = label,
            color = palette.inkMuted.copy(alpha = alpha?.value ?: 0.55f),
            fontSize = 13.sp,
        )
    }
}

@Composable
private fun BookmarkRibbon(modifier: Modifier = Modifier, color: Color) {
    Canvas(modifier = modifier.size(18.dp, 30.dp)) {
        val w = size.width
        val h = size.height
        val path = Path().apply {
            moveTo(0f, 0f)
            lineTo(w, 0f)
            lineTo(w, h)
            lineTo(w / 2f, h * 0.74f)
            lineTo(0f, h)
            close()
        }
        drawPath(path, color)
    }
}

private fun DrawScope.drawAnnotations(annotations: List<AnnotationRecord>, pageSize: PageSizePt) {
    val sx = size.width / pageSize.width
    val sy = size.height / pageSize.height
    for (annotation in annotations) {
        val color = Color(annotation.style.colorArgb.toInt())
        when (annotation.typeOrdinal) {
            1 -> drawHighlightRects(annotation, color, sx, sy)
            2 -> drawStroke(
                points = annotation.points,
                sx = sx,
                sy = sy,
                color = color.copy(alpha = (color.alpha * annotation.style.alpha * 0.42f).coerceIn(0.08f, 1f)),
                widthPx = annotation.style.widthPt.coerceAtLeast(8f) * sx,
                pressureEnabled = false,
            )
            else -> drawStroke(
                points = annotation.points,
                sx = sx,
                sy = sy,
                color = color.copy(alpha = (color.alpha * annotation.style.alpha).coerceIn(0.05f, 1f)),
                widthPx = annotation.style.widthPt.coerceAtLeast(0.4f) * sx,
                pressureEnabled = annotation.style.pressureEnabled,
            )
        }
    }
}

private fun DrawScope.drawHighlightRects(annotation: AnnotationRecord, color: Color, sx: Float, sy: Float) {
    val fill = color.copy(alpha = (color.alpha * annotation.style.alpha * 0.35f).coerceIn(0.08f, 1f))
    for (rect in annotation.rects) {
        val left = rect.left * sx
        val top = rect.top * sy
        val right = rect.right * sx
        val bottom = rect.bottom * sy
        drawRoundRect(
            color = fill,
            topLeft = Offset(left, top),
            size = androidx.compose.ui.geometry.Size((right - left).coerceAtLeast(1f), (bottom - top).coerceAtLeast(1f)),
            cornerRadius = androidx.compose.ui.geometry.CornerRadius(3f * sx, 3f * sx),
        )
    }
}

private fun DrawScope.drawStroke(
    points: List<StrokePointRecord>,
    sx: Float,
    sy: Float,
    color: Color,
    widthPx: Float,
    pressureEnabled: Boolean,
) {
    if (points.isEmpty()) return
    if (points.size == 1) {
        val p = points[0]
        drawCircle(color, radius = (widthPx * 0.5f).coerceAtLeast(1f), center = Offset(p.x * sx, p.y * sy))
        return
    }
    val avgPressure = if (pressureEnabled) points.map { it.pressure }.average().toFloat().coerceIn(0.35f, 1f) else 1f
    val strokeWidth = (widthPx * (0.55f + 0.45f * avgPressure)).coerceAtLeast(1.1f)
    val path = Path()
    val first = points[0]
    path.moveTo(first.x * sx, first.y * sy)
    for (i in 1 until points.size) {
        val prev = points[i - 1]
        val cur = points[i]
        val midX = ((prev.x + cur.x) / 2f) * sx
        val midY = ((prev.y + cur.y) / 2f) * sy
        path.quadraticTo(prev.x * sx, prev.y * sy, midX, midY)
    }
    val last = points.last()
    path.lineTo(last.x * sx, last.y * sy)
    drawPath(
        path = path,
        color = color,
        style = Stroke(width = strokeWidth, cap = StrokeCap.Round, join = StrokeJoin.Round),
    )
}
