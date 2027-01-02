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
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.awaitLongPressOrCancellation
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.pumpkinlabs.pulp.core.common.model.AnnotationType
import dev.pumpkinlabs.pulp.core.common.model.PageSizePt
import dev.pumpkinlabs.pulp.core.rust.AnnotationRecord
import dev.pumpkinlabs.pulp.core.rust.PulpCore
import dev.pumpkinlabs.pulp.core.rust.StrokePointRecord
import dev.pumpkinlabs.pulp.core.ui.i18n.PulpStrings
import dev.pumpkinlabs.pulp.core.ui.motion.LocalReduceMotion
import dev.pumpkinlabs.pulp.core.ui.theme.ReadingPalette
import kotlin.math.max
import kotlin.math.roundToInt

/**
 * One page sheet in the reader: renders the PDF page bitmap (bounded cache), applies the
 * animated comfort filter, draws persisted annotations (including legacy PLPA v1 ink decoded by
 * the Rust core), and captures pen/highlighter/shape/eraser/selection gestures per active tool.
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
    onRequestNote: (page: Int, x: Float, y: Float, existingId: String?, initialText: String) -> Unit,
    modifier: Modifier = Modifier,
) {
    val density = LocalDensity.current
    val textMeasurer = rememberTextMeasurer()
    // The page's own size is resolved lazily off the main thread (cached after the first lookup).
    val pageSize by produceState(initialValue = initialPageSize, key1 = page, key2 = state.sizeRevision) {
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
    var shapeDraft by remember(page) { mutableStateOf<Pair<Offset, Offset>?>(null) }
    var dragOffset by remember(page) { mutableStateOf(Offset.Zero) }
    val tool = state.tool

    val rotation = state.rotationSteps and 3
    val rotated = rotation % 2 == 1
    BoxWithConstraints(modifier = if (continuous) modifier.fillMaxWidth() else modifier.fillMaxSize()) {
        // The sheet takes the displayed (possibly rotated) aspect; the unrotated page content is laid
        // out inside it and turned with a graphics layer, so gestures and annotation coordinates stay
        // in the page's own coordinate space.
        val pageAspect = (pageSize.width / pageSize.height).coerceAtLeast(0.05f)
        val aspect = if (rotated) 1f / pageAspect else pageAspect
        val horizontalPadding: Dp = if (continuous) 12.dp else 10.dp
        val availableWidthPx = with(density) { (maxWidth - horizontalPadding * 2f).coerceAtLeast(1.dp).toPx() }
        val availableHeightPx = if (continuous) Float.MAX_VALUE else with(density) { (maxHeight - 20.dp).coerceAtLeast(1.dp).toPx() }
        val sheetWidthPx = if (continuous) availableWidthPx else minOf(availableWidthPx, availableHeightPx * aspect)
        val sheetHeightPx = sheetWidthPx / aspect
        val sheetWidthDp = with(density) { sheetWidthPx.toDp() }
        val sheetHeightDp = with(density) { sheetHeightPx.toDp() }
        val contentWidthPx = if (rotated) sheetHeightPx else sheetWidthPx
        val contentHeightPx = if (rotated) sheetWidthPx else sheetHeightPx
        val contentWidthDp = with(density) { contentWidthPx.toDp() }
        val contentHeightDp = with(density) { contentHeightPx.toDp() }
        val scaleX = contentWidthPx / pageSize.width
        val scaleY = contentHeightPx / pageSize.height

        fun toPagePoint(position: Offset, pressure: Float): StrokePointRecord = StrokePointRecord(
            x = (position.x / contentWidthPx * pageSize.width).coerceIn(0f, pageSize.width),
            y = (position.y / contentHeightPx * pageSize.height).coerceIn(0f, pageSize.height),
            pressure = pressure.coerceIn(0.05f, 1f),
            tilt = 0f,
            timestampMs = System.currentTimeMillis(),
        )

        Box(
            modifier = if (continuous) Modifier.fillMaxWidth() else Modifier.fillMaxSize(),
            contentAlignment = Alignment.Center,
        ) {
            val shape = RoundedCornerShape(if (palette.isDark) 8.dp else 12.dp)
            var sheetModifier = Modifier
                .size(sheetWidthDp, sheetHeightDp)
                .shadow(
                    elevation = if (palette.isDark) 2.dp else 6.dp,
                    shape = shape,
                    ambientColor = palette.sheetShadow,
                    spotColor = palette.sheetShadow,
                )
                .clip(shape)
                .background(palette.sheet)
                .border(1.dp, palette.sheetShadow.copy(alpha = 0.35f), shape)
            if (sharedTransitionScope != null && animatedVisibilityScope != null && page == state.currentPage) {
                sheetModifier = with(sharedTransitionScope) {
                    sheetModifier.sharedElement(
                        sharedContentState = rememberSharedContentState(key = "cover-${state.document?.id ?: "doc"}"),
                        animatedVisibilityScope = animatedVisibilityScope,
                    )
                }
            }

            // Gesture layer: one pointerInput per tool, keyed on everything it captures.
            val gestureModifier = when (tool) {
                AnnotationTool.PEN, AnnotationTool.HIGHLIGHTER -> Modifier
                    .testTag("draw_surface_$page")
                    .pointerInput(page, contentWidthPx, contentHeightPx, pageSize, tool) {
                        if (contentWidthPx <= 0f || contentHeightPx <= 0f) return@pointerInput
                        detectDragGestures(
                            onDragStart = { start ->
                                livePoints.clear()
                                livePoints.add(toPagePoint(start, 0.55f))
                            },
                            onDrag = { change, _ ->
                                change.consume()
                                livePoints.add(toPagePoint(change.position, change.pressure))
                            },
                            onDragEnd = {
                                if (livePoints.size >= 2) viewModel.addStroke(page, livePoints.toList())
                                livePoints.clear()
                            },
                            onDragCancel = { livePoints.clear() },
                        )
                    }
                AnnotationTool.ERASER -> Modifier
                    .testTag("erase_surface_$page")
                    .pointerInput(page, contentWidthPx, contentHeightPx, pageSize) {
                        if (contentWidthPx <= 0f || contentHeightPx <= 0f) return@pointerInput
                        val path = ArrayList<StrokePointRecord>()
                        detectDragGestures(
                            onDragStart = { start ->
                                path.clear()
                                path.add(toPagePoint(start, 1f))
                                livePoints.clear()
                                livePoints.add(toPagePoint(start, 1f))
                            },
                            onDrag = { change, _ ->
                                change.consume()
                                val point = toPagePoint(change.position, 1f)
                                val last = path.lastOrNull()
                                if (last == null || kotlin.math.hypot(point.x - last.x, point.y - last.y) > 2f) {
                                    path.add(point)
                                }
                                livePoints.clear()
                                livePoints.add(point)
                            },
                            onDragEnd = {
                                if (path.isNotEmpty()) {
                                    viewModel.eraseAlong(page, path.toList(), state.penWidthPt * 1.6f + 5f)
                                }
                                path.clear()
                                livePoints.clear()
                            },
                            onDragCancel = {
                                path.clear()
                                livePoints.clear()
                            },
                        )
                    }
                AnnotationTool.SHAPES -> Modifier
                    .testTag("shape_surface_$page")
                    .pointerInput(page, contentWidthPx, contentHeightPx, pageSize) {
                        if (contentWidthPx <= 0f || contentHeightPx <= 0f) return@pointerInput
                        var start = Offset.Zero
                        detectDragGestures(
                            onDragStart = { pos ->
                                start = pos
                                shapeDraft = pos to pos
                            },
                            onDrag = { change, _ ->
                                change.consume()
                                shapeDraft = start to change.position
                            },
                            onDragEnd = {
                                val draft = shapeDraft
                                shapeDraft = null
                                if (draft != null) {
                                    val a = draft.first
                                    val b = draft.second
                                    if ((b - a).getDistance() > 6f) {
                                        viewModel.addShape(page, toPagePoint(a, 1f), toPagePoint(b, 1f))
                                    }
                                }
                            },
                            onDragCancel = { shapeDraft = null },
                        )
                    }
                AnnotationTool.TEXT -> Modifier
                    .testTag("note_surface_$page")
                    .pointerInput(page, contentWidthPx, contentHeightPx, pageSize) {
                        if (contentWidthPx <= 0f || contentHeightPx <= 0f) return@pointerInput
                        detectTapGestures { pos ->
                            val point = toPagePoint(pos, 1f)
                            onRequestNote(page, point.x, point.y, null, "")
                        }
                    }
                AnnotationTool.SELECT -> Modifier
                    .testTag("select_surface_$page")
                    .pointerInput(page, contentWidthPx, contentHeightPx, pageSize, pageAnnotations, state.selectedId) {
                        if (contentWidthPx <= 0f || contentHeightPx <= 0f) return@pointerInput
                        val touchSlop = viewConfiguration.touchSlop
                        awaitEachGesture {
                            val down = awaitFirstDown(requireUnconsumed = false)
                            val startPoint = toPagePoint(down.position, 1f)
                            val hit = pageAnnotations.asReversed().firstOrNull { annotation ->
                                runCatching { PulpCore.hitTest(annotation, startPoint.x, startPoint.y, 7f) }.getOrDefault(false)
                            }
                            if (hit == null) {
                                if (state.selectedId != null) viewModel.select(null)
                                val longPress = awaitLongPressOrCancellation(down.id)
                                if (longPress != null) {
                                    viewModel.selectTextAt(page, startPoint.x, startPoint.y)
                                }
                                return@awaitEachGesture
                            }
                            viewModel.select(hit.id)
                            var total = Offset.Zero
                            var dragging = false
                            while (true) {
                                val event = awaitPointerEvent()
                                val change = event.changes.firstOrNull { it.id == down.id } ?: break
                                if (!change.pressed) break
                                val delta = change.position - change.previousPosition
                                if (delta != Offset.Zero) {
                                    total += delta
                                    if (!dragging && total.getDistance() > touchSlop) dragging = true
                                    if (dragging) {
                                        change.consume()
                                        dragOffset = total
                                    }
                                }
                            }
                            if (dragging) {
                                viewModel.moveAnnotation(hit.id, total.x / scaleX, total.y / scaleY)
                            }
                            dragOffset = Offset.Zero
                        }
                    }
            }
            Box(modifier = sheetModifier, contentAlignment = Alignment.Center) {
              Box(
                  modifier = Modifier
                      .requiredSize(contentWidthDp, contentHeightDp)
                      .graphicsLayer { rotationZ = rotation * 90f }
                      .then(gestureModifier),
              ) {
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
                    val selectedId = state.selectedId
                    for (annotation in pageAnnotations) {
                        val moved = if (annotation.id == selectedId && dragOffset != Offset.Zero) dragOffset else Offset.Zero
                        drawAnnotationRecord(
                            annotation = annotation,
                            sx = scaleX,
                            sy = scaleY,
                            offsetPx = moved,
                            textMeasurer = textMeasurer,
                            palette = palette,
                        )
                    }
                    if (selectedId != null) {
                        val selected = pageAnnotations.firstOrNull { it.id == selectedId }
                        if (selected != null) {
                            val bounds = annotationBoundsRect(selected)
                            drawSelectionFrame(
                                rect = bounds.translate(dragOffset.x / scaleX, dragOffset.y / scaleY),
                                sx = scaleX,
                                sy = scaleY,
                                color = Color(state.penColorArgb.toInt()).copy(alpha = 0.95f),
                            )
                        }
                    }
                    val selection = state.textSelection
                    if (selection != null && selection.pageIndex == page) {
                        for (rect in selection.rects) {
                            if (rect.size < 4) continue
                            val left = rect[0] * scaleX
                            val top = rect[1] * scaleY
                            val right = rect[2] * scaleX
                            val bottom = rect[3] * scaleY
                            val width = (right - left).coerceAtLeast(0f)
                            val height = (bottom - top).coerceAtLeast(0f)
                            if (width > 0f && height > 0f) {
                                val boxSize = Size(width, height)
                                val topLeft = Offset(left, top)
                                drawRect(color = palette.accent.copy(alpha = 0.30f), topLeft = topLeft, size = boxSize)
                                drawRect(
                                    color = palette.accent.copy(alpha = 0.9f),
                                    topLeft = topLeft,
                                    size = boxSize,
                                    style = Stroke(width = 1.2f),
                                )
                            }
                        }
                    }
                    val searchHit = state.searchHighlight
                    if (searchHit != null && searchHit.pageIndex == page) {
                        val bounds = searchHit.bounds
                        var cursor = 0
                        while (cursor + 3 < bounds.size) {
                            val left = bounds[cursor] * scaleX
                            val top = bounds[cursor + 1] * scaleY
                            val right = bounds[cursor + 2] * scaleX
                            val bottom = bounds[cursor + 3] * scaleY
                            val width = (right - left).coerceAtLeast(0f)
                            val height = (bottom - top).coerceAtLeast(0f)
                            if (width > 0f && height > 0f) {
                                val boxSize = Size(width, height)
                                val topLeft = Offset(left, top)
                                drawRect(color = palette.accent.copy(alpha = 0.28f), topLeft = topLeft, size = boxSize)
                                drawRect(
                                    color = palette.accent.copy(alpha = 0.9f),
                                    topLeft = topLeft,
                                    size = boxSize,
                                    style = Stroke(width = 1.4f),
                                )
                            }
                            cursor += 4
                        }
                    }
                    // Live previews
                    if (livePoints.size >= 2 && (tool == AnnotationTool.PEN || tool == AnnotationTool.HIGHLIGHTER)) {
                        val highlighter = tool == AnnotationTool.HIGHLIGHTER
                        val pen = state.penStyle
                        val baseColor = Color(state.penColorArgb.toInt())
                        val widthPx = state.penWidthPt * (if (highlighter) HighlighterProfile.WIDTH_FACTOR else pen.widthFactor) * scaleX
                        drawInkStroke(
                            points = livePoints,
                            sx = scaleX,
                            sy = scaleY,
                            color = if (highlighter) baseColor.copy(alpha = HighlighterProfile.ALPHA) else baseColor.copy(alpha = pen.alpha),
                            widthPx = widthPx,
                            pressureEnabled = if (highlighter) false else pen.pressure,
                            taper = if (highlighter) false else pen.taper,
                            textured = !highlighter && pen.texture != dev.pumpkinlabs.pulp.core.common.model.BrushTexture.SMOOTH,
                        )
                    }
                    if (livePoints.isNotEmpty() && tool == AnnotationTool.ERASER) {
                        val point = livePoints.last()
                        val radiusPx = (state.penWidthPt * 1.6f + 5f) * scaleX
                        drawCircle(
                            color = palette.accent.copy(alpha = 0.25f),
                            radius = radiusPx,
                            center = Offset(point.x * scaleX, point.y * scaleY),
                        )
                        drawCircle(
                            color = palette.accent.copy(alpha = 0.8f),
                            radius = radiusPx,
                            center = Offset(point.x * scaleX, point.y * scaleY),
                            style = Stroke(width = 1.6f),
                        )
                    }
                    val draft = shapeDraft
                    if (draft != null && tool == AnnotationTool.SHAPES) {
                        drawShapeDraft(
                            kind = state.shapeKind.type,
                            start = draft.first,
                            end = draft.second,
                            sx = scaleX,
                            sy = scaleY,
                            color = Color(state.penColorArgb.toInt()),
                            widthPx = state.penWidthPt * scaleX,
                        )
                    }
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

private fun DrawScope.drawAnnotationRecord(
    annotation: AnnotationRecord,
    sx: Float,
    sy: Float,
    offsetPx: Offset = Offset.Zero,
    textMeasurer: TextMeasurer? = null,
    palette: ReadingPalette? = null,
) {
    val type = annotation.typeOrdinal
    if (type == AnnotationType.STICKY_NOTE.ordinal || type == AnnotationType.TEXT_BOX.ordinal) {
        drawTextNote(annotation, sx, sy, offsetPx, textMeasurer, palette)
        return
    }
    if (type == AnnotationType.INK.ordinal || type == AnnotationType.HIGHLIGHT_FREEFORM.ordinal || type == AnnotationType.SPRAY.ordinal || type == AnnotationType.SIGNATURE.ordinal) {
        val color = Color(annotation.style.colorArgb.toInt())
        val highlighter = type == AnnotationType.HIGHLIGHT_FREEFORM.ordinal
        val widthPx = annotation.style.widthPt.coerceAtLeast(0.4f) * sx
        val moved = if (offsetPx == Offset.Zero) annotation.points else annotation.points.map {
            StrokePointRecord(it.x + offsetPx.x / sx, it.y + offsetPx.y / sy, it.pressure, it.tilt, it.timestampMs)
        }
        drawInkStroke(
            points = moved,
            sx = sx,
            sy = sy,
            color = color.copy(alpha = (color.alpha * annotation.style.alpha).coerceIn(if (highlighter) 0.06f else 0.05f, 1f)),
            widthPx = widthPx,
            pressureEnabled = annotation.style.pressureEnabled && !highlighter,
            taper = annotation.style.taper && !highlighter,
            textured = annotation.style.textureOrdinal != 0 && !highlighter,
            seed = annotation.style.seed,
        )
        return
    }
    if (offsetPx == Offset.Zero) {
        drawShapeRecord(annotation, sx, sy)
    } else {
        val moved = annotation.copy(
            points = annotation.points.map { StrokePointRecord(it.x + offsetPx.x / sx, it.y + offsetPx.y / sy, it.pressure, it.tilt, it.timestampMs) },
            rects = annotation.rects.map {
                dev.pumpkinlabs.pulp.core.rust.PageRectRecord(
                    it.left + offsetPx.x / sx,
                    it.top + offsetPx.y / sy,
                    it.right + offsetPx.x / sx,
                    it.bottom + offsetPx.y / sy,
                )
            },
        )
        drawShapeRecord(moved, sx, sy)
    }
}

private fun DrawScope.drawTextNote(
    annotation: AnnotationRecord,
    sx: Float,
    sy: Float,
    offsetPx: Offset,
    textMeasurer: TextMeasurer?,
    palette: ReadingPalette?,
) {
    val rect = annotation.rects.firstOrNull() ?: return
    val left = rect.left * sx + offsetPx.x
    val top = rect.top * sy + offsetPx.y
    val width = (rect.right - rect.left) * sx
    val height = (rect.bottom - rect.top) * sy
    if (width <= 0f || height <= 0f) return
    val accent = Color(annotation.style.colorArgb.toInt())
    val fill = annotation.style.fillColorArgb?.let { Color(it.toInt()) } ?: accent.copy(alpha = 0.18f)
    val corner = CornerRadius(minOf(width, height) * 0.12f)
    drawRoundRect(fill, Offset(left, top), Size(width, height), corner)
    drawRoundRect(accent.copy(alpha = 0.85f), Offset(left, top), Size(width, height), corner, style = Stroke(width = 2f))
    drawRoundRect(accent, Offset(left, top), Size(5f * sx / 1.7f, height), CornerRadius(2f))
    val measurer = textMeasurer ?: return
    // fontSizePt is in page points; sx converts to pixels, then pixels back to sp for the measurer.
    val fontSizePx = (annotation.style.fontSizePt * sx).coerceIn(9f, 48f)
    val fontSize = (fontSizePx / density).sp
    val layout = measurer.measure(
        text = annotation.text,
        style = TextStyle(
            color = palette?.ink ?: Color(0xFF241A10),
            fontSize = fontSize,
            fontWeight = FontWeight.Medium,
            lineHeight = fontSize * 1.45f,
        ),
        overflow = TextOverflow.Ellipsis,
        maxLines = max(1, (height / (fontSizePx * 1.45f)).toInt()),
        constraints = androidx.compose.ui.unit.Constraints(
            maxWidth = (width - 14f).coerceAtLeast(8f).roundToInt(),
            maxHeight = (height - 8f).coerceAtLeast(8f).roundToInt(),
        ),
    )
    drawText(layout, topLeft = Offset(left + 9f, top + 5f))
}

private fun DrawScope.drawShapeDraft(
    kind: AnnotationType,
    start: Offset,
    end: Offset,
    sx: Float,
    sy: Float,
    color: Color,
    widthPx: Float,
) {
    val width = widthPx.coerceAtLeast(1.2f)
    val stroke = Stroke(width = width, cap = StrokeCap.Round, join = StrokeJoin.Round)
    val rect = AnnotationGeometry.normalizedRect(start, end)
    val topLeft = Offset(rect.left, rect.top)
    val size = Size(rect.width, rect.height)
    when (kind) {
        AnnotationType.LINE -> drawLine(color, start, end, strokeWidth = width, cap = StrokeCap.Round)
        AnnotationType.ARROW -> {
            drawLine(color, start, end, strokeWidth = width, cap = StrokeCap.Round)
            val angle = kotlin.math.atan2(end.y - start.y, end.x - start.x)
            val length = max(width * 4.2f, 14f).coerceAtMost((end - start).getDistance() * 0.6f)
            val spread = 0.46f
            drawLine(color, end, Offset(end.x - length * kotlin.math.cos(angle - spread), end.y - length * kotlin.math.sin(angle - spread)), strokeWidth = width, cap = StrokeCap.Round)
            drawLine(color, end, Offset(end.x - length * kotlin.math.cos(angle + spread), end.y - length * kotlin.math.sin(angle + spread)), strokeWidth = width, cap = StrokeCap.Round)
        }
        AnnotationType.RECTANGLE -> drawRoundRect(color, topLeft, size, CornerRadius(0f), style = stroke)
        AnnotationType.ROUNDED_RECTANGLE -> drawRoundRect(color, topLeft, size, CornerRadius(minOf(size.width, size.height) * 0.16f), style = stroke)
        AnnotationType.ELLIPSE -> drawOval(color, topLeft, size, style = stroke)
        AnnotationType.TRIANGLE -> {
            val path = Path().apply {
                moveTo(rect.center.x, rect.top)
                lineTo(rect.right, rect.bottom)
                lineTo(rect.left, rect.bottom)
                close()
            }
            drawPath(path, color, style = stroke)
        }
        else -> Unit
    }
}
