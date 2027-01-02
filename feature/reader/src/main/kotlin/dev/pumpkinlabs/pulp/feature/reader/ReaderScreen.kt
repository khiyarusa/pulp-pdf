@file:OptIn(androidx.compose.animation.ExperimentalSharedTransitionApi::class)

package dev.pumpkinlabs.pulp.feature.reader

import android.app.Activity
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.ContextWrapper
import android.content.Intent
import android.content.pm.ActivityInfo
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.AnimatedVisibilityScope
import androidx.compose.animation.SharedTransitionScope
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculateCentroid
import androidx.compose.foundation.gestures.calculatePan
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.MenuDefaults
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.ColorMatrix
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChanged
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.FileProvider
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import dev.pumpkinlabs.pulp.core.common.EvidenceFlags
import dev.pumpkinlabs.pulp.core.common.model.AnnotationType
import dev.pumpkinlabs.pulp.core.common.model.OutlineNode
import dev.pumpkinlabs.pulp.core.data.PageFilterName
import dev.pumpkinlabs.pulp.core.data.ReaderThemeName
import dev.pumpkinlabs.pulp.core.ui.components.PageFilters
import dev.pumpkinlabs.pulp.core.ui.components.PulpIcon
import dev.pumpkinlabs.pulp.core.ui.components.PulpPill
import dev.pumpkinlabs.pulp.core.ui.components.PulpIconView
import dev.pumpkinlabs.pulp.core.ui.components.SpringPressBox
import dev.pumpkinlabs.pulp.core.ui.i18n.LocalPulpStrings
import dev.pumpkinlabs.pulp.core.ui.i18n.PulpStrings
import dev.pumpkinlabs.pulp.core.ui.motion.LocalReduceMotion
import dev.pumpkinlabs.pulp.core.ui.motion.PulpMotion
import dev.pumpkinlabs.pulp.core.ui.theme.LocalPulpColors
import dev.pumpkinlabs.pulp.core.ui.theme.ReadingPalette
import dev.pumpkinlabs.pulp.core.ui.theme.readingPalette
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.launch
import java.io.File
import kotlin.math.roundToInt

private val PEN_COLORS = listOf(
    0xFFE0661B, 0xFFC2456A, 0xFF6C4BD9, 0xFF1F7A6D, 0xFF241A10, 0xFF1D6FD8,
).map { it.toLong() }

private val PEN_WIDTHS = listOf(1.5f, 3f, 5.5f)

private const val ZOOM_STEP = 1.25f

@Composable
fun ReaderScreen(
    documentId: String,
    onBack: () -> Unit,
    initialPage: Int? = null,
    onOpenStudy: (() -> Unit)? = null,
    onOpenStudio: (() -> Unit)? = null,
    viewModel: ReaderViewModel = viewModel(key = "reader-$documentId", factory = ReaderViewModel.factory(documentId, initialPage)),
    sharedTransitionScope: SharedTransitionScope? = null,
    animatedVisibilityScope: AnimatedVisibilityScope? = null,
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val strings = LocalPulpStrings.current
    val palette = remember(state.readingTheme) { readingPalette(state.readingTheme) }
    val background by animateColorAsState(palette.background, animationSpec = tween(320), label = "readerBackground")

    val context = LocalContext.current
    val view = LocalView.current
    val activity = remember(context) { context.findActivity() }

    var paletteOpen by remember { mutableStateOf(false) }
    var menuOpen by remember { mutableStateOf(false) }
    var chromeVisible by remember { mutableStateOf(true) }
    var toast by remember { mutableStateOf<String?>(null) }
    var pendingNote by remember { mutableStateOf<PendingNote?>(null) }
    val bookmarkPulse = remember { Animatable(1f) }

    DisposableEffect(state.keepAwake) {
        view.keepScreenOn = state.keepAwake
        onDispose { view.keepScreenOn = false }
    }
    DisposableEffect(state.orientationLocked) {
        activity?.requestedOrientation =
            if (state.orientationLocked) ActivityInfo.SCREEN_ORIENTATION_PORTRAIT else ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
        onDispose {
            activity?.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
        }
    }

    BackHandler {
        when {
            pendingNote != null -> pendingNote = null
            menuOpen -> menuOpen = false
            state.searchOpen -> viewModel.closeSearch()
            state.pageJumpOpen -> viewModel.closePageJump()
            state.panel != ReaderPanel.NONE -> viewModel.closePanel()
            paletteOpen -> paletteOpen = false
            state.selectedId != null -> viewModel.select(null)
            state.annotationActive -> viewModel.setTool(AnnotationTool.SELECT)
            else -> onBack()
        }
    }

    LaunchedEffect(chromeVisible, state.annotationActive, paletteOpen, state.panel, state.currentPage, state.searchOpen) {
        if (chromeVisible && !state.annotationActive && !paletteOpen && state.panel == ReaderPanel.NONE && !state.searchOpen && !EvidenceFlags.pinReaderChrome) {
            delay(4200)
            chromeVisible = false
        }
    }
    LaunchedEffect(toast) {
        if (toast != null) {
            delay(1700)
            toast = null
        }
    }
    LaunchedEffect(state.corruptAnnotations) {
        if (state.corruptAnnotations > 0) {
            toast = strings.corruptAnnotationsSkipped(state.corruptAnnotations)
        }
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(background)
            .testTag("reader_root"),
    ) {
        val errorState = state.error
        when {
            errorState != null -> ReaderErrorState(
                error = errorState,
                strings = strings,
                palette = palette,
                onRetry = viewModel::retry,
                onBack = onBack,
            )
            state.passwordRequired -> PasswordState(
                wrong = state.passwordWrong,
                strings = strings,
                palette = palette,
                onUnlock = viewModel::unlock,
                onBack = onBack,
            )
            state.loading || state.document == null || state.pageCount == 0 -> ReaderLoadingState(strings, palette)
            else -> {
                val reduce = LocalReduceMotion.current
                val scope = rememberCoroutineScope()
                val pageCount = state.pageCount
                val initial = state.currentPage.coerceIn(0, pageCount - 1)
                val pagerState = rememberPagerState(initialPage = initial, pageCount = { pageCount })
                val listState = rememberLazyListState(initialFirstVisibleItemIndex = initial)
                val currentPage = if (state.pagedMode) pagerState.currentPage else listState.firstVisibleItemIndex
                val viewport = remember { mutableStateOf(Size.Zero) }
                var zoom by remember { mutableStateOf(viewModel.savedZoom()) }
                var sliderValue by remember { mutableFloatStateOf(currentPage.toFloat()) }

                LaunchedEffect(state.pagedMode) {
                    if (state.pagedMode) {
                        snapshotFlow { pagerState.currentPage }.distinctUntilChanged().collect { viewModel.setPage(it) }
                    }
                }
                LaunchedEffect(state.pagedMode) {
                    if (!state.pagedMode) {
                        snapshotFlow { listState.firstVisibleItemIndex }.distinctUntilChanged().collect { viewModel.setPage(it) }
                    }
                }
                LaunchedEffect(currentPage) {
                    sliderValue = currentPage.toFloat()
                }
                // Panel jumps, page input and bookmarks move the view model's page; follow it here.
                LaunchedEffect(state.currentPage, state.pagedMode) {
                    val target = state.currentPage.coerceIn(0, pageCount - 1)
                    if (state.pagedMode) {
                        if (pagerState.currentPage != target) pagerState.scrollToPage(target)
                    } else if (listState.firstVisibleItemIndex != target) {
                        listState.scrollToItem(target)
                    }
                }

                fun animateZoomTo(target: ZoomState) {
                    if (reduce) {
                        zoom = target
                        viewModel.rememberZoom(target)
                        return
                    }
                    scope.launch {
                        val start = zoom
                        val anim = Animatable(0f)
                        anim.animateTo(1f, tween(220)) {
                            zoom = ZoomState(
                                zoom = start.zoom + (target.zoom - start.zoom) * value,
                                offset = start.offset + (target.offset - start.offset) * value,
                            )
                        }
                        viewModel.rememberZoom(zoom)
                    }
                }

                fun zoomTo(targetZoom: Float, centroid: Offset) {
                    animateZoomTo(ZoomMath.zoomAround(zoom, targetZoom, centroid, viewport.value))
                }

                fun zoomBy(factor: Float) {
                    animateZoomTo(ZoomMath.stepZoom(zoom, factor, viewport.value))
                }

                fun toggleFitWidth() {
                    if (zoom.zoom > 1.05f) {
                        animateZoomTo(ZoomState())
                    } else {
                        val aspect = (state.pageSize.width / state.pageSize.height).coerceAtLeast(0.05f)
                        val target = ZoomMath.fitWidthZoom(viewport.value, aspect, 52f, 52f)
                        zoomTo(target, Offset(viewport.value.width / 2f, viewport.value.height / 2f))
                    }
                }

                val density = LocalDensity.current

                // Maps a tap in root coordinates to page points for links and selection clearing.
                fun rootToPagePoint(tap: Offset): Pair<Float, Float>? {
                    if (!state.pagedMode || state.rotationSteps % 4 != 0) return null
                    val vp = viewport.value
                    if (vp.width <= 0f || vp.height <= 0f) return null
                    val pageAspect = (state.pageSize.width / state.pageSize.height).coerceAtLeast(0.05f)
                    val pad = with(density) { 10.dp.toPx() }
                    val availableWidth = (vp.width - pad * 2f).coerceAtLeast(1f)
                    val availableHeight = (vp.height - pad * 2f).coerceAtLeast(1f)
                    val sheetWidth = minOf(availableWidth, availableHeight * pageAspect)
                    val sheetHeight = sheetWidth / pageAspect
                    val left = (vp.width - sheetWidth) / 2f
                    val top = (vp.height - sheetHeight) / 2f
                    val cx = vp.width / 2f
                    val cy = vp.height / 2f
                    val contentX = (tap.x - cx - zoom.offset.x) / zoom.zoom + cx
                    val contentY = (tap.y - cy - zoom.offset.y) / zoom.zoom + cy
                    val px = contentX - left
                    val py = contentY - top
                    if (px < 0f || py < 0f || px > sheetWidth || py > sheetHeight) return null
                    return (px / sheetWidth * state.pageSize.width) to (py / sheetHeight * state.pageSize.height)
                }

                // Smooth comfort-filter transition (colour matrix interpolation).
                var filterFrom by remember { mutableStateOf(state.pageFilter) }
                var filterTo by remember { mutableStateOf(state.pageFilter) }
                val filterProgress = remember { Animatable(1f) }
                LaunchedEffect(state.pageFilter) {
                    if (state.pageFilter != filterTo) {
                        filterFrom = filterTo
                        filterTo = state.pageFilter
                        filterProgress.snapTo(0f)
                        filterProgress.animateTo(1f, tween(260))
                    }
                }
                val filterMatrix = PageFilters.matrixFor(filterFrom, filterTo, filterProgress.value)
                val filterActive = filterFrom != PageFilterName.NORMAL || filterTo != PageFilterName.NORMAL
                val colorFilter = if (filterActive) ColorFilter.colorMatrix(ColorMatrix(filterMatrix)) else null
                // First page is rendered at the sheet's own pixel width (sharp on screen, fast to
                // produce); zooming in past 1.4x switches to a high-resolution re-render.
                val renderWidth = if (zoom.zoom > 1.4f) 2304f else (viewport.value.width * 1.0f).coerceIn(720f, 1440f)

                fun goToPage(target: Int) {
                    val page = target.coerceIn(0, pageCount - 1)
                    if (state.pagedMode) {
                        scope.launch { pagerState.animateScrollToPage(page) }
                    } else {
                        scope.launch { listState.animateScrollToItem(page) }
                    }
                }

                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .onSizeChanged { viewport.value = Size(it.width.toFloat(), it.height.toFloat()) }
                        .pointerInput(pageCount, state.tool) {
                            awaitEachGesture {
                                awaitFirstDown(requireUnconsumed = false)
                                while (true) {
                                    val event = awaitPointerEvent()
                                    val pressed = event.changes.count { it.pressed }
                                    if (pressed == 0) {
                                        viewModel.rememberZoom(zoom)
                                        break
                                    }
                                    if (state.tool == AnnotationTool.SELECT && (pressed >= 2 || zoom.zoom > 1.01f)) {
                                        val zoomChange = event.calculateZoom()
                                        val pan = event.calculatePan()
                                        val centroid = event.calculateCentroid(useCurrent = true)
                                        if (zoomChange != 1f || pan != Offset.Zero) {
                                            zoom = ZoomMath.transform(zoom, zoomChange, pan, centroid, viewport.value)
                                        }
                                        event.changes.forEach { if (it.positionChanged()) it.consume() }
                                    }
                                }
                            }
                        }
                        .pointerInput(state.tool) {
                            detectTapGestures(
                                onTap = { tap ->
                                    if (state.tool == AnnotationTool.SELECT && !state.annotationActive) {
                                        rootToPagePoint(tap)?.let { (px, py) ->
                                            viewModel.handlePageTap(currentPage, px, py)
                                        }
                                        if (!EvidenceFlags.pinReaderChrome) {
                                            chromeVisible = !chromeVisible
                                        }
                                    }
                                },
                                onDoubleTap = { tap ->
                                    if (state.tool == AnnotationTool.SELECT) {
                                        val target = ZoomMath.doubleTap(zoom, tap, viewport.value)
                                        animateZoomTo(target)
                                    }
                                },
                                onLongPress = { tap ->
                                    if (state.tool == AnnotationTool.SELECT && !state.annotationActive) {
                                        rootToPagePoint(tap)?.let { (px, py) ->
                                            viewModel.selectTextAt(currentPage, px, py)
                                        }
                                    }
                                },
                            )
                        },
                ) {
                    val scrollEnabled = !state.annotationActive && zoom.zoom <= 1.01f
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .clipToBounds()
                            .graphicsLayer {
                                scaleX = zoom.zoom
                                scaleY = zoom.zoom
                                translationX = zoom.offset.x
                                translationY = zoom.offset.y
                            },
                    ) {
                        if (state.pagedMode) {
                            HorizontalPager(
                                state = pagerState,
                                modifier = Modifier.fillMaxSize(),
                                userScrollEnabled = scrollEnabled,
                                beyondViewportPageCount = 1,
                                pageSpacing = 0.dp,
                            ) { page ->
                                ReaderPage(
                                    page = page,
                                    initialPageSize = if (page == currentPage) state.pageSize else (viewModel.cachedPageSize(page) ?: state.pageSize),
                                    state = state,
                                    viewModel = viewModel,
                                    strings = strings,
                                    palette = palette,
                                    colorFilter = colorFilter,
                                    renderWidthPx = renderWidth,
                                    continuous = false,
                                    sharedTransitionScope = sharedTransitionScope,
                                    animatedVisibilityScope = animatedVisibilityScope,
                                    onRequestNote = { notePage, x, y, existingId, initialText ->
                                        pendingNote = PendingNote(notePage, x, y, existingId, initialText)
                                    },
                                )
                            }
                        } else {
                            LazyColumn(
                                state = listState,
                                modifier = Modifier.fillMaxSize(),
                                userScrollEnabled = scrollEnabled,
                                contentPadding = PaddingValues(top = 86.dp, bottom = 110.dp),
                                verticalArrangement = Arrangement.spacedBy(14.dp),
                            ) {
                                items(pageCount) { page ->
                                    ReaderPage(
                                        page = page,
                                        initialPageSize = if (page == currentPage) state.pageSize else (viewModel.cachedPageSize(page) ?: state.pageSize),
                                        state = state,
                                        viewModel = viewModel,
                                        strings = strings,
                                        palette = palette,
                                        colorFilter = colorFilter,
                                        renderWidthPx = (viewport.value.width * 1.0f).coerceIn(720f, 1440f),
                                        continuous = true,
                                        sharedTransitionScope = sharedTransitionScope,
                                        animatedVisibilityScope = animatedVisibilityScope,
                                        onRequestNote = { notePage, x, y, existingId, initialText ->
                                            pendingNote = PendingNote(notePage, x, y, existingId, initialText)
                                        },
                                    )
                                }
                            }
                        }
                    }

                    // In-reader dimming overlay (independent of system brightness), under the chrome.
                    if (state.dimLevel > 0f) {
                        Box(modifier = Modifier.fillMaxSize().background(Color.Black.copy(alpha = state.dimLevel)))
                    }

                    // Zoom controls (right edge in LTR, left edge in RTL via CenterEnd)
                    AnimatedVisibility(
                        visible = (chromeVisible || state.annotationActive || paletteOpen) && state.tool == AnnotationTool.SELECT,
                        modifier = Modifier.align(Alignment.CenterEnd).padding(end = 8.dp),
                        enter = fadeIn(tween(180)) + slideInVertically(tween(220)) { 0 },
                        exit = fadeOut(tween(140)),
                    ) {
                        ZoomControls(
                            zoomPercent = (zoom.zoom * 100f).roundToInt(),
                            palette = palette,
                            strings = strings,
                            onZoomIn = { zoomBy(ZOOM_STEP) },
                            onZoomOut = { zoomBy(1f / ZOOM_STEP) },
                            onResetOrFit = { toggleFitWidth() },
                        )
                    }

                    // Floating top chrome
                    AnimatedVisibility(
                        visible = chromeVisible || state.annotationActive || paletteOpen,
                        modifier = Modifier.align(Alignment.TopCenter),
                        enter = slideInVertically(tween(320)) { -it } + fadeIn(tween(200)),
                        exit = slideOutVertically(tween(260)) { -it } + fadeOut(tween(180)),
                    ) {
                        ReaderTopBar(
                            state = state,
                            strings = strings,
                            palette = palette,
                            paletteOpen = paletteOpen,
                            menuOpen = menuOpen,
                            onMenu = { menuOpen = it },
                            bookmarkPulse = bookmarkPulse.value,
                            onBack = onBack,
                            onBookmark = {
                                val adding = !state.bookmarks.contains(currentPage)
                                viewModel.toggleBookmark()
                                toast = if (adding) strings.bookmarkAdded else strings.bookmarkRemoved
                                scope.launch {
                                    bookmarkPulse.snapTo(1.45f)
                                    bookmarkPulse.animateTo(1f, PulpMotion.pop)
                                }
                            },
                            onPen = {
                                paletteOpen = false
                                viewModel.setTool(if (state.annotationActive) AnnotationTool.SELECT else AnnotationTool.PEN)
                            },
                            onPalette = {
                                viewModel.setTool(AnnotationTool.SELECT)
                                paletteOpen = !paletteOpen
                            },
                            onMode = { viewModel.setPagedMode(!state.pagedMode) },
                            onSearch = { viewModel.openSearch() },
                            onStudy = onOpenStudy,
                            onStudio = onOpenStudio,
                            onOutline = { viewModel.openPanel(ReaderPanel.OUTLINE) },
                            onThumbs = { viewModel.openPanel(ReaderPanel.THUMBS) },
                            onBookmarks = { viewModel.openPanel(ReaderPanel.BOOKMARKS) },
                            onJump = { viewModel.openPageJump() },
                            onShare = {
                                scope.launch {
                                    val file = viewModel.shareCopy()
                                    if (file != null) shareDocument(context, file, strings.shareAction)
                                    else toast = strings.errorOpenFailed
                                }
                            },
                            onKeepAwake = { viewModel.toggleKeepAwake() },
                            onDim = { viewModel.toggleDim() },
                            onOrientation = { viewModel.toggleOrientationLock() },
                            onRotate = { viewModel.rotatePage() },
                        )
                    }

                    // Floating bottom chrome / tool dock / palette / selection bar
                    AnimatedVisibility(
                        visible = chromeVisible || state.annotationActive || paletteOpen || state.selectedId != null,
                        modifier = Modifier.align(Alignment.BottomCenter),
                        enter = slideInVertically(tween(320)) { it } + fadeIn(tween(200)),
                        exit = slideOutVertically(tween(260)) { it } + fadeOut(tween(180)),
                    ) {
                        Column(
                            modifier = Modifier
                                .navigationBarsPadding()
                                .padding(horizontal = 14.dp, vertical = 12.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            AnimatedVisibility(
                                visible = paletteOpen,
                                enter = scaleIn(initialScale = 0.86f) + fadeIn(tween(180)) + slideInVertically(tween(280)) { it / 3 },
                                exit = scaleOut(targetScale = 0.9f) + fadeOut(tween(140)),
                            ) {
                                PalettePanel(
                                    state = state,
                                    strings = strings,
                                    palette = palette,
                                    onTheme = viewModel::setTheme,
                                    onFilter = viewModel::setFilter,
                                )
                            }
                            if (state.annotationActive) {
                                ToolDock(
                                    state = state,
                                    strings = strings,
                                    palette = palette,
                                    onTool = viewModel::setTool,
                                    onPenStyle = viewModel::setPenStyle,
                                    onShape = viewModel::setShapeKind,
                                    onColor = viewModel::setPenColor,
                                    onWidth = viewModel::setPenWidth,
                                    onUndo = viewModel::undo,
                                    onRedo = viewModel::redo,
                                    onDone = { viewModel.setTool(AnnotationTool.SELECT) },
                                )
                            } else {
                                val selected = state.selectedAnnotation
                                if (selected != null) {
                                    SelectionBar(
                                        selected = selected,
                                        strings = strings,
                                        palette = palette,
                                        onEditNote = if (selected.typeOrdinal == AnnotationType.STICKY_NOTE.ordinal || selected.typeOrdinal == AnnotationType.TEXT_BOX.ordinal) {
                                            {
                                                val rect = selected.rects.firstOrNull()
                                                pendingNote = PendingNote(
                                                    page = selected.pageIndex,
                                                    x = rect?.left ?: 0f,
                                                    y = rect?.top ?: 0f,
                                                    existingId = selected.id,
                                                    initialText = selected.text,
                                                )
                                            }
                                        } else {
                                            null
                                        },
                                        onDelete = {
                                            viewModel.deleteAnnotation(selected.id)
                                            toast = strings.annotationDeleted
                                        },
                                        onDeselect = { viewModel.select(null) },
                                        onColor = { viewModel.restyleAnnotation(selected.id, colorArgb = it) },
                                        onWidth = { viewModel.restyleAnnotation(selected.id, widthPt = it) },
                                    )
                                }
                                ReaderBottomBar(
                                    currentPage = currentPage,
                                    pageCount = pageCount,
                                    sliderValue = sliderValue,
                                    strings = strings,
                                    palette = palette,
                                    onSlider = { sliderValue = it },
                                    onSliderDone = { goToPage(sliderValue.roundToInt()) },
                                    onPrev = { goToPage(currentPage - 1) },
                                    onNext = { goToPage(currentPage + 1) },
                                    onContents = { viewModel.openPanel(ReaderPanel.OUTLINE) },
                                    onJump = { viewModel.openPageJump() },
                                )
                            }
                        }
                    }

                    // Small toast above the bottom bar
                    AnimatedVisibility(
                        visible = toast != null,
                        modifier = Modifier
                            .align(Alignment.BottomCenter)
                            .navigationBarsPadding()
                            .padding(bottom = 128.dp),
                        enter = slideInVertically(tween(240)) { it / 2 } + fadeIn(tween(160)),
                        exit = slideOutVertically(tween(200)) { it / 2 } + fadeOut(tween(140)),
                    ) {
                        Box(
                            modifier = Modifier
                                .clip(RoundedCornerShape(999.dp))
                                .background(palette.chromeInk.copy(alpha = 0.92f))
                                .padding(horizontal = 16.dp, vertical = 9.dp),
                        ) {
                            Text(
                                text = toast.orEmpty(),
                                color = palette.chrome,
                                style = androidx.compose.material3.MaterialTheme.typography.labelMedium,
                            )
                        }
                    }

                    if (state.panel != ReaderPanel.NONE) {
                        ReaderPanelOverlay(
                            state = state,
                            strings = strings,
                            palette = palette,
                            viewModel = viewModel,
                            onDismiss = { viewModel.closePanel() },
                        )
                    }
                    if (state.pageJumpOpen) {
                        PageJumpDialog(
                            pageCount = pageCount,
                            currentPage = state.currentPage,
                            strings = strings,
                            palette = palette,
                            onGo = { viewModel.jumpToPage(it) },
                            onDismiss = { viewModel.closePageJump() },
                        )
                    }
                    if (state.searchOpen) {
                        ReaderSearchPanel(
                            state = state,
                            strings = strings,
                            palette = palette,
                            onQuery = viewModel::setSearchQuery,
                            onSelect = viewModel::selectSearchResult,
                            onDismiss = viewModel::closeSearch,
                        )
                    }
                    val selection = state.textSelection
                    if (selection != null) {
                        ReaderBar(
                            palette = palette,
                            modifier = Modifier
                                .align(Alignment.BottomCenter)
                                .navigationBarsPadding()
                                .padding(horizontal = 14.dp, vertical = 12.dp)
                                .fillMaxWidth()
                                .testTag("text_selection_bar"),
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth().padding(horizontal = 10.dp, vertical = 8.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                Text(
                                    text = selection.text.trim().replace(Regex("\\s+"), " ").take(80),
                                    style = androidx.compose.material3.MaterialTheme.typography.bodySmall,
                                    color = palette.chromeInk,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.weight(1f).testTag("text_selection_preview"),
                                )
                                ReaderChip(
                                    text = strings.copyAction,
                                    selected = true,
                                    onClick = {
                                        val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
                                        runCatching {
                                            clipboard?.setPrimaryClip(ClipData.newPlainText("Pulp", selection.text))
                                        }
                                        toast = strings.copiedToast
                                    },
                                    testTag = "text_selection_copy",
                                    palette = palette,
                                )
                                ReaderIconButton(
                                    icon = PulpIcon.CLOSE,
                                    contentDescription = strings.closeAction,
                                    testTag = "text_selection_close",
                                    palette = palette,
                                    onClick = { viewModel.clearTextSelection() },
                                    size = 34.dp,
                                )
                            }
                        }
                    }
                    val linkUri = state.linkUri
                    if (linkUri != null) {
                        Box(
                            modifier = Modifier
                                .fillMaxSize()
                                .background(Color.Black.copy(alpha = 0.42f))
                                .pointerInput(Unit) { detectTapGestures { viewModel.closeLinkDialog() } },
                            contentAlignment = Alignment.Center,
                        ) {
                            Column(
                                modifier = Modifier
                                    .padding(horizontal = 28.dp)
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(24.dp))
                                    .background(palette.chrome.copy(alpha = 1f))
                                    .pointerInput(Unit) { detectTapGestures { } }
                                    .padding(18.dp)
                                    .testTag("link_dialog"),
                                verticalArrangement = Arrangement.spacedBy(12.dp),
                            ) {
                                Text(
                                    text = strings.linkTitle,
                                    style = androidx.compose.material3.MaterialTheme.typography.titleMedium,
                                    color = palette.chromeInk,
                                )
                                Text(
                                    text = linkUri,
                                    style = androidx.compose.material3.MaterialTheme.typography.bodyMedium,
                                    color = palette.inkMuted,
                                    maxLines = 4,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.fillMaxWidth().testTag("link_uri"),
                                )
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                                ) {
                                    PulpPill(
                                        text = strings.copyAction,
                                        selected = true,
                                        onClick = {
                                            val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
                                            runCatching {
                                                clipboard?.setPrimaryClip(ClipData.newPlainText("Pulp", linkUri))
                                            }
                                            toast = strings.copiedToast
                                            viewModel.closeLinkDialog()
                                        },
                                        testTag = "link_copy",
                                        modifier = Modifier.weight(1f),
                                    )
                                    PulpPill(
                                        text = strings.closeAction,
                                        selected = false,
                                        onClick = viewModel::closeLinkDialog,
                                        testTag = "link_close",
                                        modifier = Modifier.weight(1f),
                                    )
                                }
                            }
                        }
                    }
                }

                pendingNote?.let { note ->
                    NoteDialog(
                        note = note,
                        strings = strings,
                        palette = palette,
                        onSave = { text ->
                            if (note.existingId != null) {
                                viewModel.updateNoteText(note.existingId, text)
                            } else {
                                viewModel.addNote(note.page, note.x, note.y, text)
                            }
                            pendingNote = null
                        },
                        onDismiss = { pendingNote = null },
                    )
                }
            }
        }
    }
}

@Composable
private fun ReaderBar(
    palette: ReadingPalette,
    modifier: Modifier = Modifier,
    content: @Composable () -> Unit,
) {
    val shape = RoundedCornerShape(24.dp)
    Box(
        modifier = modifier
            .clip(shape)
            .background(palette.chrome)
            .border(1.dp, palette.chromeInk.copy(alpha = 0.12f), shape),
    ) {
        content()
    }
}

@Composable
private fun ReaderIconButton(
    icon: PulpIcon,
    contentDescription: String,
    testTag: String,
    palette: ReadingPalette,
    onClick: () -> Unit,
    enabled: Boolean = true,
    active: Boolean = false,
    filled: Boolean = false,
    size: Dp = 40.dp,
    modifier: Modifier = Modifier,
) {
    SpringPressBox(
        onClick = onClick,
        contentDescription = contentDescription,
        testTag = testTag,
        enabled = enabled,
        modifier = modifier,
    ) {
        Box(
            modifier = Modifier
                .size(size)
                .clip(CircleShape)
                .background(if (active) palette.accent.copy(alpha = 0.2f) else Color.Transparent),
            contentAlignment = Alignment.Center,
        ) {
            PulpIconView(
                icon = icon,
                contentDescription = null,
                tint = when {
                    !enabled -> palette.chromeInk.copy(alpha = 0.3f)
                    active -> palette.accent
                    else -> palette.chromeInk
                },
                size = if (size >= 40.dp) 21.dp else 18.dp,
                filled = filled,
                strokeWidth = 2f,
            )
        }
    }
}

@Composable
private fun ReaderTopBar(
    state: ReaderUiState,
    strings: PulpStrings,
    palette: ReadingPalette,
    paletteOpen: Boolean,
    menuOpen: Boolean,
    onMenu: (Boolean) -> Unit,
    bookmarkPulse: Float,
    onBack: () -> Unit,
    onBookmark: () -> Unit,
    onPen: () -> Unit,
    onPalette: () -> Unit,
    onMode: () -> Unit,
    onSearch: () -> Unit,
    onStudy: (() -> Unit)? = null,
    onStudio: (() -> Unit)? = null,
    onOutline: () -> Unit,
    onThumbs: () -> Unit,
    onBookmarks: () -> Unit,
    onJump: () -> Unit,
    onShare: () -> Unit,
    onKeepAwake: () -> Unit,
    onDim: () -> Unit,
    onOrientation: () -> Unit,
    onRotate: () -> Unit,
) {
    val bookmarked = state.bookmarks.contains(state.currentPage)
    val accent = LocalPulpColors.current.pumpkin
    ReaderBar(
        palette = palette,
        modifier = Modifier
            .statusBarsPadding()
            .padding(horizontal = 12.dp, vertical = 8.dp)
            .fillMaxWidth(),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 4.dp, vertical = 5.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            ReaderIconButton(PulpIcon.BACK, strings.backAction, "reader_back", palette, onBack, size = 36.dp)
            Spacer(Modifier.width(2.dp))
            Column(modifier = Modifier.weight(1f).padding(horizontal = 4.dp)) {
                Text(
                    text = state.document?.title ?: "",
                    style = androidx.compose.material3.MaterialTheme.typography.titleSmall,
                    color = palette.chromeInk,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text = "${strings.pageIndicatorPrefix} ${strings.num(state.currentPage + 1)} ${strings.ofWord} ${strings.num(state.pageCount)}",
                    style = androidx.compose.material3.MaterialTheme.typography.labelSmall,
                    color = palette.inkMuted,
                )
            }
            Box(modifier = Modifier.graphicsLayer { scaleX = bookmarkPulse; scaleY = bookmarkPulse }) {
                ReaderIconButton(
                    icon = PulpIcon.BOOKMARK,
                    contentDescription = strings.bookmarkAction,
                    testTag = "bookmark_button",
                    palette = palette,
                    onClick = onBookmark,
                    active = bookmarked,
                    filled = bookmarked,
                    size = 36.dp,
                )
            }
            ReaderIconButton(
                icon = PulpIcon.PEN,
                contentDescription = strings.penAction,
                testTag = "pen_button",
                palette = palette,
                onClick = onPen,
                active = state.annotationActive,
                size = 36.dp,
            )
            ReaderIconButton(
                icon = PulpIcon.PALETTE,
                contentDescription = strings.paletteAction,
                testTag = "palette_button",
                palette = palette,
                onClick = onPalette,
                active = paletteOpen,
                size = 36.dp,
            )
            ReaderIconButton(
                icon = PulpIcon.SEARCH,
                contentDescription = strings.searchInDocument,
                testTag = "search_button",
                palette = palette,
                onClick = onSearch,
                active = state.searchOpen,
                size = 36.dp,
            )
            ReaderIconButton(
                icon = if (state.pagedMode) PulpIcon.SCROLL else PulpIcon.PAGED,
                contentDescription = if (state.pagedMode) strings.modeContinuous else strings.modePaged,
                testTag = "mode_button",
                palette = palette,
                onClick = onMode,
                size = 36.dp,
            )
            Box {
                ReaderIconButton(
                    icon = PulpIcon.MORE,
                    contentDescription = strings.moreActions,
                    testTag = "more_button",
                    palette = palette,
                    onClick = { onMenu(!menuOpen) },
                    active = menuOpen,
                    size = 36.dp,
                )
                DropdownMenu(
                    expanded = menuOpen,
                    onDismissRequest = { onMenu(false) },
                    shape = RoundedCornerShape(20.dp),
                    containerColor = palette.chrome.copy(alpha = 1f),
                    shadowElevation = 0.dp,
                    border = BorderStroke(1.dp, palette.chromeInk.copy(alpha = 0.12f)),
                ) {
                    DropdownMenuItem(
                        text = { Text(strings.outlineTitle) },
                        onClick = { onMenu(false); onOutline() },
                        modifier = Modifier.testTag("menu_outline"),
                        colors = MenuDefaults.itemColors(textColor = palette.chromeInk, trailingIconColor = palette.accent),
                    )
                    DropdownMenuItem(
                        text = { Text(strings.thumbnailsTitle) },
                        onClick = { onMenu(false); onThumbs() },
                        modifier = Modifier.testTag("menu_thumbs"),
                        colors = MenuDefaults.itemColors(textColor = palette.chromeInk, trailingIconColor = palette.accent),
                    )
                    DropdownMenuItem(
                        text = { Text(strings.bookmarksTitle) },
                        onClick = { onMenu(false); onBookmarks() },
                        modifier = Modifier.testTag("menu_bookmarks"),
                        colors = MenuDefaults.itemColors(textColor = palette.chromeInk, trailingIconColor = palette.accent),
                    )
                    DropdownMenuItem(
                        text = { Text(strings.pageJumpTitle) },
                        onClick = { onMenu(false); onJump() },
                        modifier = Modifier.testTag("menu_jump"),
                        colors = MenuDefaults.itemColors(textColor = palette.chromeInk, trailingIconColor = palette.accent),
                    )
                    if (onStudy != null) {
                        DropdownMenuItem(
                            text = { Text(strings.studyTitle) },
                            onClick = { onMenu(false); onStudy() },
                            modifier = Modifier.testTag("menu_study"),
                            colors = MenuDefaults.itemColors(textColor = palette.chromeInk, trailingIconColor = palette.accent),
                        )
                    }
                    if (onStudio != null) {
                        DropdownMenuItem(
                            text = { Text(strings.studioTitle) },
                            onClick = { onMenu(false); onStudio() },
                            modifier = Modifier.testTag("menu_studio"),
                            colors = MenuDefaults.itemColors(textColor = palette.chromeInk, trailingIconColor = palette.accent),
                        )
                    }
                    DropdownMenuItem(
                        text = { Text(strings.shareAction) },
                        onClick = { onMenu(false); onShare() },
                        modifier = Modifier.testTag("menu_share"),
                        colors = MenuDefaults.itemColors(textColor = palette.chromeInk, trailingIconColor = palette.accent),
                    )
                    DropdownMenuItem(
                        text = { Text(strings.keepAwakeAction) },
                        onClick = { onMenu(false); onKeepAwake() },
                        modifier = Modifier.testTag("menu_keep_awake"),
                        colors = MenuDefaults.itemColors(textColor = palette.chromeInk, trailingIconColor = palette.accent),
                        trailingIcon = if (state.keepAwake) {
                            { PulpIconView(PulpIcon.CHECK, null, tint = accent, size = 16.dp, strokeWidth = 2.4f) }
                        } else {
                            null
                        },
                    )
                    DropdownMenuItem(
                        text = { Text(strings.dimAction) },
                        onClick = { onMenu(false); onDim() },
                        modifier = Modifier.testTag("menu_dim"),
                        colors = MenuDefaults.itemColors(textColor = palette.chromeInk, trailingIconColor = palette.accent),
                        trailingIcon = if (state.dimLevel > 0f) {
                            { PulpIconView(PulpIcon.CHECK, null, tint = accent, size = 16.dp, strokeWidth = 2.4f) }
                        } else {
                            null
                        },
                    )
                    DropdownMenuItem(
                        text = { Text(strings.orientationLockAction) },
                        onClick = { onMenu(false); onOrientation() },
                        modifier = Modifier.testTag("menu_orientation"),
                        colors = MenuDefaults.itemColors(textColor = palette.chromeInk, trailingIconColor = palette.accent),
                        trailingIcon = if (state.orientationLocked) {
                            { PulpIconView(PulpIcon.CHECK, null, tint = accent, size = 16.dp, strokeWidth = 2.4f) }
                        } else {
                            null
                        },
                    )
                    DropdownMenuItem(
                        text = { Text(strings.rotateAction) },
                        onClick = { onMenu(false); onRotate() },
                        modifier = Modifier.testTag("menu_rotate"),
                        colors = MenuDefaults.itemColors(textColor = palette.chromeInk, trailingIconColor = palette.accent),
                    )
                }
            }
        }
    }
}

@Composable
private fun ReaderBottomBar(
    currentPage: Int,
    pageCount: Int,
    sliderValue: Float,
    strings: PulpStrings,
    palette: ReadingPalette,
    onSlider: (Float) -> Unit,
    onSliderDone: () -> Unit,
    onPrev: () -> Unit,
    onNext: () -> Unit,
    onContents: () -> Unit,
    onJump: () -> Unit,
) {
    ReaderBar(palette = palette, modifier = Modifier.fillMaxWidth().testTag("reader_bottom_bar")) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 4.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            ReaderIconButton(
                icon = PulpIcon.LIST,
                contentDescription = strings.contentsAction,
                testTag = "contents_button",
                palette = palette,
                onClick = onContents,
                size = 36.dp,
            )
            ReaderIconButton(
                icon = PulpIcon.CHEVRON_START,
                contentDescription = strings.prevPage,
                testTag = "prev_page",
                palette = palette,
                onClick = onPrev,
                enabled = currentPage > 0,
                size = 36.dp,
            )
            Column(modifier = Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally) {
                Slider(
                    value = sliderValue.coerceIn(0f, (pageCount - 1).coerceAtLeast(1).toFloat()),
                    onValueChange = onSlider,
                    onValueChangeFinished = onSliderDone,
                    valueRange = 0f..(pageCount - 1).coerceAtLeast(1).toFloat(),
                    colors = SliderDefaults.colors(
                        thumbColor = palette.accent,
                        activeTrackColor = palette.accent,
                        inactiveTrackColor = palette.inkMuted.copy(alpha = 0.28f),
                    ),
                    modifier = Modifier.testTag("page_slider"),
                )
                SpringPressBox(
                    onClick = onJump,
                    contentDescription = strings.pageJumpTitle,
                    testTag = "page_jump",
                ) {
                    Text(
                        text = "${strings.pageIndicatorPrefix} ${strings.num(currentPage + 1)} ${strings.ofWord} ${strings.num(pageCount)}",
                        style = androidx.compose.material3.MaterialTheme.typography.labelSmall,
                        color = palette.accent,
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp),
                    )
                }
            }
            ReaderIconButton(
                icon = PulpIcon.CHEVRON_END,
                contentDescription = strings.nextPage,
                testTag = "next_page",
                palette = palette,
                onClick = onNext,
                enabled = currentPage < pageCount - 1,
                size = 36.dp,
            )
        }
    }
}

@Composable
private fun ZoomControls(
    zoomPercent: Int,
    palette: ReadingPalette,
    strings: PulpStrings,
    onZoomIn: () -> Unit,
    onZoomOut: () -> Unit,
    onResetOrFit: () -> Unit,
) {
    ReaderBar(palette = palette, modifier = Modifier.testTag("zoom_controls")) {
        Column(
            modifier = Modifier.padding(4.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            ReaderIconButton(PulpIcon.PLUS, strings.zoomIn, "zoom_in", palette, onZoomIn)
            SpringPressBox(
                onClick = onResetOrFit,
                contentDescription = if (zoomPercent > 105) strings.zoomReset else strings.zoomFitWidth,
                testTag = "zoom_reset",
            ) {
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(12.dp))
                        .background(palette.accent.copy(alpha = 0.14f))
                        .padding(horizontal = 6.dp, vertical = 6.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        text = strings.zoomPercent(zoomPercent),
                        style = androidx.compose.material3.MaterialTheme.typography.labelSmall,
                        color = palette.accent,
                        fontWeight = FontWeight.Bold,
                    )
                }
            }
            ReaderIconButton(PulpIcon.MINUS, strings.zoomOut, "zoom_out", palette, onZoomOut)
        }
    }
}

@Composable
private fun ReaderChip(
    text: String,
    selected: Boolean,
    onClick: () -> Unit,
    testTag: String,
    palette: ReadingPalette,
    contentDescription: String? = null,
) {
    SpringPressBox(
        onClick = onClick,
        contentDescription = contentDescription ?: text,
        testTag = testTag,
    ) {
        Box(
            modifier = Modifier
                .clip(RoundedCornerShape(999.dp))
                .background(if (selected) palette.accent else palette.chromeInk.copy(alpha = 0.07f))
                .border(
                    1.dp,
                    if (selected) Color.Transparent else palette.chromeInk.copy(alpha = 0.12f),
                    RoundedCornerShape(999.dp),
                )
                .padding(horizontal = 10.dp, vertical = 7.dp),
        ) {
            Text(
                text = text,
                style = androidx.compose.material3.MaterialTheme.typography.labelMedium,
                color = if (selected) Color.White else palette.chromeInk,
                maxLines = 1,
            )
        }
    }
}

@Composable
private fun ToolDock(
    state: ReaderUiState,
    strings: PulpStrings,
    palette: ReadingPalette,
    onTool: (AnnotationTool) -> Unit,
    onPenStyle: (PenStyle) -> Unit,
    onShape: (ShapeKind) -> Unit,
    onColor: (Long) -> Unit,
    onWidth: (Float) -> Unit,
    onUndo: () -> Unit,
    onRedo: () -> Unit,
    onDone: () -> Unit,
) {
    val tool = state.tool
    ReaderBar(palette = palette, modifier = Modifier.fillMaxWidth().testTag("pen_dock")) {
        Column(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                Row(
                    modifier = Modifier.weight(1f),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceEvenly,
                ) {
                    ReaderIconButton(PulpIcon.PEN, strings.toolPen, "tool_pen", palette, { onTool(AnnotationTool.PEN) }, active = tool == AnnotationTool.PEN, size = 36.dp)
                    ReaderIconButton(PulpIcon.HIGHLIGHTER, strings.toolHighlighter, "tool_highlighter", palette, { onTool(AnnotationTool.HIGHLIGHTER) }, active = tool == AnnotationTool.HIGHLIGHTER, size = 36.dp)
                    ReaderIconButton(PulpIcon.ERASER, strings.toolEraser, "tool_eraser", palette, { onTool(AnnotationTool.ERASER) }, active = tool == AnnotationTool.ERASER, size = 36.dp)
                    ReaderIconButton(PulpIcon.SHAPES, strings.toolShapes, "tool_shapes", palette, { onTool(AnnotationTool.SHAPES) }, active = tool == AnnotationTool.SHAPES, size = 36.dp)
                    ReaderIconButton(PulpIcon.TEXT, strings.toolText, "tool_text", palette, { onTool(AnnotationTool.TEXT) }, active = tool == AnnotationTool.TEXT, size = 36.dp)
                    ReaderIconButton(PulpIcon.CURSOR, strings.toolSelect, "tool_select", palette, { onTool(AnnotationTool.SELECT) }, active = tool == AnnotationTool.SELECT, size = 36.dp)
                }
                ReaderIconButton(PulpIcon.CHECK, strings.penDone, "pen_done", palette, onDone, active = true, size = 36.dp)
            }
            if (tool == AnnotationTool.PEN) {
                Row(
                    modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(5.dp),
                ) {
                    PenStyle.entries.forEach { style ->
                        val label = when (style) {
                            PenStyle.BALLPOINT -> strings.penStyleBallpoint
                            PenStyle.FINE_PEN -> strings.penStyleFine
                            PenStyle.PENCIL -> strings.penStylePencil
                            PenStyle.BRUSH -> strings.penStyleBrush
                            PenStyle.MARKER -> strings.penStyleMarker
                        }
                        ReaderChip(label, state.penStyle == style, { onPenStyle(style) }, "pen_style_${style.name}", palette)
                    }
                }
            }
            if (tool == AnnotationTool.SHAPES) {
                Row(
                    modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(5.dp),
                ) {
                    ShapeKind.entries.forEach { kind ->
                        val label = when (kind) {
                            ShapeKind.LINE -> strings.shapeLine
                            ShapeKind.ARROW -> strings.shapeArrow
                            ShapeKind.RECTANGLE -> strings.shapeRect
                            ShapeKind.ROUNDED_RECTANGLE -> strings.shapeRoundedRect
                            ShapeKind.ELLIPSE -> strings.shapeEllipse
                            ShapeKind.TRIANGLE -> strings.shapeTriangle
                        }
                        ReaderChip(label, state.shapeKind == kind, { onShape(kind) }, "shape_${kind.name}", palette)
                    }
                }
            }
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(2.dp)) {
                Row(
                    modifier = Modifier.weight(1f).horizontalScroll(rememberScrollState()),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(5.dp),
                ) {
                    PEN_COLORS.forEachIndexed { index, argb ->
                        val selected = state.penColorArgb == argb
                        val scale by animateFloatAsState(if (selected) 1.16f else 1f, PulpMotion.pop, label = "penColor")
                        SpringPressBox(
                            onClick = { onColor(argb) },
                            contentDescription = "${strings.inkColorsLabel} ${strings.num(index + 1)}",
                            testTag = "pen_color_$index",
                            modifier = Modifier.graphicsLayer { scaleX = scale; scaleY = scale },
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(26.dp)
                                    .clip(CircleShape)
                                    .background(Color(argb.toInt()))
                                    .border(
                                        width = if (selected) 2.5.dp else 1.dp,
                                        color = if (selected) palette.accent else palette.chromeInk.copy(alpha = 0.25f),
                                        shape = CircleShape,
                                    ),
                            )
                        }
                    }
                    PEN_WIDTHS.forEachIndexed { index, width ->
                        val selected = kotlin.math.abs(state.penWidthPt - width) < 0.01f
                        SpringPressBox(
                            onClick = { onWidth(width) },
                            contentDescription = "${strings.strokeWidthLabel} ${strings.num(index + 1)}",
                            testTag = "pen_width_$index",
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(28.dp)
                                    .clip(CircleShape)
                                    .background(if (selected) palette.accent.copy(alpha = 0.2f) else Color.Transparent),
                                contentAlignment = Alignment.Center,
                            ) {
                                Canvas(modifier = Modifier.size(18.dp)) {
                                    drawCircle(palette.chromeInk, radius = (2.6f + index * 2.6f) * density / 2f)
                                }
                            }
                        }
                    }
                }
                ReaderIconButton(PulpIcon.UNDO, strings.undoActionShort, "pen_undo", palette, onUndo, enabled = state.canUndo, size = 36.dp)
                ReaderIconButton(PulpIcon.REDO, strings.redoActionShort, "pen_redo", palette, onRedo, enabled = state.canRedo, size = 36.dp)
            }
        }
    }
}

@Composable
private fun SelectionBar(
    selected: dev.pumpkinlabs.pulp.core.rust.AnnotationRecord,
    strings: PulpStrings,
    palette: ReadingPalette,
    onEditNote: (() -> Unit)?,
    onDelete: () -> Unit,
    onDeselect: () -> Unit,
    onColor: (Long) -> Unit,
    onWidth: (Float) -> Unit,
) {
    ReaderBar(palette = palette, modifier = Modifier.fillMaxWidth().testTag("selection_bar")) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 7.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Row(
                modifier = Modifier.weight(1f).horizontalScroll(rememberScrollState()),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(5.dp),
            ) {
                PEN_COLORS.forEachIndexed { index, argb ->
                    val active = selected.style.colorArgb == argb
                    SpringPressBox(
                        onClick = { onColor(argb) },
                        contentDescription = "${strings.inkColorsLabel} ${strings.num(index + 1)}",
                        testTag = "selection_color_$index",
                    ) {
                        Box(
                            modifier = Modifier
                                .size(24.dp)
                                .clip(CircleShape)
                                .background(Color(argb.toInt()))
                                .border(
                                    width = if (active) 2.5.dp else 1.dp,
                                    color = if (active) palette.accent else palette.chromeInk.copy(alpha = 0.25f),
                                    shape = CircleShape,
                                ),
                        )
                    }
                }
                PEN_WIDTHS.forEachIndexed { index, width ->
                    val active = kotlin.math.abs(selected.style.widthPt - width) < 0.6f
                    SpringPressBox(
                        onClick = { onWidth(width) },
                        contentDescription = "${strings.strokeWidthLabel} ${strings.num(index + 1)}",
                        testTag = "selection_width_$index",
                    ) {
                        Box(
                            modifier = Modifier
                                .size(26.dp)
                                .clip(CircleShape)
                                .background(if (active) palette.accent.copy(alpha = 0.2f) else Color.Transparent),
                            contentAlignment = Alignment.Center,
                        ) {
                            Canvas(modifier = Modifier.size(16.dp)) {
                                drawCircle(palette.chromeInk, radius = (2.4f + index * 2.4f) * density / 2f)
                            }
                        }
                    }
                }
            }
            if (onEditNote != null) {
                SpringPressBox(onClick = onEditNote, contentDescription = strings.toolText, testTag = "selection_edit") {
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(999.dp))
                            .background(palette.chromeInk.copy(alpha = 0.08f))
                            .padding(horizontal = 10.dp, vertical = 8.dp),
                    ) {
                        Text(strings.toolText, color = palette.chromeInk, style = androidx.compose.material3.MaterialTheme.typography.labelMedium)
                    }
                }
            }
            SpringPressBox(onClick = onDelete, contentDescription = strings.deleteAction, testTag = "selection_delete") {
                Row(
                    modifier = Modifier
                        .clip(RoundedCornerShape(999.dp))
                        .background(Color(0xFFC2456A))
                        .padding(horizontal = 10.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    PulpIconView(icon = PulpIcon.TRASH, contentDescription = null, tint = Color.White, size = 15.dp)
                    Text(strings.deleteAction, color = Color.White, style = androidx.compose.material3.MaterialTheme.typography.labelMedium, fontWeight = FontWeight.Bold)
                }
            }
            ReaderIconButton(PulpIcon.CLOSE, strings.closeAction, "selection_close", palette, onDeselect, size = 36.dp)
        }
    }
}

@Composable
private fun NoteDialog(
    note: PendingNote,
    strings: PulpStrings,
    palette: ReadingPalette,
    onSave: (String) -> Unit,
    onDismiss: () -> Unit,
) {
    var text by remember(note) { mutableStateOf(note.initialText) }
    val focusRequester = remember { FocusRequester() }
    LaunchedEffect(note) {
        runCatching { focusRequester.requestFocus() }
    }
    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Black.copy(alpha = 0.42f))
            .pointerInput(Unit) { detectTapGestures { onDismiss() } },
        contentAlignment = Alignment.Center,
    ) {
        Column(
            modifier = Modifier
                .padding(horizontal = 24.dp)
                .fillMaxWidth()
                .clip(RoundedCornerShape(24.dp))
                .background(palette.chrome.copy(alpha = 1f))
                .pointerInput(Unit) { detectTapGestures { } }
                .padding(18.dp)
                .testTag("note_dialog"),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text(
                text = strings.noteTitle,
                style = androidx.compose.material3.MaterialTheme.typography.titleMedium,
                color = palette.chromeInk,
            )
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(16.dp))
                    .background(palette.chromeInk.copy(alpha = 0.06f))
                    .border(1.dp, palette.chromeInk.copy(alpha = 0.14f), RoundedCornerShape(16.dp))
                    .padding(horizontal = 12.dp, vertical = 8.dp),
            ) {
                if (text.isEmpty()) {
                    Text(
                        text = strings.noteHint,
                        color = palette.inkMuted.copy(alpha = 0.8f),
                        style = androidx.compose.material3.MaterialTheme.typography.bodyMedium,
                    )
                }
                BasicTextField(
                    value = text,
                    onValueChange = { if (it.length <= 2000) text = it },
                    textStyle = TextStyle(color = palette.chromeInk, fontSize = 15.sp),
                    cursorBrush = SolidColor(palette.accent),
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
                    keyboardActions = KeyboardActions(onDone = { if (text.isNotBlank()) onSave(text) }),
                    modifier = Modifier.fillMaxWidth().padding(vertical = 6.dp).focusRequester(focusRequester).testTag("note_field"),
                )
            }
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxWidth()) {
                SpringPressBox(
                    onClick = onDismiss,
                    contentDescription = strings.cancelAction,
                    testTag = "note_cancel",
                    modifier = Modifier.weight(1f),
                ) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(14.dp))
                            .background(palette.chromeInk.copy(alpha = 0.08f))
                            .padding(vertical = 12.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(strings.cancelAction, color = palette.chromeInk, style = androidx.compose.material3.MaterialTheme.typography.labelLarge)
                    }
                }
                SpringPressBox(
                    onClick = { if (text.isNotBlank()) onSave(text) },
                    contentDescription = strings.saveAction,
                    testTag = "note_save",
                    enabled = text.isNotBlank(),
                    modifier = Modifier.weight(1f),
                ) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(14.dp))
                            .background(if (text.isNotBlank()) palette.accent else palette.accent.copy(alpha = 0.4f))
                            .padding(vertical = 12.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(strings.saveAction, color = Color.White, style = androidx.compose.material3.MaterialTheme.typography.labelLarge, fontWeight = FontWeight.Bold)
                    }
                }
            }
        }
    }
}

@Composable
private fun PalettePanel(
    state: ReaderUiState,
    strings: PulpStrings,
    palette: ReadingPalette,
    onTheme: (ReaderThemeName) -> Unit,
    onFilter: (PageFilterName) -> Unit,
) {
    ReaderBar(palette = palette, modifier = Modifier.testTag("palette_panel")) {
        Column(
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Text(
                text = strings.readingThemeTitle,
                style = androidx.compose.material3.MaterialTheme.typography.labelMedium,
                color = palette.inkMuted,
            )
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.Top) {
                ReaderThemeName.entries.forEach { theme ->
                    val label = when (theme) {
                        ReaderThemeName.PAPER -> strings.themePaper
                        ReaderThemeName.SEPIA -> strings.themeSepia
                        ReaderThemeName.NIGHT -> strings.themeNight
                        ReaderThemeName.AMOLED -> strings.themeAmoled
                    }
                    ThemeSwatch(
                        theme = theme,
                        label = label,
                        selected = state.readingTheme == theme,
                        palette = palette,
                        testTag = "theme_${theme.name}",
                        onClick = { onTheme(theme) },
                    )
                }
            }
            Text(
                text = strings.pageFilterTitle,
                style = androidx.compose.material3.MaterialTheme.typography.labelMedium,
                color = palette.inkMuted,
            )
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.Top) {
                PageFilterName.entries.forEach { filter ->
                    val label = when (filter) {
                        PageFilterName.NORMAL -> strings.filterNormal
                        PageFilterName.NIGHT_SOFT -> strings.filterNightSoft
                        PageFilterName.INVERT -> strings.filterInvert
                        PageFilterName.GRAYSCALE -> strings.filterGrayscale
                        PageFilterName.SEPIA -> strings.filterSepia
                    }
                    FilterSwatch(
                        filter = filter,
                        label = label,
                        selected = state.pageFilter == filter,
                        palette = palette,
                        testTag = "filter_${filter.name}",
                        onClick = { onFilter(filter) },
                    )
                }
            }
        }
    }
}

@Composable
private fun ThemeSwatch(
    theme: ReaderThemeName,
    label: String,
    selected: Boolean,
    palette: ReadingPalette,
    testTag: String,
    onClick: () -> Unit,
) {
    val preview = remember(theme) { readingPalette(theme) }
    val scale by animateFloatAsState(if (selected) 1.08f else 1f, PulpMotion.pop, label = "swatchScale")
    SpringPressBox(
        onClick = onClick,
        contentDescription = label,
        testTag = testTag,
        modifier = Modifier.graphicsLayer { scaleX = scale; scaleY = scale },
    ) {
        Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Box(
                modifier = Modifier
                    .size(38.dp)
                    .clip(CircleShape)
                    .background(preview.sheet)
                    .border(
                        width = if (selected) 2.5.dp else 1.dp,
                        color = if (selected) palette.accent else palette.inkMuted.copy(alpha = 0.35f),
                        shape = CircleShape,
                    ),
                contentAlignment = Alignment.Center,
            ) {
                Text("Aa", color = preview.ink, fontSize = 12.sp, fontWeight = FontWeight.Bold)
            }
            Text(label, style = androidx.compose.material3.MaterialTheme.typography.labelSmall, color = if (selected) palette.accent else palette.inkMuted)
        }
    }
}

@Composable
private fun FilterSwatch(
    filter: PageFilterName,
    label: String,
    selected: Boolean,
    palette: ReadingPalette,
    testTag: String,
    onClick: () -> Unit,
) {
    val scale by animateFloatAsState(if (selected) 1.08f else 1f, PulpMotion.pop, label = "filterScale")
    SpringPressBox(
        onClick = onClick,
        contentDescription = label,
        testTag = testTag,
        modifier = Modifier.graphicsLayer { scaleX = scale; scaleY = scale },
    ) {
        Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Box(
                modifier = Modifier
                    .size(34.dp)
                    .clip(RoundedCornerShape(10.dp))
                    .background(if (selected) palette.accent.copy(alpha = 0.18f) else Color.Transparent)
                    .border(
                        width = if (selected) 2.5.dp else 1.dp,
                        color = if (selected) palette.accent else palette.inkMuted.copy(alpha = 0.35f),
                        shape = RoundedCornerShape(10.dp),
                    ),
                contentAlignment = Alignment.Center,
            ) {
                Canvas(modifier = Modifier.size(22.dp)) {
                    val bg = when (filter) {
                        PageFilterName.NORMAL -> Color(0xFFF6EEDF)
                        PageFilterName.NIGHT_SOFT -> Color(0xFF3A2E22)
                        PageFilterName.INVERT -> Color(0xFF14110E)
                        PageFilterName.GRAYSCALE -> Color(0xFFBDBDBD)
                        PageFilterName.SEPIA -> Color(0xFFE4CDA0)
                    }
                    val fg = when (filter) {
                        PageFilterName.NORMAL -> Color(0xFF241A10)
                        PageFilterName.NIGHT_SOFT -> Color(0xFFC9A87C)
                        PageFilterName.INVERT -> Color(0xFFF3E9DA)
                        PageFilterName.GRAYSCALE -> Color(0xFF4A4A4A)
                        PageFilterName.SEPIA -> Color(0xFF6B4A24)
                    }
                    drawRoundRect(bg, size = size, cornerRadius = androidx.compose.ui.geometry.CornerRadius(5f, 5f))
                    drawRoundRect(fg.copy(alpha = 0.85f), topLeft = Offset(size.width * 0.2f, size.height * 0.28f), size = Size(size.width * 0.6f, size.height * 0.12f), cornerRadius = androidx.compose.ui.geometry.CornerRadius(2f, 2f))
                    drawRoundRect(fg.copy(alpha = 0.55f), topLeft = Offset(size.width * 0.2f, size.height * 0.52f), size = Size(size.width * 0.45f, size.height * 0.1f), cornerRadius = androidx.compose.ui.geometry.CornerRadius(2f, 2f))
                }
            }
            Text(label, style = androidx.compose.material3.MaterialTheme.typography.labelSmall, color = if (selected) palette.accent else palette.inkMuted, maxLines = 1)
        }
    }
}

@Composable
private fun ReaderLoadingState(strings: PulpStrings, palette: ReadingPalette) {
    val reduce = LocalReduceMotion.current
    val pulse = if (reduce) null else rememberInfiniteTransition(label = "loading").animateFloat(
        initialValue = 0.75f,
        targetValue = 1.05f,
        animationSpec = infiniteRepeatable(tween(900, easing = LinearEasing), RepeatMode.Reverse),
        label = "loadingPulse",
    )
    Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(14.dp)) {
            Box(
                modifier = Modifier
                    .size(84.dp)
                    .graphicsLayer { scaleX = pulse?.value ?: 1f; scaleY = pulse?.value ?: 1f }
                    .clip(CircleShape)
                    .background(palette.chrome),
                contentAlignment = Alignment.Center,
            ) {
                PulpIconView(icon = PulpIcon.BOOK, contentDescription = null, tint = palette.accent, size = 36.dp)
            }
            Text(strings.readerLoading, color = palette.inkMuted, style = androidx.compose.material3.MaterialTheme.typography.bodyMedium)
        }
    }
}

@Composable
private fun ReaderErrorState(
    error: ReaderError,
    strings: PulpStrings,
    palette: ReadingPalette,
    onRetry: () -> Unit,
    onBack: () -> Unit,
) {
    val message = when (error) {
        ReaderError.NOT_FOUND -> strings.errorNotFound
        ReaderError.CORRUPT -> strings.errorCorrupt
        ReaderError.TOO_LARGE -> strings.errorTooLarge
        ReaderError.OPEN_FAILED, ReaderError.STORAGE -> strings.errorOpenFailed
    }
    Box(modifier = Modifier.fillMaxSize().padding(28.dp), contentAlignment = Alignment.Center) {
        Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(14.dp)) {
            Box(
                modifier = Modifier.size(88.dp).clip(CircleShape).background(palette.chrome),
                contentAlignment = Alignment.Center,
            ) {
                PulpIconView(icon = PulpIcon.WARNING, contentDescription = null, tint = palette.accent, size = 40.dp)
            }
            Text(strings.errorTitle, style = androidx.compose.material3.MaterialTheme.typography.headlineSmall, color = palette.ink)
            Text(message, style = androidx.compose.material3.MaterialTheme.typography.bodyLarge, color = palette.inkMuted)
            Spacer(Modifier.height(4.dp))
            SpringPressBox(onClick = onRetry, contentDescription = strings.tryAgain, testTag = "reader_retry") {
                Box(
                    modifier = Modifier.clip(RoundedCornerShape(999.dp)).background(palette.accent).padding(horizontal = 26.dp, vertical = 13.dp),
                ) {
                    Text(strings.tryAgain, color = Color.White, style = androidx.compose.material3.MaterialTheme.typography.labelLarge, fontWeight = FontWeight.Bold)
                }
            }
            SpringPressBox(onClick = onBack, contentDescription = strings.backToLibrary, testTag = "reader_error_back") {
                Text(strings.backToLibrary, color = palette.inkMuted, style = androidx.compose.material3.MaterialTheme.typography.labelLarge)
            }
        }
    }
}

@Composable
private fun PasswordState(
    wrong: Boolean,
    strings: PulpStrings,
    palette: ReadingPalette,
    onUnlock: (String) -> Unit,
    onBack: () -> Unit,
) {
    var password by remember { mutableStateOf("") }
    val colors = LocalPulpColors.current
    Box(modifier = Modifier.fillMaxSize().padding(28.dp), contentAlignment = Alignment.Center) {
        Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(14.dp)) {
            Box(
                modifier = Modifier.size(88.dp).clip(CircleShape).background(palette.chrome),
                contentAlignment = Alignment.Center,
            ) {
                PulpIconView(icon = PulpIcon.LOCK, contentDescription = null, tint = palette.accent, size = 38.dp)
            }
            Text(strings.passwordTitle, style = androidx.compose.material3.MaterialTheme.typography.headlineSmall, color = palette.ink)
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(16.dp))
                    .background(palette.chrome)
                    .border(1.dp, if (wrong) colors.berry else palette.chromeInk.copy(alpha = 0.16f), RoundedCornerShape(16.dp))
                    .padding(horizontal = 16.dp, vertical = 4.dp),
            ) {
                BasicTextField(
                    value = password,
                    onValueChange = { password = it },
                    singleLine = true,
                    visualTransformation = PasswordVisualTransformation(),
                    textStyle = TextStyle(color = palette.chromeInk, fontSize = 16.sp),
                    cursorBrush = SolidColor(palette.accent),
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
                    keyboardActions = KeyboardActions(onDone = { if (password.isNotEmpty()) onUnlock(password) }),
                    modifier = Modifier.fillMaxWidth().padding(vertical = 12.dp).testTag("password_field")
                        .semantics { contentDescription = strings.passwordHint },
                )
            }
            if (wrong) {
                Text(strings.passwordWrong, color = colors.berry, style = androidx.compose.material3.MaterialTheme.typography.bodyMedium)
            }
            SpringPressBox(onClick = { if (password.isNotEmpty()) onUnlock(password) }, contentDescription = strings.unlockAction, testTag = "unlock_button") {
                Box(modifier = Modifier.clip(RoundedCornerShape(999.dp)).background(palette.accent).padding(horizontal = 28.dp, vertical = 13.dp)) {
                    Text(strings.unlockAction, color = Color.White, style = androidx.compose.material3.MaterialTheme.typography.labelLarge, fontWeight = FontWeight.Bold)
                }
            }
            SpringPressBox(onClick = onBack, contentDescription = strings.backToLibrary, testTag = "password_back") {
                Text(strings.backToLibrary, color = palette.inkMuted, style = androidx.compose.material3.MaterialTheme.typography.labelLarge)
            }
        }
    }
}

@Composable
private fun ReaderPanelOverlay(
    state: ReaderUiState,
    strings: PulpStrings,
    palette: ReadingPalette,
    viewModel: ReaderViewModel,
    onDismiss: () -> Unit,
) {
    Box(modifier = Modifier.fillMaxSize()) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(Color.Black.copy(alpha = 0.34f))
                .pointerInput(Unit) { detectTapGestures { onDismiss() } },
        )
        Column(
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .fillMaxWidth()
                .navigationBarsPadding()
                .padding(horizontal = 12.dp, vertical = 12.dp)
                .clip(RoundedCornerShape(26.dp))
                .background(palette.chrome.copy(alpha = 1f))
                .border(1.dp, palette.chromeInk.copy(alpha = 0.12f), RoundedCornerShape(26.dp))
                .pointerInput(Unit) { detectTapGestures { } }
                .padding(horizontal = 14.dp, vertical = 12.dp)
                .testTag("reader_panel"),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Row(
                    modifier = Modifier.weight(1f).horizontalScroll(rememberScrollState()),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(5.dp),
                ) {
                    ReaderChip(strings.outlineTitle, state.panel == ReaderPanel.OUTLINE, { viewModel.openPanel(ReaderPanel.OUTLINE) }, "panel_outline", palette)
                    ReaderChip(strings.thumbnailsTitle, state.panel == ReaderPanel.THUMBS, { viewModel.openPanel(ReaderPanel.THUMBS) }, "panel_thumbs", palette)
                    ReaderChip(strings.bookmarksTitle, state.panel == ReaderPanel.BOOKMARKS, { viewModel.openPanel(ReaderPanel.BOOKMARKS) }, "panel_bookmarks", palette)
                }
                ReaderIconButton(PulpIcon.CLOSE, strings.closeAction, "panel_close", palette, onDismiss, size = 36.dp)
            }
            when (state.panel) {
                ReaderPanel.OUTLINE -> {
                    when {
                        state.outlineLoading -> PanelMessage(strings.loadingOutline, palette)
                        state.outline.isEmpty() -> PanelMessage(strings.noOutline, palette)
                        else -> {
                            val rows = remember(state.outline) { flattenOutline(state.outline) }
                            LazyColumn(
                                modifier = Modifier.fillMaxWidth().height(360.dp).testTag("outline_list"),
                                verticalArrangement = Arrangement.spacedBy(2.dp),
                            ) {
                                items(rows.size) { index ->
                                    val (node, depth) = rows[index]
                                    val title = node.title.ifBlank { strings.outlineUntitled }
                                    SpringPressBox(
                                        onClick = { viewModel.jumpToPage(node.pageIndex) },
                                        contentDescription = "$title — ${strings.pageLabel} ${strings.num(node.pageIndex + 1)}",
                                        testTag = "outline_item_$index",
                                    ) {
                                        Row(
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .padding(start = (4 + depth * 16).dp, end = 4.dp, top = 8.dp, bottom = 8.dp),
                                            verticalAlignment = Alignment.CenterVertically,
                                        ) {
                                            Text(
                                                text = title,
                                                style = androidx.compose.material3.MaterialTheme.typography.bodyMedium,
                                                color = palette.chromeInk,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis,
                                                modifier = Modifier.weight(1f),
                                            )
                                            Text(
                                                text = strings.num(node.pageIndex + 1),
                                                style = androidx.compose.material3.MaterialTheme.typography.labelSmall,
                                                color = palette.inkMuted,
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
                ReaderPanel.THUMBS -> {
                    LazyVerticalGrid(
                        columns = GridCells.Fixed(3),
                        modifier = Modifier.fillMaxWidth().height(380.dp).testTag("thumbnail_grid"),
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        items(state.pageCount) { page ->
                            ThumbnailItem(
                                page = page,
                                selected = page == state.currentPage,
                                strings = strings,
                                palette = palette,
                                viewModel = viewModel,
                                onClick = { viewModel.jumpToPage(page) },
                            )
                        }
                    }
                }
                ReaderPanel.BOOKMARKS -> {
                    val pages = state.bookmarks.sorted()
                    if (pages.isEmpty()) {
                        PanelMessage(strings.noBookmarks, palette)
                    } else {
                        LazyColumn(
                            modifier = Modifier.fillMaxWidth().height(280.dp).testTag("bookmark_list"),
                            verticalArrangement = Arrangement.spacedBy(2.dp),
                        ) {
                            items(pages.size) { index ->
                                val page = pages[index]
                                SpringPressBox(
                                    onClick = { viewModel.jumpToPage(page) },
                                    contentDescription = "${strings.bookmarksTitle} — ${strings.pageLabel} ${strings.num(page + 1)}",
                                    testTag = "bookmark_item_$index",
                                ) {
                                    Row(
                                        modifier = Modifier.fillMaxWidth().padding(horizontal = 6.dp, vertical = 10.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                                    ) {
                                        PulpIconView(PulpIcon.BOOKMARK, null, tint = palette.accent, size = 18.dp, filled = true)
                                        Text(
                                            text = "${strings.pageLabel} ${strings.num(page + 1)}",
                                            style = androidx.compose.material3.MaterialTheme.typography.bodyMedium,
                                            color = palette.chromeInk,
                                            modifier = Modifier.weight(1f),
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
                ReaderPanel.NONE -> Unit
            }
        }
    }
}

@Composable
private fun PanelMessage(text: String, palette: ReadingPalette) {
    Box(modifier = Modifier.fillMaxWidth().height(120.dp), contentAlignment = Alignment.Center) {
        Text(
            text = text,
            style = androidx.compose.material3.MaterialTheme.typography.bodyMedium,
            color = palette.inkMuted,
        )
    }
}

private fun flattenOutline(nodes: List<OutlineNode>, depth: Int = 0, out: MutableList<Pair<OutlineNode, Int>> = ArrayList()): List<Pair<OutlineNode, Int>> {
    for (node in nodes) {
        if (out.size >= 600) break
        out.add(node to depth)
        if (node.children.isNotEmpty() && depth < 8) flattenOutline(node.children, depth + 1, out)
    }
    return out
}

@Composable
private fun ThumbnailItem(
    page: Int,
    selected: Boolean,
    strings: PulpStrings,
    palette: ReadingPalette,
    viewModel: ReaderViewModel,
    onClick: () -> Unit,
) {
    val bitmap by produceState<ImageBitmap?>(initialValue = viewModel.cachedPage(page, THUMB_WIDTH_PX)?.asImageBitmap(), key1 = page) {
        value = viewModel.renderThumbnail(page, THUMB_WIDTH_PX)?.asImageBitmap()
    }
    val aspect = remember(page) { (viewModel.cachedPageSize(page) ?: viewModel.state.value.pageSize).let { it.width / it.height } }.coerceAtLeast(0.4f)
    SpringPressBox(
        onClick = onClick,
        contentDescription = "${strings.pageLabel} ${strings.num(page + 1)}",
        testTag = "thumb_$page",
    ) {
        Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .aspectRatio(aspect)
                    .clip(RoundedCornerShape(8.dp))
                    .background(palette.sheet)
                    .border(
                        width = if (selected) 2.5.dp else 1.dp,
                        color = if (selected) palette.accent else palette.chromeInk.copy(alpha = 0.14f),
                        shape = RoundedCornerShape(8.dp),
                    ),
                contentAlignment = Alignment.Center,
            ) {
                val image = bitmap
                if (image != null) {
                    Image(
                        bitmap = image,
                        contentDescription = null,
                        modifier = Modifier.fillMaxSize().clip(RoundedCornerShape(8.dp)),
                        contentScale = ContentScale.Fit,
                    )
                }
            }
            Text(
                text = strings.num(page + 1),
                style = androidx.compose.material3.MaterialTheme.typography.labelSmall,
                color = if (selected) palette.accent else palette.inkMuted,
            )
        }
    }
}

@Composable
private fun ReaderSearchPanel(
    state: ReaderUiState,
    strings: PulpStrings,
    palette: ReadingPalette,
    onQuery: (String) -> Unit,
    onSelect: (Int) -> Unit,
    onDismiss: () -> Unit,
) {
    val focusRequester = remember { FocusRequester() }
    LaunchedEffect(Unit) {
        runCatching { focusRequester.requestFocus() }
    }
    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Black.copy(alpha = 0.32f))
            .pointerInput(Unit) { detectTapGestures { onDismiss() } },
    ) {
        Column(
            modifier = Modifier
                .statusBarsPadding()
                .padding(horizontal = 14.dp, vertical = 10.dp)
                .fillMaxWidth()
                .clip(RoundedCornerShape(22.dp))
                .background(palette.chrome.copy(alpha = 1f))
                .border(1.dp, palette.chromeInk.copy(alpha = 0.12f), RoundedCornerShape(22.dp))
                .pointerInput(Unit) { detectTapGestures { } }
                .padding(horizontal = 14.dp, vertical = 12.dp)
                .testTag("search_panel"),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .clip(RoundedCornerShape(14.dp))
                        .background(palette.chromeInk.copy(alpha = 0.06f))
                        .border(1.dp, palette.chromeInk.copy(alpha = 0.14f), RoundedCornerShape(14.dp))
                        .padding(horizontal = 12.dp, vertical = 2.dp),
                ) {
                    if (state.searchQuery.isEmpty()) {
                        Text(
                            text = strings.searchPlaceholder,
                            color = palette.inkMuted.copy(alpha = 0.8f),
                            style = androidx.compose.material3.MaterialTheme.typography.bodyMedium,
                            modifier = Modifier.padding(vertical = 10.dp),
                        )
                    }
                    BasicTextField(
                        value = state.searchQuery,
                        onValueChange = onQuery,
                        singleLine = true,
                        textStyle = TextStyle(color = palette.chromeInk, fontSize = 15.sp),
                        cursorBrush = SolidColor(palette.accent),
                        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                        modifier = Modifier.fillMaxWidth().padding(vertical = 8.dp).focusRequester(focusRequester).testTag("search_input"),
                    )
                }
                ReaderIconButton(
                    icon = PulpIcon.CLOSE,
                    contentDescription = strings.closeAction,
                    testTag = "search_close",
                    palette = palette,
                    onClick = onDismiss,
                    size = 34.dp,
                )
            }
            when {
                state.searchBusy -> Text(
                    text = strings.searchBusy,
                    style = androidx.compose.material3.MaterialTheme.typography.labelMedium,
                    color = palette.inkMuted,
                )
                state.searchQuery.trim().length >= 2 && state.searchResults.isEmpty() -> Text(
                    text = strings.searchNoResults,
                    style = androidx.compose.material3.MaterialTheme.typography.labelMedium,
                    color = palette.inkMuted,
                    modifier = Modifier.testTag("search_empty"),
                )
                state.searchResults.isNotEmpty() -> LazyColumn(
                    modifier = Modifier.fillMaxWidth().height(300.dp).testTag("search_results"),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    itemsIndexed(state.searchResults) { index, hit ->
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(12.dp))
                                .background(palette.chromeInk.copy(alpha = 0.05f))
                                .clickable { onSelect(index) }
                                .padding(horizontal = 12.dp, vertical = 8.dp)
                                .testTag("search_result_$index"),
                            verticalArrangement = Arrangement.spacedBy(2.dp),
                        ) {
                            Text(
                                text = strings.pageNumberLabel(hit.pageIndex + 1),
                                style = androidx.compose.material3.MaterialTheme.typography.labelSmall,
                                color = palette.accent,
                                maxLines = 1,
                            )
                            Text(
                                text = hit.snippet,
                                style = androidx.compose.material3.MaterialTheme.typography.bodySmall,
                                color = palette.chromeInk,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.fillMaxWidth(),
                            )
                        }
                    }
                }
                else -> Unit
            }
        }
    }
}

@Composable
private fun PageJumpDialog(
    pageCount: Int,
    currentPage: Int,
    strings: PulpStrings,
    palette: ReadingPalette,
    onGo: (Int) -> Unit,
    onDismiss: () -> Unit,
) {
    var text by remember { mutableStateOf("") }
    val focusRequester = remember { FocusRequester() }
    // Users type a 1-based page number; the reader works in 0-based indices.
    val parsed = text.trim().let { raw ->
        val latin = raw.map { ch -> if (ch in '۰'..'۹') '0' + (ch - '۰') else ch }.joinToString("")
        latin.toIntOrNull()
    }
    LaunchedEffect(Unit) {
        runCatching { focusRequester.requestFocus() }
    }
    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Black.copy(alpha = 0.42f))
            .pointerInput(Unit) { detectTapGestures { onDismiss() } },
        contentAlignment = Alignment.Center,
    ) {
        Column(
            modifier = Modifier
                .padding(horizontal = 28.dp)
                .fillMaxWidth()
                .clip(RoundedCornerShape(24.dp))
                .background(palette.chrome.copy(alpha = 1f))
                .pointerInput(Unit) { detectTapGestures { } }
                .padding(18.dp)
                .testTag("page_jump_dialog"),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text(
                text = "${strings.pageJumpTitle} (${strings.num(currentPage + 1)} / ${strings.num(pageCount)})",
                style = androidx.compose.material3.MaterialTheme.typography.titleMedium,
                color = palette.chromeInk,
            )
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(16.dp))
                    .background(palette.chromeInk.copy(alpha = 0.06f))
                    .border(1.dp, palette.chromeInk.copy(alpha = 0.14f), RoundedCornerShape(16.dp))
                    .padding(horizontal = 14.dp, vertical = 4.dp),
            ) {
                if (text.isEmpty()) {
                    Text(
                        text = strings.pageJumpHint,
                        color = palette.inkMuted.copy(alpha = 0.8f),
                        style = androidx.compose.material3.MaterialTheme.typography.bodyMedium,
                        modifier = Modifier.padding(vertical = 12.dp),
                    )
                }
                BasicTextField(
                    value = text,
                    onValueChange = { if (it.length <= 6) text = it.filter { ch -> ch.isDigit() || ch in '۰'..'۹' } },
                    singleLine = true,
                    textStyle = TextStyle(color = palette.chromeInk, fontSize = 16.sp),
                    cursorBrush = SolidColor(palette.accent),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number, imeAction = ImeAction.Go),
                    keyboardActions = KeyboardActions(onGo = { parsed?.let { if (it in 1..pageCount) onGo(it - 1) } }),
                    modifier = Modifier.fillMaxWidth().padding(vertical = 10.dp).focusRequester(focusRequester).testTag("page_jump_field"),
                )
            }
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxWidth()) {
                SpringPressBox(
                    onClick = onDismiss,
                    contentDescription = strings.cancelAction,
                    testTag = "page_jump_cancel",
                    modifier = Modifier.weight(1f),
                ) {
                    Box(
                        modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(palette.chromeInk.copy(alpha = 0.08f)).padding(vertical = 12.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(strings.cancelAction, color = palette.chromeInk, style = androidx.compose.material3.MaterialTheme.typography.labelLarge)
                    }
                }
                SpringPressBox(
                    onClick = { parsed?.let { if (it in 1..pageCount) onGo(it - 1) } },
                    contentDescription = strings.goAction,
                    testTag = "page_jump_go",
                    enabled = parsed != null && parsed in 1..pageCount,
                    modifier = Modifier.weight(1f),
                ) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(14.dp))
                            .background(if (parsed != null && parsed in 1..pageCount) palette.accent else palette.accent.copy(alpha = 0.4f))
                            .padding(vertical = 12.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(strings.goAction, color = Color.White, style = androidx.compose.material3.MaterialTheme.typography.labelLarge, fontWeight = FontWeight.Bold)
                    }
                }
            }
        }
    }
}

private const val THUMB_WIDTH_PX = 192

internal fun shareDocument(context: Context, file: File, title: String, mime: String = "application/pdf") {
    runCatching {
        val uri = FileProvider.getUriForFile(context, "${context.packageName}.files", file)
        val intent = Intent(Intent.ACTION_SEND).apply {
            type = mime
            putExtra(Intent.EXTRA_STREAM, uri)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        context.startActivity(Intent.createChooser(intent, title))
    }
}

private fun Context.findActivity(): Activity? {
    var current: Context? = this
    while (current is ContextWrapper) {
        if (current is Activity) return current
        current = current.baseContext
    }
    return null
}
