@file:OptIn(androidx.compose.animation.ExperimentalSharedTransitionApi::class)

package dev.pumpkinlabs.pulp.feature.library

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedContent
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
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import dev.pumpkinlabs.pulp.core.common.model.DocumentSummary
import dev.pumpkinlabs.pulp.core.data.AppLanguage
import dev.pumpkinlabs.pulp.core.data.PulpGraph
import dev.pumpkinlabs.pulp.core.rust.FormatInfo
import dev.pumpkinlabs.pulp.core.ui.components.AnimatedBlobBackground
import dev.pumpkinlabs.pulp.core.ui.components.AnimatedProgressBar
import dev.pumpkinlabs.pulp.core.ui.components.CoverArt
import dev.pumpkinlabs.pulp.core.ui.components.GlassSurface
import dev.pumpkinlabs.pulp.core.ui.components.PulpIcon
import dev.pumpkinlabs.pulp.core.ui.components.PulpIconView
import dev.pumpkinlabs.pulp.core.ui.components.PulpPill
import dev.pumpkinlabs.pulp.core.ui.components.SheetScrim
import dev.pumpkinlabs.pulp.core.ui.components.SpringPressBox
import dev.pumpkinlabs.pulp.core.ui.i18n.LocalPulpStrings
import dev.pumpkinlabs.pulp.core.ui.i18n.PulpStrings
import dev.pumpkinlabs.pulp.core.ui.motion.LocalReduceMotion
import dev.pumpkinlabs.pulp.core.ui.motion.PulpMotion
import dev.pumpkinlabs.pulp.core.ui.text.asTextDirection
import dev.pumpkinlabs.pulp.core.ui.text.contentDirection
import dev.pumpkinlabs.pulp.core.ui.theme.LocalPulpColors
import dev.pumpkinlabs.pulp.core.ui.theme.PulpColors
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

@Composable
fun LibraryScreen(
    onOpenBook: (DocumentSummary, Int?) -> Unit,
    onOpenStudy: () -> Unit = {},
    onOpenBackup: () -> Unit = {},
    viewModel: LibraryViewModel = viewModel(),
    sharedTransitionScope: SharedTransitionScope? = null,
    animatedVisibilityScope: AnimatedVisibilityScope? = null,
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val strings = LocalPulpStrings.current
    val colors = LocalPulpColors.current
    val context = androidx.compose.ui.platform.LocalContext.current
    val graph = remember(context) { PulpGraph.get(context) }
    val store = graph.store

    // Decorative loops (blob drift, header pulse, FAB ring, hero float) start one frame after the
    // library data is on screen: while starting up on a software GPU every animated frame competes
    // with the frame that makes the library tappable.
    var settled by remember { mutableStateOf(false) }
    LaunchedEffect(state.loading) {
        if (!state.loading) {
            androidx.compose.runtime.withFrameNanos { }
            settled = true
        }
    }
    // Cold-start evidence: time from process start to the first drawn library frame with data.
    var startLogged by remember { mutableStateOf(false) }
    LaunchedEffect(state.loading) {
        if (!state.loading && !startLogged) {
            startLogged = true
            androidx.compose.runtime.withFrameNanos { }
            val elapsed = android.os.SystemClock.uptimeMillis() - android.os.Process.getStartUptimeMillis()
            android.util.Log.i("PulpStart", "cold_start_to_library_ms=$elapsed")
        }
    }
    // Warm PDFium and the Rust core in the background once the library is on screen so the first
    // book open and first import do not pay for loading native libraries.
    LaunchedEffect(Unit) {
        androidx.compose.runtime.withFrameNanos { }
        kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
            runCatching { graph.pdfEngine.warmUp() }
            runCatching { dev.pumpkinlabs.pulp.core.rust.PulpCore.version() }
        }
    }

    val hitBooks = remember(state.allBooks) { state.allBooks.associateBy { it.id } }
    var sheetBook by remember { mutableStateOf<DocumentSummary?>(null) }
    var rejected by remember { mutableStateOf<FormatInfo?>(null) }
    var toast by remember { mutableStateOf<String?>(null) }
    var lastDeleted by remember { mutableStateOf<DocumentSummary?>(null) }
    var showSort by remember { mutableStateOf(false) }

    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { uris ->
        viewModel.importUris(uris)
    }

    LaunchedEffect(Unit) {
        viewModel.events.collect { event ->
            when (event) {
                is LibraryEvent.Rejected -> rejected = event.format
                is LibraryEvent.Failed -> toast = strings.importFailed
                is LibraryEvent.Imported -> toast = null
                is LibraryEvent.Deleted -> {
                    lastDeleted = event.document
                    toast = strings.deletedToast
                }
                LibraryEvent.Restored -> {
                    lastDeleted = null
                    toast = strings.restoredToast
                }
            }
        }
    }

    LaunchedEffect(lastDeleted) {
        if (lastDeleted != null) {
            delay(4500)
            lastDeleted = null
            toast = null
        }
    }
    LaunchedEffect(toast) {
        if (toast != null && lastDeleted == null) {
            delay(2600)
            toast = null
        }
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(colors.paper)
            .testTag("library_root"),
    ) {
        AnimatedBlobBackground(enabled = settled)
        LazyVerticalGrid(
            columns = if (state.viewMode == LibraryViewMode.GRID) GridCells.Fixed(2) else GridCells.Fixed(1),
            modifier = Modifier.fillMaxSize().statusBarsPadding(),
            contentPadding = PaddingValues(start = 20.dp, end = 20.dp, top = 8.dp, bottom = 132.dp),
            horizontalArrangement = Arrangement.spacedBy(14.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            item(span = { GridItemSpan(maxLineSpan) }, key = "header") {
                LibraryHeader(
                    state = state,
                    strings = strings,
                    colors = colors,
                    animate = settled,
                    onToggleLanguage = viewModel::toggleLanguage,
                    onToggleDark = viewModel::toggleDark,
                    onStudy = onOpenStudy,
                    onBackup = onOpenBackup,
                )
            }
            item(span = { GridItemSpan(maxLineSpan) }, key = "search") {
                SearchField(
                    query = state.query,
                    onQueryChange = viewModel::setQuery,
                    strings = strings,
                    colors = colors,
                )
            }
            val hero = state.continueBook
            if (hero != null && !state.loading && state.allBooks.isNotEmpty()) {
                item(span = { GridItemSpan(maxLineSpan) }, key = "hero") {
                    ContinueHero(
                        book = hero,
                        hasStarted = hero.lastOpenedAt != null,
                        animate = settled,
                        strings = strings,
                        colors = colors,
                        coverFile = store.coverFile(hero.coverFile),
                        sharedTransitionScope = sharedTransitionScope,
                        animatedVisibilityScope = animatedVisibilityScope,
                        onClick = { onOpenBook(hero, null) },
                    )
                }
            }
            if (state.allBooks.isNotEmpty()) {
                item(span = { GridItemSpan(maxLineSpan) }, key = "filters") {
                    FilterRow(
                        state = state,
                        strings = strings,
                        colors = colors,
                        showSort = showSort,
                        onShowSort = { showSort = it },
                        onFilter = viewModel::setFilter,
                        onSort = viewModel::setSort,
                        onToggleView = {
                            viewModel.setViewMode(if (state.viewMode == LibraryViewMode.GRID) LibraryViewMode.LIST else LibraryViewMode.GRID)
                        },
                    )
                }
            }
            val showTextHits = state.query.trim().length >= 2 && state.textHits.isNotEmpty()
            val textHitsFirst = showTextHits && state.visibleBooks.isEmpty()
            if (textHitsFirst) {
                item(span = { GridItemSpan(maxLineSpan) }, key = "text_hits") {
                    TextSearchSection(
                        hits = state.textHits,
                        books = hitBooks,
                        strings = strings,
                        colors = colors,
                        onOpenHit = { book, page -> onOpenBook(book, page) },
                    )
                }
            }
            if (!state.loading && state.allBooks.isEmpty()) {
                item(span = { GridItemSpan(maxLineSpan) }, key = "empty") {
                    EmptyLibrary(strings = strings, colors = colors, onAdd = { picker.launch(arrayOf("*/*")) })
                }
            } else if (state.visibleBooks.isEmpty() && !state.loading && state.textHits.isEmpty()) {
                item(span = { GridItemSpan(maxLineSpan) }, key = "no_results") {
                    NoResults(strings = strings, colors = colors)
                }
            } else if (state.viewMode == LibraryViewMode.GRID) {
                itemsIndexed(state.visibleBooks, key = { _, book -> book.id }) { index, book ->
                    BookCard(
                        book = book,
                        index = index,
                        strings = strings,
                        colors = colors,
                        coverFile = store.coverFile(book.coverFile),
                        modifier = Modifier.animateItem(),
                        onClick = { onOpenBook(book, null) },
                        onLongClick = { sheetBook = book },
                        onToggleFavorite = { viewModel.toggleFavorite(book) },
                    )
                }
            } else {
                itemsIndexed(state.visibleBooks, key = { _, book -> book.id }) { _, book ->
                    SwipeableBookRow(
                        book = book,
                        strings = strings,
                        colors = colors,
                        coverFile = store.coverFile(book.coverFile),
                        modifier = Modifier.animateItem(),
                        onClick = { onOpenBook(book, null) },
                        onToggleFavorite = { viewModel.toggleFavorite(book) },
                        onDelete = { viewModel.delete(book) },
                    )
                }
            }
            if (showTextHits && !textHitsFirst) {
                item(span = { GridItemSpan(maxLineSpan) }, key = "text_hits") {
                    TextSearchSection(
                        hits = state.textHits,
                        books = hitBooks,
                        strings = strings,
                        colors = colors,
                        onOpenHit = { book, page -> onOpenBook(book, page) },
                    )
                }
            }
        }

        // Add button
        Box(
            modifier = Modifier
                .align(Alignment.BottomEnd)
                .navigationBarsPadding()
                .padding(end = 22.dp, bottom = 24.dp),
        ) {
            AddFab(
                strings = strings,
                colors = colors,
                busy = state.importing,
                animate = settled,
                onClick = { picker.launch(arrayOf("*/*")) },
            )
        }

        // Toast with undo
        AnimatedVisibility(
            visible = toast != null,
            modifier = Modifier.align(Alignment.BottomCenter).navigationBarsPadding().padding(bottom = 28.dp),
            enter = slideInVertically(tween(280)) { it / 2 } + fadeIn(tween(200)) + scaleIn(initialScale = 0.92f),
            exit = slideOutVertically(tween(200)) { it / 2 } + fadeOut(tween(160)) + scaleOut(targetScale = 0.94f),
        ) {
            ToastPill(
                message = toast.orEmpty(),
                actionLabel = if (lastDeleted != null) strings.undoAction else null,
                colors = colors,
                onAction = { lastDeleted?.let { viewModel.restore(it.id) } },
            )
        }

        // Long-press action sheet
        val selected = sheetBook
        AnimatedVisibility(
            visible = selected != null,
            enter = fadeIn(tween(180)),
            exit = fadeOut(tween(160)),
        ) {
            SheetScrim(visible = selected != null, onClick = { sheetBook = null })
        }
        AnimatedVisibility(
            visible = selected != null,
            modifier = Modifier.align(Alignment.BottomCenter),
            enter = slideInVertically(tween(340)) { it } + fadeIn(tween(200)),
            exit = slideOutVertically(tween(240)) { it } + fadeOut(tween(160)),
        ) {
            if (selected != null) {
                BookActionSheet(
                    book = selected,
                    strings = strings,
                    colors = colors,
                    onOpen = { sheetBook = null; onOpenBook(selected, null) },
                    onFavorite = { viewModel.toggleFavorite(selected); sheetBook = null },
                    onDelete = { sheetBook = null; viewModel.delete(selected) },
                    onDismiss = { sheetBook = null },
                )
            }
        }

        // Rejection sheet
        val rejection = rejected
        AnimatedVisibility(visible = rejection != null, enter = fadeIn(tween(180)), exit = fadeOut(tween(160))) {
            SheetScrim(visible = rejection != null, onClick = { rejected = null })
        }
        AnimatedVisibility(
            visible = rejection != null,
            modifier = Modifier.align(Alignment.BottomCenter),
            enter = slideInVertically(tween(340)) { it } + fadeIn(tween(200)),
            exit = slideOutVertically(tween(240)) { it } + fadeOut(tween(160)),
        ) {
            if (rejection != null) {
                RejectionSheet(format = rejection, strings = strings, colors = colors, onDismiss = { rejected = null })
            }
        }
    }
}

@Composable
private fun LibraryHeader(
    state: LibraryUiState,
    strings: PulpStrings,
    colors: PulpColors,
    animate: Boolean,
    onToggleLanguage: () -> Unit,
    onToggleDark: () -> Unit,
    onStudy: () -> Unit,
    onBackup: () -> Unit,
) {
    val reduce = LocalReduceMotion.current
    val pulse = if (reduce || !animate) null else rememberInfiniteTransition(label = "headerPulse").animateFloat(
        initialValue = 0.55f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(tween(1600, easing = LinearEasing), RepeatMode.Reverse),
        label = "pulse",
    )
    Row(
        modifier = Modifier.fillMaxWidth().padding(top = 10.dp, bottom = 2.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = strings.libraryTitle,
                    style = androidx.compose.material3.MaterialTheme.typography.headlineLarge,
                    color = colors.ink,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Spacer(Modifier.width(8.dp))
                Box(
                    modifier = Modifier
                        .size(10.dp)
                        .clip(CircleShape)
                        .background(colors.pumpkin)
                        .graphicsLayer {
                            alpha = pulse?.value ?: 0.85f
                            scaleX = 0.85f + 0.2f * (pulse?.value ?: 0.7f)
                            scaleY = 0.85f + 0.2f * (pulse?.value ?: 0.7f)
                        },
                )
            }
            AnimatedContent(
                targetState = state.allBooks.size to state.readingCount,
                transitionSpec = { fadeIn(tween(220)) togetherWith fadeOut(tween(160)) },
                label = "subtitle",
            ) { (count, reading) ->
                Text(
                    text = strings.librarySubtitle(count, reading),
                    style = androidx.compose.material3.MaterialTheme.typography.bodyMedium,
                    color = colors.inkMuted,
                )
            }
        }
        SpringPressBox(
            onClick = onBackup,
            contentDescription = strings.backupTitle,
            testTag = "backup_button",
        ) {
            GlassSurface(cornerRadius = 999.dp) {
                Box(modifier = Modifier.size(42.dp), contentAlignment = Alignment.Center) {
                    PulpIconView(icon = PulpIcon.LOCK, contentDescription = null, tint = colors.ink, size = 19.dp)
                }
            }
        }
        Spacer(Modifier.width(8.dp))
        SpringPressBox(
            onClick = onStudy,
            contentDescription = strings.studyTitle,
            testTag = "study_button",
        ) {
            GlassSurface(cornerRadius = 999.dp) {
                Box(modifier = Modifier.size(42.dp), contentAlignment = Alignment.Center) {
                    PulpIconView(icon = PulpIcon.BOOK, contentDescription = null, tint = colors.ink, size = 19.dp)
                }
            }
        }
        Spacer(Modifier.width(8.dp))
        SpringPressBox(
            onClick = onToggleLanguage,
            contentDescription = strings.switchLanguage,
            testTag = "language_toggle",
        ) {
            GlassSurface(cornerRadius = 999.dp) {
                Row(
                    modifier = Modifier.padding(horizontal = 13.dp, vertical = 9.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Text(
                        text = if (state.language == AppLanguage.FA) "EN" else "فا",
                        style = androidx.compose.material3.MaterialTheme.typography.labelLarge,
                        color = colors.pumpkin,
                        fontWeight = FontWeight.Bold,
                    )
                }
            }
        }
        Spacer(Modifier.width(8.dp))
        SpringPressBox(
            onClick = onToggleDark,
            contentDescription = strings.toggleAppearance,
            testTag = "appearance_toggle",
        ) {
            GlassSurface(cornerRadius = 999.dp) {
                Box(modifier = Modifier.size(42.dp), contentAlignment = Alignment.Center) {
                    AnimatedContent(
                        targetState = state.dark,
                        transitionSpec = {
                            (scaleIn(initialScale = 0.6f) + fadeIn(tween(200))) togetherWith
                                (scaleOut(targetScale = 0.6f) + fadeOut(tween(160)))
                        },
                        label = "appearance",
                    ) { dark ->
                        PulpIconView(
                            icon = if (dark) PulpIcon.SUN else PulpIcon.MOON,
                            contentDescription = null,
                            tint = if (dark) colors.amber else colors.violet,
                            size = 20.dp,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun SearchField(
    query: String,
    onQueryChange: (String) -> Unit,
    strings: PulpStrings,
    colors: PulpColors,
) {
    val focusManager = LocalFocusManager.current
    val focused = remember { mutableStateOf(false) }
    val borderColor by animateColorAsState(
        targetValue = if (focused.value) colors.pumpkin else colors.hairline,
        animationSpec = tween(200),
        label = "searchBorder",
    )
    val shape = RoundedCornerShape(20.dp)
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(shape)
            .background(colors.paperRaised)
            .border(if (focused.value) 1.6.dp else 1.dp, borderColor, shape)
            .padding(horizontal = 14.dp, vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        PulpIconView(icon = PulpIcon.SEARCH, contentDescription = null, tint = colors.inkMuted, size = 20.dp)
        Spacer(Modifier.width(10.dp))
        Box(modifier = Modifier.weight(1f)) {
            if (query.isEmpty()) {
                Text(
                    text = strings.searchPlaceholder,
                    style = androidx.compose.material3.MaterialTheme.typography.bodyLarge,
                    color = colors.inkMuted.copy(alpha = 0.75f),
                )
            }
            BasicTextField(
                value = query,
                onValueChange = onQueryChange,
                singleLine = true,
                textStyle = TextStyle(
                    color = colors.ink,
                    fontSize = 15.sp,
                    fontFamily = androidx.compose.ui.text.font.FontFamily.Default,
                ),
                cursorBrush = androidx.compose.ui.graphics.SolidColor(colors.pumpkin),
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                keyboardActions = KeyboardActions(onSearch = { focusManager.clearFocus() }),
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(vertical = 11.dp)
                    .onFocusChanged { focused.value = it.isFocused }
                    .testTag("search_field")
                    .semantics { contentDescription = strings.searchPlaceholder },
            )
        }
        AnimatedVisibility(
            visible = query.isNotEmpty(),
            enter = scaleIn(initialScale = 0.5f) + fadeIn(),
            exit = scaleOut(targetScale = 0.5f) + fadeOut(),
        ) {
            SpringPressBox(
                onClick = { onQueryChange("") },
                contentDescription = strings.clearSearch,
                testTag = "search_clear",
            ) {
                Box(
                    modifier = Modifier.size(28.dp).clip(CircleShape).background(colors.hairline.copy(alpha = 0.6f)),
                    contentAlignment = Alignment.Center,
                ) {
                    PulpIconView(icon = PulpIcon.CLOSE, contentDescription = null, tint = colors.inkMuted, size = 14.dp, strokeWidth = 2.2f)
                }
            }
        }
    }
}

@Composable
private fun ContinueHero(
    book: DocumentSummary,
    hasStarted: Boolean,
    animate: Boolean,
    strings: PulpStrings,
    colors: PulpColors,
    coverFile: java.io.File?,
    sharedTransitionScope: SharedTransitionScope?,
    animatedVisibilityScope: AnimatedVisibilityScope?,
    onClick: () -> Unit,
) {
    val reduce = LocalReduceMotion.current
    val float = if (reduce || !animate) null else rememberInfiniteTransition(label = "heroFloat").animateFloat(
        initialValue = -3f,
        targetValue = 3f,
        animationSpec = infiniteRepeatable(tween(4500, easing = LinearEasing), RepeatMode.Reverse),
        label = "float",
    )
    val shape = RoundedCornerShape(28.dp)
    val density = LocalDensity.current
    SpringPressBox(
        onClick = onClick,
        contentDescription = "${strings.continueReading}: ${book.title}",
        testTag = "continue_card",
        modifier = Modifier
            .fillMaxWidth()
            .clip(shape)
            .background(Brush.linearGradient(listOf(colors.heroStart, colors.heroEnd)))
            .border(1.dp, Color.White.copy(alpha = 0.16f), shape),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(18.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(
                modifier = Modifier
                    .width(92.dp)
                    .height(126.dp)
                    .graphicsLayer { translationY = with(density) { (float?.value ?: 0f).dp.toPx() } },
            ) {
                Box(
                    modifier = Modifier
                        .matchParentSize()
                        .padding(start = 6.dp, top = 6.dp)
                        .clip(RoundedCornerShape(14.dp))
                        .background(Color.Black.copy(alpha = 0.16f)),
                )
                val coverModifier = if (sharedTransitionScope != null && animatedVisibilityScope != null) {
                    with(sharedTransitionScope) {
                        Modifier.sharedElement(
                            sharedContentState = rememberSharedContentState(key = "cover-${book.id}"),
                            animatedVisibilityScope = animatedVisibilityScope,
                        )
                    }
                } else {
                    Modifier
                }
                CoverArt(
                    file = coverFile,
                    modifier = coverModifier.fillMaxSize().clip(RoundedCornerShape(14.dp)),
                    cornerRadius = 14.dp,
                    fallbackColor = Color.White.copy(alpha = 0.35f),
                )
            }
            Spacer(Modifier.width(16.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = if (hasStarted) strings.continueReading else strings.startReading,
                    style = androidx.compose.material3.MaterialTheme.typography.labelMedium,
                    color = Color.White.copy(alpha = 0.86f),
                )
                Spacer(Modifier.height(4.dp))
                Text(
                    text = book.title,
                    style = androidx.compose.material3.MaterialTheme.typography.titleLarge,
                    color = Color.White,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
                if (book.author.isNotBlank()) {
                    Text(
                        text = book.author,
                        style = androidx.compose.material3.MaterialTheme.typography.bodySmall,
                        color = Color.White.copy(alpha = 0.82f),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                Spacer(Modifier.height(12.dp))
                AnimatedProgressBar(progress = book.readingProgress, height = 8.dp)
                Spacer(Modifier.height(10.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        text = strings.readPercent(book.readingProgress),
                        style = androidx.compose.material3.MaterialTheme.typography.titleMedium,
                        color = Color.White,
                    )
                    Spacer(Modifier.weight(1f))
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(999.dp))
                            .background(Color.White)
                            .padding(start = 14.dp, end = 10.dp, top = 8.dp, bottom = 8.dp),
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            Text(
                                text = strings.continueAction,
                                style = androidx.compose.material3.MaterialTheme.typography.labelLarge,
                                color = colors.pumpkin,
                                fontWeight = FontWeight.Bold,
                            )
                            PulpIconView(icon = PulpIcon.CHEVRON_END, contentDescription = null, tint = colors.pumpkin, size = 16.dp, strokeWidth = 2.4f)
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun FilterRow(
    state: LibraryUiState,
    strings: PulpStrings,
    colors: PulpColors,
    showSort: Boolean,
    onShowSort: (Boolean) -> Unit,
    onFilter: (LibraryFilter) -> Unit,
    onSort: (LibrarySort) -> Unit,
    onToggleView: () -> Unit,
) {
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            PulpPill(
                text = "${strings.filterAll} · ${strings.num(state.allBooks.size)}",
                selected = state.filter == LibraryFilter.ALL,
                onClick = { onFilter(LibraryFilter.ALL) },
                testTag = "filter_all",
            )
            PulpPill(
                text = "${strings.filterReading} · ${strings.num(state.readingCount)}",
                selected = state.filter == LibraryFilter.READING,
                onClick = { onFilter(LibraryFilter.READING) },
                testTag = "filter_reading",
            )
            PulpPill(
                text = "${strings.filterFavorites} · ${strings.num(state.favoriteCount)}",
                selected = state.filter == LibraryFilter.FAVORITES,
                onClick = { onFilter(LibraryFilter.FAVORITES) },
                testTag = "filter_favorites",
            )
            PulpPill(
                text = "${strings.filterFinished} · ${strings.num(state.finishedCount)}",
                selected = state.filter == LibraryFilter.FINISHED,
                onClick = { onFilter(LibraryFilter.FINISHED) },
                testTag = "filter_finished",
            )
        }
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Box {
                SpringPressBox(
                    onClick = { onShowSort(true) },
                    contentDescription = strings.sortLabel,
                    testTag = "sort_button",
                ) {
                    GlassSurface(cornerRadius = 999.dp) {
                        Row(
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            PulpIconView(icon = PulpIcon.SORT, contentDescription = null, tint = colors.inkMuted, size = 16.dp)
                            Text(
                                text = when (state.sort) {
                                    LibrarySort.RECENT_READ -> strings.sortRecentRead
                                    LibrarySort.RECENT_ADDED -> strings.sortRecentAdded
                                    LibrarySort.TITLE -> strings.sortTitle
                                    LibrarySort.PROGRESS -> strings.sortProgress
                                },
                                style = androidx.compose.material3.MaterialTheme.typography.labelMedium,
                                color = colors.inkMuted,
                            )
                        }
                    }
                }
                DropdownMenu(
                    expanded = showSort,
                    onDismissRequest = { onShowSort(false) },
                    containerColor = colors.paperRaised,
                ) {
                    listOf(
                        LibrarySort.RECENT_READ to strings.sortRecentRead,
                        LibrarySort.RECENT_ADDED to strings.sortRecentAdded,
                        LibrarySort.TITLE to strings.sortTitle,
                        LibrarySort.PROGRESS to strings.sortProgress,
                    ).forEach { (sort, label) ->
                        DropdownMenuItem(
                            text = {
                                Text(
                                    text = label,
                                    color = if (state.sort == sort) colors.pumpkin else colors.ink,
                                    fontWeight = if (state.sort == sort) FontWeight.Bold else FontWeight.Normal,
                                )
                            },
                            onClick = {
                                onSort(sort)
                                onShowSort(false)
                            },
                        )
                    }
                }
            }
            Spacer(Modifier.weight(1f))
            SpringPressBox(
                onClick = onToggleView,
                contentDescription = if (state.viewMode == LibraryViewMode.GRID) strings.viewList else strings.viewGrid,
                testTag = "view_toggle",
            ) {
                GlassSurface(cornerRadius = 999.dp) {
                    Box(modifier = Modifier.size(38.dp), contentAlignment = Alignment.Center) {
                        AnimatedContent(
                            targetState = state.viewMode,
                            transitionSpec = { (scaleIn(initialScale = 0.6f) + fadeIn(tween(180))) togetherWith (scaleOut(targetScale = 0.6f) + fadeOut(tween(140))) },
                            label = "viewMode",
                        ) { mode ->
                            PulpIconView(
                                icon = if (mode == LibraryViewMode.GRID) PulpIcon.LIST else PulpIcon.GRID,
                                contentDescription = null,
                                tint = colors.inkMuted,
                                size = 18.dp,
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun BookCard(
    book: DocumentSummary,
    index: Int,
    strings: PulpStrings,
    colors: PulpColors,
    coverFile: java.io.File?,
    modifier: Modifier = Modifier,
    onClick: () -> Unit,
    onLongClick: () -> Unit,
    onToggleFavorite: () -> Unit,
) {
    val reduce = LocalReduceMotion.current
    val density = LocalDensity.current
    var entered by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) {
        if (!reduce) delay((index.coerceAtMost(8)) * 45L)
        entered = true
    }
    val appear by animateFloatAsState(if (entered) 1f else 0f, animationSpec = if (reduce) tween(60) else PulpMotion.enter, label = "appear")
    val heartScale = remember { Animatable(1f) }
    LaunchedEffect(book.favorite) {
        if (book.favorite) {
            heartScale.snapTo(1.5f)
            heartScale.animateTo(1f, PulpMotion.pop)
        }
    }
    Column(
        modifier = modifier
            .graphicsLayer {
                alpha = appear.coerceIn(0f, 1f)
                translationY = (1f - appear) * with(density) { 26.dp.toPx() }
                val s = 0.96f + 0.04f * appear
                scaleX = s
                scaleY = s
            },
    ) {
        SpringPressBox(
            onClick = onClick,
            onLongClick = onLongClick,
            contentDescription = book.title,
            testTag = "book_${book.id}",
            modifier = Modifier.fillMaxWidth(),
        ) {
            Box(modifier = Modifier.fillMaxWidth().aspectRatio(0.72f)) {
                // Paper stack layers for depth
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(start = 7.dp, top = 8.dp)
                        .clip(RoundedCornerShape(16.dp))
                        .background(colors.hairline.copy(alpha = 0.65f))
                        .graphicsLayer { rotationZ = 2.2f },
                )
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(end = 6.dp, bottom = 7.dp)
                        .clip(RoundedCornerShape(16.dp))
                        .background(colors.paperRaised)
                        .graphicsLayer { rotationZ = -1.6f },
                )
                CoverArt(
                    file = coverFile,
                    modifier = Modifier
                        .fillMaxSize()
                        .clip(RoundedCornerShape(16.dp)),
                    cornerRadius = 16.dp,
                )
                // Format badge
                Box(
                    modifier = Modifier
                        .align(Alignment.BottomEnd)
                        .padding(8.dp)
                        .clip(RoundedCornerShape(8.dp))
                        .background(Color.Black.copy(alpha = 0.55f))
                        .padding(horizontal = 7.dp, vertical = 3.dp),
                ) {
                    Text(
                        text = strings.formatBadgeFor(book.mimeType),
                        style = androidx.compose.material3.MaterialTheme.typography.labelSmall,
                        color = Color.White,
                        fontWeight = FontWeight.Bold,
                    )
                }
                // Favorite badge
                Box(
                    modifier = Modifier
                        .align(Alignment.TopStart)
                        .padding(8.dp)
                        .graphicsLayer { scaleX = heartScale.value; scaleY = heartScale.value },
                ) {
                    SpringPressBox(
                        onClick = onToggleFavorite,
                        contentDescription = if (book.favorite) strings.favoriteRemove else strings.favoriteAdd,
                        testTag = "fav_${book.id}",
                    ) {
                        Box(
                            modifier = Modifier
                                .size(32.dp)
                                .clip(CircleShape)
                                .background(if (book.favorite) colors.berry else Color.Black.copy(alpha = 0.38f)),
                            contentAlignment = Alignment.Center,
                        ) {
                            PulpIconView(
                                icon = PulpIcon.HEART,
                                contentDescription = null,
                                tint = Color.White,
                                size = 16.dp,
                                filled = book.favorite,
                                strokeWidth = 2.1f,
                            )
                        }
                    }
                }
                if (book.readingProgress > 0.001f) {
                    Box(
                        modifier = Modifier
                            .align(Alignment.BottomStart)
                            .padding(start = 10.dp, end = 10.dp, bottom = 4.dp)
                            .fillMaxWidth()
                            .height(4.dp)
                            .clip(RoundedCornerShape(999.dp))
                            .background(Color.White.copy(alpha = 0.35f)),
                    ) {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth(book.readingProgress.coerceIn(0f, 1f))
                                .height(4.dp)
                                .clip(RoundedCornerShape(999.dp))
                                .background(colors.pumpkin),
                        )
                    }
                }
            }
        }
        Spacer(Modifier.height(8.dp))
        Text(
            text = book.title,
            style = androidx.compose.material3.MaterialTheme.typography.titleSmall,
            color = colors.ink,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
        )
        Text(
            text = book.author.ifBlank { libraryMetaLabel(book, strings) },
            style = androidx.compose.material3.MaterialTheme.typography.bodySmall,
            color = colors.inkMuted,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
private fun SwipeableBookRow(
    book: DocumentSummary,
    strings: PulpStrings,
    colors: PulpColors,
    coverFile: java.io.File?,
    modifier: Modifier = Modifier,
    onClick: () -> Unit,
    onToggleFavorite: () -> Unit,
    onDelete: () -> Unit,
) {
    val density = LocalDensity.current
    val revealPx = with(density) { 84.dp.toPx() }
    val offsetX = remember { Animatable(0f) }
    val scope = rememberCoroutineScope()
    val shape = RoundedCornerShape(20.dp)
    Box(modifier = modifier.fillMaxWidth().height(96.dp).clip(shape)) {
        // Background actions
        Row(modifier = Modifier.fillMaxSize(), verticalAlignment = Alignment.CenterVertically) {
            Box(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxSize()
                    .background(colors.amber.copy(alpha = 0.9f))
                    .pointerInput(Unit) { detectTapGestures { if (offsetX.value > revealPx * 0.4f) { scope.launch { offsetX.animateTo(0f, PulpMotion.settle); onToggleFavorite() } } } },
                contentAlignment = Alignment.CenterStart,
            ) {
                Row(modifier = Modifier.padding(horizontal = 16.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    PulpIconView(icon = PulpIcon.HEART, contentDescription = null, tint = Color.White, size = 18.dp, filled = true)
                    Text(strings.swipeFavoriteHint, color = Color.White, style = androidx.compose.material3.MaterialTheme.typography.labelMedium)
                }
            }
            Box(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxSize()
                    .background(colors.berry)
                    .pointerInput(Unit) { detectTapGestures { if (offsetX.value < -revealPx * 0.4f) { scope.launch { offsetX.animateTo(0f, PulpMotion.settle); onDelete() } } } },
                contentAlignment = Alignment.CenterEnd,
            ) {
                Row(modifier = Modifier.padding(horizontal = 16.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(strings.swipeDeleteHint, color = Color.White, style = androidx.compose.material3.MaterialTheme.typography.labelMedium)
                    PulpIconView(icon = PulpIcon.TRASH, contentDescription = null, tint = Color.White, size = 18.dp)
                }
            }
        }
        Row(
            modifier = Modifier
                .fillMaxSize()
                .graphicsLayer { translationX = offsetX.value }
                .clip(shape)
                .background(colors.paperRaised)
                .border(1.dp, colors.hairline, shape)
                .pointerInput(Unit) {
                    detectHorizontalDragGestures(
                        onDragEnd = {
                            scope.launch {
                                val target = when {
                                    offsetX.value > revealPx * 0.55f -> revealPx
                                    offsetX.value < -revealPx * 0.55f -> -revealPx
                                    else -> 0f
                                }
                                offsetX.animateTo(target, PulpMotion.settle)
                            }
                        },
                    ) { change, dragAmount ->
                        change.consume()
                        scope.launch {
                            offsetX.snapTo((offsetX.value + dragAmount).coerceIn(-revealPx, revealPx))
                        }
                    }
                }
                .pointerInput(Unit) { detectTapGestures(onTap = { if (offsetX.value == 0f) onClick() else scope.launch { offsetX.animateTo(0f, PulpMotion.settle) } }) }
                .padding(10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            CoverArt(file = coverFile, modifier = Modifier.width(54.dp).height(74.dp), cornerRadius = 10.dp)
            Spacer(Modifier.width(14.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(book.title, style = androidx.compose.material3.MaterialTheme.typography.titleSmall, color = colors.ink, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(
                    text = book.author.ifBlank { libraryMetaLabel(book, strings) },
                    style = androidx.compose.material3.MaterialTheme.typography.bodySmall,
                    color = colors.inkMuted,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Spacer(Modifier.height(8.dp))
                Box(modifier = Modifier.fillMaxWidth().height(5.dp).clip(RoundedCornerShape(999.dp)).background(colors.hairline)) {
                    Box(modifier = Modifier.fillMaxWidth(book.readingProgress.coerceIn(0f, 1f)).height(5.dp).clip(RoundedCornerShape(999.dp)).background(colors.pumpkin))
                }
            }
            Spacer(Modifier.width(10.dp))
            Text(strings.readPercent(book.readingProgress), style = androidx.compose.material3.MaterialTheme.typography.labelMedium, color = colors.inkMuted)
        }
    }
}

@Composable
private fun AddFab(strings: PulpStrings, colors: PulpColors, busy: Boolean, animate: Boolean, onClick: () -> Unit) {
    val reduce = LocalReduceMotion.current
    val ring = if (reduce || !animate) null else rememberInfiniteTransition(label = "fabRing").animateFloat(0f, 1f, infiniteRepeatable(tween(2200, easing = LinearEasing), RepeatMode.Restart), label = "ring")
    Box(contentAlignment = Alignment.Center) {
        // Soft halo instead of an elevation shadow: one less shader pipeline on the first frame.
        Box(
            modifier = Modifier
                .size(74.dp)
                .clip(CircleShape)
                .background(colors.pumpkin.copy(alpha = 0.16f)),
        )
        if (ring != null) {
            Canvas(modifier = Modifier.size(96.dp)) {
                val t = ring.value
                drawCircle(colors.pumpkin.copy(alpha = (1f - t) * 0.28f), radius = size.minDimension * (0.34f + 0.16f * t))
            }
        }
        SpringPressBox(
            onClick = onClick,
            contentDescription = if (busy) strings.importing else strings.addDocument,
            testTag = "add_button",
            enabled = !busy,
        ) {
            Box(
                modifier = Modifier
                    .size(62.dp)
                    .clip(CircleShape)
                    .background(Brush.linearGradient(listOf(colors.pumpkin, colors.amber))),
                contentAlignment = Alignment.Center,
            ) {
                if (busy) {
                    CircularProgressIndicator(modifier = Modifier.size(24.dp), color = Color.White, strokeWidth = 2.6.dp)
                } else {
                    PulpIconView(icon = PulpIcon.PLUS, contentDescription = null, tint = Color.White, size = 26.dp, strokeWidth = 2.6f)
                }
            }
        }
    }
}

@Composable
private fun ToastPill(message: String, actionLabel: String?, colors: PulpColors, onAction: () -> Unit) {
    Row(
        modifier = Modifier
            .clip(RoundedCornerShape(999.dp))
            .background(colors.ink)
            .padding(horizontal = 18.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        Text(message, color = colors.paper, style = androidx.compose.material3.MaterialTheme.typography.bodyMedium)
        if (actionLabel != null) {
            SpringPressBox(onClick = onAction, contentDescription = actionLabel, testTag = "undo_button") {
                Text(actionLabel, color = colors.amber, style = androidx.compose.material3.MaterialTheme.typography.labelLarge, fontWeight = FontWeight.Bold)
            }
        }
    }
}

@Composable
private fun BookActionSheet(
    book: DocumentSummary,
    strings: PulpStrings,
    colors: PulpColors,
    onOpen: () -> Unit,
    onFavorite: () -> Unit,
    onDelete: () -> Unit,
    onDismiss: () -> Unit,
) {
    val shape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp)
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .navigationBarsPadding()
            .clip(shape)
            .background(colors.paperRaised)
            .padding(horizontal = 20.dp, vertical = 18.dp)
            .testTag("action_sheet"),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Box(modifier = Modifier.align(Alignment.CenterHorizontally).width(44.dp).height(4.dp).clip(RoundedCornerShape(999.dp)).background(colors.hairline))
        Spacer(Modifier.height(6.dp))
        Text(book.title, style = androidx.compose.material3.MaterialTheme.typography.titleMedium, color = colors.ink, maxLines = 2, overflow = TextOverflow.Ellipsis)
        Spacer(Modifier.height(4.dp))
        SheetAction(icon = PulpIcon.BOOK, label = strings.openAction, tint = colors.pumpkin, colors = colors, testTag = "sheet_open", onClick = onOpen)
        SheetAction(
            icon = PulpIcon.HEART,
            label = if (book.favorite) strings.favoriteRemove else strings.favoriteAdd,
            tint = colors.berry,
            colors = colors,
            filled = book.favorite,
            testTag = "sheet_favorite",
            onClick = onFavorite,
        )
        SheetAction(icon = PulpIcon.TRASH, label = strings.deleteAction, tint = colors.berry, colors = colors, testTag = "sheet_delete", onClick = onDelete)
    }
}

@Composable
private fun SheetAction(
    icon: PulpIcon,
    label: String,
    tint: Color,
    colors: PulpColors,
    testTag: String,
    filled: Boolean = false,
    onClick: () -> Unit,
) {
    SpringPressBox(onClick = onClick, contentDescription = label, testTag = testTag, modifier = Modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(16.dp))
                .background(colors.paper)
                .padding(horizontal = 14.dp, vertical = 13.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            PulpIconView(icon = icon, contentDescription = null, tint = tint, size = 20.dp, filled = filled)
            Text(label, style = androidx.compose.material3.MaterialTheme.typography.titleSmall, color = colors.ink)
        }
    }
}

@Composable
private fun RejectionSheet(format: FormatInfo, strings: PulpStrings, colors: PulpColors, onDismiss: () -> Unit) {
    val shape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp)
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .navigationBarsPadding()
            .clip(shape)
            .background(colors.paperRaised)
            .padding(horizontal = 22.dp, vertical = 20.dp)
            .testTag("rejection_sheet"),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Box(modifier = Modifier.align(Alignment.CenterHorizontally).width(44.dp).height(4.dp).clip(RoundedCornerShape(999.dp)).background(colors.hairline))
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Box(
                modifier = Modifier.size(44.dp).clip(CircleShape).background(colors.amber.copy(alpha = 0.22f)),
                contentAlignment = Alignment.Center,
            ) {
                PulpIconView(icon = PulpIcon.WARNING, contentDescription = null, tint = colors.pumpkin, size = 22.dp)
            }
            Column(modifier = Modifier.weight(1f)) {
                Text(strings.rejectionTitle(format), style = androidx.compose.material3.MaterialTheme.typography.titleLarge, color = colors.ink)
                if (format.label.isNotBlank()) {
                    Text(format.label, style = androidx.compose.material3.MaterialTheme.typography.bodySmall, color = colors.inkMuted)
                }
            }
        }
        Text(strings.rejectionBody(format), style = androidx.compose.material3.MaterialTheme.typography.bodyLarge, color = colors.ink)
        val suggestion = strings.rejectionSuggestion(format)
        if (suggestion.isNotBlank()) {
            Text(suggestion, style = androidx.compose.material3.MaterialTheme.typography.bodyMedium, color = colors.inkMuted)
        }
        Spacer(Modifier.height(4.dp))
        SpringPressBox(onClick = onDismiss, contentDescription = strings.closeAction, testTag = "rejection_close", modifier = Modifier.fillMaxWidth()) {
            Box(
                modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(colors.pumpkin).padding(vertical = 14.dp),
                contentAlignment = Alignment.Center,
            ) {
                Text(strings.closeAction, color = Color.White, style = androidx.compose.material3.MaterialTheme.typography.labelLarge, fontWeight = FontWeight.Bold)
            }
        }
    }
}

@Composable
private fun EmptyLibrary(strings: PulpStrings, colors: PulpColors, onAdd: () -> Unit) {
    val reduce = LocalReduceMotion.current
    val float = if (reduce) null else rememberInfiniteTransition(label = "emptyFloat").animateFloat(-4f, 4f, infiniteRepeatable(tween(3200, easing = LinearEasing), RepeatMode.Reverse), label = "float")
    Column(
        modifier = Modifier.fillMaxWidth().padding(top = 26.dp, bottom = 20.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Canvas(modifier = Modifier.size(190.dp)) {
            val w = size.width
            val h = size.height
            val dy = (float?.value ?: 0f) * density
            // Stack of three books
            drawRoundRect(colors.hairline, Offset(w * 0.18f, h * 0.62f), Size(w * 0.64f, h * 0.12f), CornerRadius(14f, 14f))
            drawRoundRect(colors.paperRaised, Offset(w * 0.14f, h * 0.48f), Size(w * 0.72f, h * 0.13f), CornerRadius(14f, 14f))
            drawRoundRect(colors.pumpkin.copy(alpha = 0.9f), Offset(w * 0.22f, h * 0.34f), Size(w * 0.56f, h * 0.13f), CornerRadius(14f, 14f))
            // Floating bookmark
            drawRoundRect(colors.amber, Offset(w * 0.46f, h * 0.16f + dy), Size(w * 0.09f, h * 0.17f), CornerRadius(6f, 6f))
            // Sparkles
            drawCircle(colors.berry.copy(alpha = 0.6f), radius = 6f, center = Offset(w * 0.2f, h * 0.22f + dy))
            drawCircle(colors.teal.copy(alpha = 0.6f), radius = 4f, center = Offset(w * 0.82f, h * 0.28f - dy))
        }
        Spacer(Modifier.height(12.dp))
        Text(strings.emptyTitle, style = androidx.compose.material3.MaterialTheme.typography.headlineSmall, color = colors.ink)
        Spacer(Modifier.height(6.dp))
        Text(strings.emptyBody, style = androidx.compose.material3.MaterialTheme.typography.bodyLarge, color = colors.inkMuted)
        Spacer(Modifier.height(20.dp))
        SpringPressBox(onClick = onAdd, contentDescription = strings.emptyAction, testTag = "empty_add") {
            Row(
                modifier = Modifier.clip(RoundedCornerShape(999.dp)).background(colors.pumpkin).padding(horizontal = 24.dp, vertical = 14.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                PulpIconView(icon = PulpIcon.PLUS, contentDescription = null, tint = Color.White, size = 18.dp, strokeWidth = 2.4f)
                Text(strings.emptyAction, color = Color.White, style = androidx.compose.material3.MaterialTheme.typography.labelLarge, fontWeight = FontWeight.Bold)
            }
        }
        Spacer(Modifier.height(10.dp))
        Text(strings.libraryEmptyHint, style = androidx.compose.material3.MaterialTheme.typography.bodySmall, color = colors.inkMuted)
    }
}

@Composable
private fun NoResults(strings: PulpStrings, colors: PulpColors) {
    Column(
        modifier = Modifier.fillMaxWidth().padding(top = 48.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Box(modifier = Modifier.size(72.dp).clip(CircleShape).background(colors.hairline.copy(alpha = 0.5f)), contentAlignment = Alignment.Center) {
            PulpIconView(icon = PulpIcon.SEARCH, contentDescription = null, tint = colors.inkMuted, size = 30.dp)
        }
        Spacer(Modifier.height(14.dp))
        Text(strings.noResultsTitle, style = androidx.compose.material3.MaterialTheme.typography.titleLarge, color = colors.ink)
        Spacer(Modifier.height(4.dp))
        Text(strings.noResultsBody, style = androidx.compose.material3.MaterialTheme.typography.bodyMedium, color = colors.inkMuted)
    }
}

private fun libraryMetaLabel(book: DocumentSummary, strings: dev.pumpkinlabs.pulp.core.ui.i18n.PulpStrings): String =
    when (dev.pumpkinlabs.pulp.core.data.ReflowFormats.kindFor(book.mimeType)) {
        dev.pumpkinlabs.pulp.core.data.DocumentKind.PDF -> strings.pagesCount(book.pageCount)
        dev.pumpkinlabs.pulp.core.data.DocumentKind.REFLOW -> strings.chaptersCount(book.pageCount)
        dev.pumpkinlabs.pulp.core.data.DocumentKind.SHEET -> strings.sheetsCount(book.pageCount)
        dev.pumpkinlabs.pulp.core.data.DocumentKind.SLIDES -> strings.slidesCount(book.pageCount)
        dev.pumpkinlabs.pulp.core.data.DocumentKind.IMAGE -> strings.imageWord
        dev.pumpkinlabs.pulp.core.data.DocumentKind.COMIC -> strings.pagesCount(book.pageCount)
        dev.pumpkinlabs.pulp.core.data.DocumentKind.ARCHIVE -> strings.filesCount(book.pageCount)
        dev.pumpkinlabs.pulp.core.data.DocumentKind.MEDIA -> strings.mediaWord
        dev.pumpkinlabs.pulp.core.data.DocumentKind.SUBTITLE -> strings.cuesCount(book.pageCount)
        dev.pumpkinlabs.pulp.core.data.DocumentKind.CODE -> strings.linesCount(book.pageCount)
    }

@Composable
private fun TextSearchSection(
    hits: List<dev.pumpkinlabs.pulp.core.rust.SearchHitRecord>,
    books: Map<String, DocumentSummary>,
    strings: PulpStrings,
    colors: PulpColors,
    onOpenHit: (DocumentSummary, Int) -> Unit,
) {
    val layoutDirection = androidx.compose.ui.platform.LocalLayoutDirection.current
    Column(
        modifier = Modifier.fillMaxWidth().testTag("text_search_section"),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Text(
            text = strings.textResultsTitle,
            style = androidx.compose.material3.MaterialTheme.typography.labelLarge,
            color = colors.inkMuted,
            modifier = Modifier.fillMaxWidth(),
        )
        hits.forEachIndexed { index, hit ->
            val book = books[hit.docId] ?: return@forEachIndexed
            val shape = RoundedCornerShape(16.dp)
            val direction = contentDirection(hit.snippet, layoutDirection)
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(shape)
                    .background(colors.paperRaised)
                    .clickable { onOpenHit(book, hit.pageIndex.toInt()) }
                    .padding(horizontal = 14.dp, vertical = 10.dp)
                    .testTag("text_hit_$index"),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Text(
                        text = book.title,
                        style = androidx.compose.material3.MaterialTheme.typography.titleSmall,
                        color = colors.ink,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f),
                    )
                    Text(
                        text = strings.pageNumberLabel(hit.pageIndex.toInt() + 1),
                        style = androidx.compose.material3.MaterialTheme.typography.labelSmall,
                        color = colors.pumpkin,
                        maxLines = 1,
                    )
                }
                Text(
                    text = hit.snippet,
                    style = androidx.compose.material3.MaterialTheme.typography.bodySmall.copy(textDirection = direction.asTextDirection()),
                    color = colors.inkMuted,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        }
    }
}
