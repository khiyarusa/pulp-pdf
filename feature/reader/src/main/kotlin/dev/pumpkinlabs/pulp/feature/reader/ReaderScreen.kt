@file:OptIn(androidx.compose.animation.ExperimentalSharedTransitionApi::class)

package dev.pumpkinlabs.pulp.feature.reader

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
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculateCentroid
import androidx.compose.foundation.gestures.calculatePan
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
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
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.ColorMatrix
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChanged
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import dev.pumpkinlabs.pulp.core.common.EvidenceFlags
import dev.pumpkinlabs.pulp.core.data.PageFilterName
import dev.pumpkinlabs.pulp.core.data.ReaderThemeName
import dev.pumpkinlabs.pulp.core.ui.components.PageFilters
import dev.pumpkinlabs.pulp.core.ui.components.PulpIcon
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
import kotlin.math.roundToInt

private val PEN_COLORS = listOf(
    0xFFE0661B, 0xFFC2456A, 0xFF6C4BD9, 0xFF1F7A6D, 0xFF241A10, 0xFF1D6FD8,
).map { it.toLong() }

private val PEN_WIDTHS = listOf(1.5f, 3f, 5.5f)

@Composable
fun ReaderScreen(
    documentId: String,
    onBack: () -> Unit,
    viewModel: ReaderViewModel = viewModel(key = "reader-$documentId", factory = ReaderViewModel.factory(documentId)),
    sharedTransitionScope: SharedTransitionScope? = null,
    animatedVisibilityScope: AnimatedVisibilityScope? = null,
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val strings = LocalPulpStrings.current
    val palette = remember(state.readingTheme) { readingPalette(state.readingTheme) }
    val background by animateColorAsState(palette.background, animationSpec = tween(320), label = "readerBackground")

    var paletteOpen by remember { mutableStateOf(false) }
    var chromeVisible by remember { mutableStateOf(true) }
    var toast by remember { mutableStateOf<String?>(null) }
    val bookmarkPulse = remember { Animatable(1f) }

    BackHandler {
        when {
            paletteOpen -> paletteOpen = false
            state.penMode -> viewModel.setPenMode(false)
            else -> onBack()
        }
    }

    LaunchedEffect(chromeVisible, state.penMode, paletteOpen, state.currentPage) {
        if (chromeVisible && !state.penMode && !paletteOpen && !EvidenceFlags.pinReaderChrome) {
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
                var zoom by remember { mutableStateOf(ZoomState()) }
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
                    zoom = ZoomState()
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
                        .onSizeChanged { viewport.value = Size(it.width.toFloat(), it.height.toFloat()) },
                ) {
                    if (state.pagedMode) {
                        Box(
                            modifier = Modifier
                                .fillMaxSize()
                                .clipToBounds()
                                .pointerInput(pageCount) {
                                    awaitEachGesture {
                                        awaitFirstDown(requireUnconsumed = false)
                                        while (true) {
                                            val event = awaitPointerEvent()
                                            val pressed = event.changes.count { it.pressed }
                                            if (pressed == 0) break
                                            if (pressed >= 2 || zoom.zoom > 1.01f) {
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
                                .pointerInput(state.penMode) {
                                    detectTapGestures(
                                        onTap = { if (!state.penMode) chromeVisible = !chromeVisible },
                                        onDoubleTap = { tap ->
                                            if (!state.penMode) {
                                                val target = ZoomMath.doubleTap(zoom, tap, viewport.value)
                                                if (reduce) {
                                                    zoom = target
                                                } else {
                                                    scope.launch {
                                                        val start = zoom
                                                        val anim = Animatable(0f)
                                                        anim.animateTo(1f, tween(220)) { zoom = ZoomState(start.zoom + (target.zoom - start.zoom) * value, start.offset + (target.offset - start.offset) * value) }
                                                    }
                                                }
                                            }
                                        },
                                    )
                                },
                        ) {
                            Box(
                                modifier = Modifier
                                    .fillMaxSize()
                                    .graphicsLayer {
                                        scaleX = zoom.zoom
                                        scaleY = zoom.zoom
                                        translationX = zoom.offset.x
                                        translationY = zoom.offset.y
                                    },
                            ) {
                                HorizontalPager(
                                    state = pagerState,
                                    modifier = Modifier.fillMaxSize(),
                                    userScrollEnabled = !state.penMode && zoom.zoom <= 1.01f,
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
                                    )
                                }
                            }
                        }
                    } else {
                        LazyColumn(
                            state = listState,
                            modifier = Modifier.fillMaxSize().pointerInput(state.penMode) {
                                detectTapGestures(onTap = { if (!state.penMode) chromeVisible = !chromeVisible })
                            },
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
                                )
                            }
                        }
                    }

                    // Floating top chrome
                    AnimatedVisibility(
                        visible = chromeVisible || state.penMode || paletteOpen,
                        modifier = Modifier.align(Alignment.TopCenter),
                        enter = slideInVertically(tween(320)) { -it } + fadeIn(tween(200)),
                        exit = slideOutVertically(tween(260)) { -it } + fadeOut(tween(180)),
                    ) {
                        ReaderTopBar(
                            state = state,
                            strings = strings,
                            palette = palette,
                            paletteOpen = paletteOpen,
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
                                viewModel.setPenMode(!state.penMode)
                            },
                            onPalette = {
                                viewModel.setPenMode(false)
                                paletteOpen = !paletteOpen
                            },
                            onMode = { viewModel.setPagedMode(!state.pagedMode) },
                        )
                    }

                    // Floating bottom chrome / pen dock / palette
                    AnimatedVisibility(
                        visible = chromeVisible || state.penMode || paletteOpen,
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
                            if (state.penMode) {
                                PenDock(
                                    state = state,
                                    strings = strings,
                                    palette = palette,
                                    onColor = viewModel::setPenColor,
                                    onWidth = viewModel::setPenWidth,
                                    onUndo = viewModel::undo,
                                    onRedo = viewModel::redo,
                                    onDone = { viewModel.setPenMode(false) },
                                )
                            } else {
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
            .shadow(16.dp, shape, ambientColor = Color.Black.copy(alpha = 0.28f), spotColor = Color.Black.copy(alpha = 0.32f))
            .clip(shape)
            .background(palette.chrome)
            .border(1.dp, palette.chromeInk.copy(alpha = 0.08f), shape),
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
                .size(40.dp)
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
                size = 21.dp,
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
    bookmarkPulse: Float,
    onBack: () -> Unit,
    onBookmark: () -> Unit,
    onPen: () -> Unit,
    onPalette: () -> Unit,
    onMode: () -> Unit,
) {
    val bookmarked = state.bookmarks.contains(state.currentPage)
    ReaderBar(
        palette = palette,
        modifier = Modifier
            .statusBarsPadding()
            .padding(horizontal = 12.dp, vertical = 8.dp)
            .fillMaxWidth(),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 6.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            ReaderIconButton(PulpIcon.BACK, strings.backAction, "reader_back", palette, onBack)
            Spacer(Modifier.width(4.dp))
            Column(modifier = Modifier.weight(1f)) {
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
                )
            }
            ReaderIconButton(
                icon = PulpIcon.PEN,
                contentDescription = strings.penAction,
                testTag = "pen_button",
                palette = palette,
                onClick = onPen,
                active = state.penMode,
            )
            ReaderIconButton(
                icon = PulpIcon.PALETTE,
                contentDescription = strings.paletteAction,
                testTag = "palette_button",
                palette = palette,
                onClick = onPalette,
                active = paletteOpen,
            )
            ReaderIconButton(
                icon = if (state.pagedMode) PulpIcon.SCROLL else PulpIcon.PAGED,
                contentDescription = if (state.pagedMode) strings.modeContinuous else strings.modePaged,
                testTag = "mode_button",
                palette = palette,
                onClick = onMode,
            )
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
) {
    ReaderBar(palette = palette, modifier = Modifier.fillMaxWidth().testTag("reader_bottom_bar")) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 6.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            ReaderIconButton(
                icon = PulpIcon.CHEVRON_START,
                contentDescription = strings.prevPage,
                testTag = "prev_page",
                palette = palette,
                onClick = onPrev,
                enabled = currentPage > 0,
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
                Text(
                    text = "${strings.pageIndicatorPrefix} ${strings.num(currentPage + 1)} ${strings.ofWord} ${strings.num(pageCount)}",
                    style = androidx.compose.material3.MaterialTheme.typography.labelSmall,
                    color = palette.inkMuted,
                )
            }
            ReaderIconButton(
                icon = PulpIcon.CHEVRON_END,
                contentDescription = strings.nextPage,
                testTag = "next_page",
                palette = palette,
                onClick = onNext,
                enabled = currentPage < pageCount - 1,
            )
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
private fun PenDock(
    state: ReaderUiState,
    strings: PulpStrings,
    palette: ReadingPalette,
    onColor: (Long) -> Unit,
    onWidth: (Float) -> Unit,
    onUndo: () -> Unit,
    onRedo: () -> Unit,
    onDone: () -> Unit,
) {
    ReaderBar(palette = palette, modifier = Modifier.fillMaxWidth().testTag("pen_dock")) {
        Column(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                PEN_COLORS.forEachIndexed { index, argb ->
                    val selected = state.penColorArgb == argb
                    val scale by animateFloatAsState(if (selected) 1.18f else 1f, PulpMotion.pop, label = "penColor")
                    SpringPressBox(
                        onClick = { onColor(argb) },
                        contentDescription = "${strings.inkColorsLabel} ${strings.num(index + 1)}",
                        testTag = "pen_color_$index",
                        modifier = Modifier.graphicsLayer { scaleX = scale; scaleY = scale },
                    ) {
                        Box(
                            modifier = Modifier
                                .size(30.dp)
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
                Spacer(Modifier.weight(1f))
                SpringPressBox(onClick = onDone, contentDescription = strings.penDone, testTag = "pen_done") {
                    Row(
                        modifier = Modifier
                            .clip(RoundedCornerShape(999.dp))
                            .background(palette.accent)
                            .padding(horizontal = 14.dp, vertical = 9.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        PulpIconView(icon = PulpIcon.CHECK, contentDescription = null, tint = Color.White, size = 15.dp, strokeWidth = 2.4f)
                        Text(strings.penDone, color = Color.White, style = androidx.compose.material3.MaterialTheme.typography.labelMedium, fontWeight = FontWeight.Bold)
                    }
                }
            }
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                PEN_WIDTHS.forEachIndexed { index, width ->
                    val selected = kotlin.math.abs(state.penWidthPt - width) < 0.01f
                    SpringPressBox(
                        onClick = { onWidth(width) },
                        contentDescription = "${strings.strokeWidthLabel} ${strings.num(index + 1)}",
                        testTag = "pen_width_$index",
                    ) {
                        Box(
                            modifier = Modifier
                                .size(36.dp)
                                .clip(CircleShape)
                                .background(if (selected) palette.accent.copy(alpha = 0.2f) else Color.Transparent),
                            contentAlignment = Alignment.Center,
                        ) {
                            Canvas(modifier = Modifier.size(20.dp)) {
                                drawCircle(palette.chromeInk, radius = (3f + index * 3f) * density / 2f)
                            }
                        }
                    }
                }
                Spacer(Modifier.weight(1f))
                if (state.saving) {
                    Text(strings.annotationsSaved, color = palette.inkMuted, style = androidx.compose.material3.MaterialTheme.typography.labelSmall)
                }
                ReaderIconButton(PulpIcon.UNDO, strings.undoActionShort, "pen_undo", palette, onUndo, enabled = state.canUndo)
                ReaderIconButton(PulpIcon.REDO, strings.redoActionShort, "pen_redo", palette, onRedo, enabled = state.canRedo)
            }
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
