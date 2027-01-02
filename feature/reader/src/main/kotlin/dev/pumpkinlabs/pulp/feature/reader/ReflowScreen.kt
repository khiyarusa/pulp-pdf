package dev.pumpkinlabs.pulp.feature.reader

import android.graphics.BitmapFactory
import androidx.activity.compose.BackHandler
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import dev.pumpkinlabs.pulp.core.data.ReaderThemeName
import dev.pumpkinlabs.pulp.core.data.ReflowFontName
import dev.pumpkinlabs.pulp.core.rust.ReflowBlock
import dev.pumpkinlabs.pulp.core.rust.ReflowBlockKind
import dev.pumpkinlabs.pulp.core.rust.ReflowDocument
import dev.pumpkinlabs.pulp.core.ui.components.AnimatedProgressBar
import dev.pumpkinlabs.pulp.core.ui.components.PulpIcon
import dev.pumpkinlabs.pulp.core.ui.components.PulpIconView
import dev.pumpkinlabs.pulp.core.ui.components.PulpPill
import dev.pumpkinlabs.pulp.core.ui.components.SpringPressBox
import dev.pumpkinlabs.pulp.core.ui.i18n.LocalPulpStrings
import dev.pumpkinlabs.pulp.core.ui.i18n.PulpStrings
import dev.pumpkinlabs.pulp.core.ui.text.asTextDirection
import dev.pumpkinlabs.pulp.core.ui.text.contentDirection
import dev.pumpkinlabs.pulp.core.ui.theme.ReadingPalette
import dev.pumpkinlabs.pulp.core.ui.theme.readingPalette
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.math.roundToInt

private sealed interface ReflowRow {
    val key: String
    val chapter: Int

    data class Header(
        override val chapter: Int,
        val title: String,
        val show: Boolean,
        override val key: String,
    ) : ReflowRow

    data class Content(
        override val chapter: Int,
        val block: ReflowBlock,
        override val key: String,
    ) : ReflowRow
}

private class ReflowRows(val rows: List<ReflowRow>, val chapterOf: IntArray)

private fun buildRows(book: ReflowDocument): ReflowRows {
    val rows = ArrayList<ReflowRow>()
    val chapterOf = ArrayList<Int>()
    book.chapters.forEachIndexed { chapterIndex, chapter ->
        val title = chapter.title.trim()
        val firstHeading = chapter.blocks.firstOrNull()?.let { block ->
            if (block.kind == ReflowBlockKind.HEADING) block.text.trim() else null
        }
        val show = title.isNotEmpty() && title != firstHeading
        rows.add(ReflowRow.Header(chapterIndex, title, show, "h-$chapterIndex"))
        chapterOf.add(chapterIndex)
        chapter.blocks.forEachIndexed { blockIndex, block ->
            rows.add(ReflowRow.Content(chapterIndex, block, "b-$chapterIndex-$blockIndex"))
            chapterOf.add(chapterIndex)
        }
    }
    if (rows.isEmpty()) {
        rows.add(ReflowRow.Header(0, book.title, true, "h-empty"))
        chapterOf.add(0)
    }
    return ReflowRows(rows, chapterOf.toIntArray())
}

@Composable
fun ReflowScreen(
    documentId: String,
    onBack: () -> Unit,
    initialChapter: Int? = null,
    viewModel: ReflowViewModel = viewModel(key = "reflow-$documentId", factory = ReflowViewModel.factory(documentId, initialChapter)),
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val strings = LocalPulpStrings.current
    val palette = remember(state.readingTheme) { readingPalette(state.readingTheme) }
    val background by animateColorAsState(palette.background, animationSpec = tween(320), label = "reflowBackground")
    var tocOpen by remember { mutableStateOf(false) }
    var typeOpen by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()

    BackHandler {
        when {
            typeOpen -> typeOpen = false
            tocOpen -> tocOpen = false
            else -> onBack()
        }
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(background)
            .testTag("reflow_root"),
    ) {
        val error = state.error
        val book = state.book
        when {
            error != null -> ReflowErrorState(
                error = error,
                strings = strings,
                palette = palette,
                onRetry = viewModel::retry,
                onBack = onBack,
            )
            state.loading || book == null -> ReflowLoadingState(strings, palette)
            else -> {
                val rows = remember(book) { buildRows(book) }
                val initialRow = remember(book) {
                    val index = rows.rows.indexOfFirst { it is ReflowRow.Header && it.chapter == state.chapterIndex }
                    if (index >= 0) index else 0
                }
                val listState = rememberLazyListState(initialFirstVisibleItemIndex = initialRow)
                val images = remember(book) { book.images.associate { it.name to it.data } }
                val fontFamily = remember(state.fontName) {
                    when (state.fontName) {
                        ReflowFontName.SERIF -> FontFamily.Serif
                        ReflowFontName.SANS -> FontFamily.SansSerif
                        ReflowFontName.MONO -> FontFamily.Monospace
                    }
                }
                val bodySize = (18f * state.fontScale).sp
                val bodyLine = (31f * state.fontScale).sp

                LaunchedEffect(rows, listState) {
                    snapshotFlow { listState.firstVisibleItemIndex }.distinctUntilChanged().collect { index ->
                        val chapter = rows.chapterOf[index.coerceIn(0, rows.chapterOf.lastIndex)]
                        viewModel.setChapter(chapter)
                    }
                }

                val goToChapter: (Int) -> Unit = { target ->
                    val clamped = target.coerceIn(0, (book.chapters.size - 1).coerceAtLeast(0))
                    viewModel.setChapter(clamped)
                    val rowIndex = rows.rows.indexOfFirst { it is ReflowRow.Header && it.chapter == clamped }
                    if (rowIndex >= 0) {
                        scope.launch { listState.animateScrollToItem(rowIndex) }
                    }
                }

                LazyColumn(
                    state = listState,
                    modifier = Modifier.fillMaxSize().testTag("reflow_scroll"),
                    contentPadding = PaddingValues(start = 22.dp, end = 22.dp, top = 92.dp, bottom = 128.dp),
                ) {
                    items(count = rows.rows.size, key = { index -> rows.rows[index].key }) { index ->
                        when (val row = rows.rows[index]) {
                            is ReflowRow.Header -> {
                                if (row.show) {
                                    val headerDir = contentDirection(row.title, LocalLayoutDirection.current)
                                    Text(
                                        text = row.title,
                                        style = MaterialTheme.typography.titleLarge.copy(
                                            fontFamily = fontFamily,
                                            fontSize = (bodySize.value * 1.28f).sp,
                                            lineHeight = (bodyLine.value * 1.24f).sp,
                                            fontWeight = FontWeight.Bold,
                                            textDirection = headerDir.asTextDirection(),
                                            textAlign = if (headerDir == LayoutDirection.Rtl) TextAlign.Right else TextAlign.Left,
                                        ),
                                        color = palette.ink,
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .padding(top = 18.dp, bottom = 8.dp)
                                            .testTag("reflow_chapter_${row.chapter}"),
                                    )
                                } else {
                                    Spacer(Modifier.height(8.dp))
                                }
                            }
                            is ReflowRow.Content -> ReflowBlockView(
                                block = row.block,
                                fontFamily = fontFamily,
                                bodySize = bodySize,
                                bodyLine = bodyLine,
                                palette = palette,
                                images = images,
                                strings = strings,
                            )
                        }
                    }
                }

                Box(
                    modifier = Modifier
                        .align(Alignment.TopCenter)
                        .fillMaxWidth()
                        .height(104.dp)
                        .background(
                            Brush.verticalGradient(
                                listOf(palette.background, palette.background.copy(alpha = 0f)),
                            ),
                        ),
                )

                ReflowTopBar(
                    state = state,
                    strings = strings,
                    palette = palette,
                    modifier = Modifier.align(Alignment.TopCenter),
                    onBack = onBack,
                    onBookmark = viewModel::toggleBookmark,
                    onToc = {
                        typeOpen = false
                        tocOpen = !tocOpen
                    },
                    onType = {
                        tocOpen = false
                        typeOpen = !typeOpen
                    },
                )

                Box(
                    modifier = Modifier
                        .align(Alignment.BottomCenter)
                        .fillMaxWidth()
                        .height(116.dp)
                        .background(
                            Brush.verticalGradient(
                                listOf(palette.background.copy(alpha = 0f), palette.background),
                            ),
                        ),
                )

                ReflowBottomBar(
                    state = state,
                    strings = strings,
                    palette = palette,
                    modifier = Modifier.align(Alignment.BottomCenter),
                    onPrev = { goToChapter(state.chapterIndex - 1) },
                    onNext = { goToChapter(state.chapterIndex + 1) },
                )

                if (tocOpen) {
                    ReflowTocPanel(
                        book = book,
                        strings = strings,
                        palette = palette,
                        current = state.chapterIndex,
                        onDismiss = { tocOpen = false },
                        onSelect = { index ->
                            tocOpen = false
                            goToChapter(index)
                        },
                    )
                }

                if (typeOpen) {
                    ReflowTypePanel(
                        state = state,
                        strings = strings,
                        palette = palette,
                        onDismiss = { typeOpen = false },
                        onTheme = viewModel::setTheme,
                        onFont = viewModel::setFontName,
                        onSmaller = { viewModel.stepFont(-ReflowViewModel.SCALE_STEP) },
                        onLarger = { viewModel.stepFont(ReflowViewModel.SCALE_STEP) },
                        onReset = viewModel::resetFont,
                    )
                }
            }
        }
    }
}

@Composable
private fun ReflowBlockView(
    block: ReflowBlock,
    fontFamily: FontFamily,
    bodySize: TextUnit,
    bodyLine: TextUnit,
    palette: ReadingPalette,
    images: Map<String, ByteArray>,
    strings: PulpStrings,
) {
    val layoutDir = LocalLayoutDirection.current
    val dir = contentDirection(block.text, layoutDir)
    val align = if (dir == LayoutDirection.Rtl) TextAlign.Right else TextAlign.Left
    val base = MaterialTheme.typography.bodyLarge.copy(
        fontFamily = fontFamily,
        fontSize = bodySize,
        lineHeight = bodyLine,
        color = palette.ink,
        textDirection = dir.asTextDirection(),
        textAlign = align,
    )
    when (block.kind) {
        ReflowBlockKind.HEADING -> {
            val scale = when (block.level) {
                1 -> 1.42f
                2 -> 1.26f
                3 -> 1.14f
                else -> 1.06f
            }
            Text(
                text = block.text,
                style = base.copy(
                    fontSize = (bodySize.value * scale).sp,
                    lineHeight = (bodyLine.value * scale).sp,
                    fontWeight = FontWeight.Bold,
                ),
                modifier = Modifier.fillMaxWidth().padding(top = 14.dp, bottom = 6.dp),
            )
        }
        ReflowBlockKind.PARAGRAPH -> Text(
            text = block.text,
            style = base,
            textAlign = TextAlign.Justify,
            modifier = Modifier.fillMaxWidth().padding(vertical = 5.dp),
        )
        ReflowBlockKind.QUOTE -> CompositionLocalProvider(LocalLayoutDirection provides dir) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(vertical = 6.dp)
                    .height(IntrinsicSize.Min),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Box(
                    modifier = Modifier
                        .width(3.dp)
                        .fillMaxHeight()
                        .clip(RoundedCornerShape(2.dp))
                        .background(palette.accent.copy(alpha = 0.65f)),
                )
                Text(
                    text = block.text,
                    style = base.copy(color = palette.inkMuted),
                    modifier = Modifier.weight(1f),
                )
            }
        }
        ReflowBlockKind.CODE -> Box(
            modifier = Modifier
                .fillMaxWidth()
                .padding(vertical = 6.dp)
                .clip(RoundedCornerShape(12.dp))
                .background(palette.sheet)
                .border(1.dp, palette.inkMuted.copy(alpha = 0.18f), RoundedCornerShape(12.dp))
                .padding(horizontal = 12.dp, vertical = 10.dp),
        ) {
            Text(
                text = block.text,
                style = base.copy(
                    fontFamily = FontFamily.Monospace,
                    fontSize = (bodySize.value * 0.86f).sp,
                    lineHeight = (bodyLine.value * 0.86f).sp,
                ),
                modifier = Modifier.fillMaxWidth(),
            )
        }
        ReflowBlockKind.LIST_ITEM -> CompositionLocalProvider(LocalLayoutDirection provides dir) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(start = (block.level.coerceIn(0, 4) * 16).dp, top = 3.dp, bottom = 3.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Text(text = "•", style = base)
                Text(text = block.text, style = base, modifier = Modifier.weight(1f))
            }
        }
        ReflowBlockKind.RULE -> Box(
            modifier = Modifier
                .fillMaxWidth()
                .padding(vertical = 14.dp)
                .height(1.dp)
                .background(palette.inkMuted.copy(alpha = 0.32f)),
        )
        ReflowBlockKind.IMAGE -> {
            val name = block.imageName
            if (name != null) {
                ReflowImageBlock(name = name, images = images, palette = palette, strings = strings)
            }
        }
        ReflowBlockKind.TABLE -> ReflowTableView(
            text = block.text,
            palette = palette,
            fontFamily = fontFamily,
            bodySize = bodySize,
        )
        else -> Text(text = block.text, style = base, modifier = Modifier.fillMaxWidth().padding(vertical = 5.dp))
    }
}

@Composable
private fun ReflowTableView(
    text: String,
    palette: ReadingPalette,
    fontFamily: FontFamily,
    bodySize: TextUnit,
) {
    val rows = remember(text) { text.split('\n').map { line -> line.split('\t') } }
    val columns = remember(rows) { rows.maxOfOrNull { it.size }?.coerceAtLeast(1) ?: 1 }
    val cellWidth = if (columns <= 3) 104.dp else 92.dp
    val fits = columns <= 4
    val scroll = rememberScrollState()
    val layoutDir = LocalLayoutDirection.current
    val dir = remember(text, layoutDir) { contentDirection(text, layoutDir) }
    CompositionLocalProvider(LocalLayoutDirection provides dir) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(vertical = 10.dp)
                .clip(RoundedCornerShape(12.dp))
                .background(palette.sheet)
                .border(1.dp, palette.inkMuted.copy(alpha = 0.22f), RoundedCornerShape(12.dp))
                .then(if (fits) Modifier else Modifier.horizontalScroll(scroll))
                .testTag("reflow_table"),
        ) {
            rows.forEachIndexed { rowIndex, cells ->
                val header = rowIndex == 0
                Row(
                    modifier = Modifier
                        .then(if (fits) Modifier.fillMaxWidth() else Modifier)
                        .background(if (header) palette.accent.copy(alpha = 0.12f) else Color.Transparent),
                ) {
                    for (c in 0 until columns) {
                        val cell = cells.getOrNull(c).orEmpty()
                        val cellDir = contentDirection(cell, dir)
                        Text(
                            text = cell,
                            style = MaterialTheme.typography.bodyMedium.copy(
                                fontFamily = fontFamily,
                                fontSize = (bodySize.value * 0.82f).sp,
                                lineHeight = (bodySize.value * 1.24f).sp,
                                fontWeight = if (header) FontWeight.Bold else FontWeight.Normal,
                                textDirection = cellDir.asTextDirection(),
                                textAlign = if (cellDir == LayoutDirection.Rtl) TextAlign.Right else TextAlign.Left,
                            ),
                            color = palette.ink,
                            maxLines = 3,
                            overflow = TextOverflow.Ellipsis,
                            modifier = (if (fits) Modifier.weight(1f) else Modifier.width(cellWidth))
                                .border(0.5.dp, palette.inkMuted.copy(alpha = 0.18f))
                                .padding(horizontal = 8.dp, vertical = 6.dp),
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun ReflowImageBlock(
    name: String,
    images: Map<String, ByteArray>,
    palette: ReadingPalette,
    strings: PulpStrings,
) {
    val bitmap by produceState<ImageBitmap?>(initialValue = null, key1 = name, key2 = images) {
        value = withContext(Dispatchers.IO) {
            val bytes = images[name]
            if (bytes == null || bytes.isEmpty()) {
                null
            } else {
                runCatching { BitmapFactory.decodeByteArray(bytes, 0, bytes.size)?.asImageBitmap() }.getOrNull()
            }
        }
    }
    val image = bitmap
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 10.dp)
            .clip(RoundedCornerShape(14.dp))
            .background(palette.sheet)
            .border(1.dp, palette.inkMuted.copy(alpha = 0.16f), RoundedCornerShape(14.dp)),
        contentAlignment = Alignment.Center,
    ) {
        if (image != null) {
            val ratio = (image.width.toFloat() / image.height.toFloat()).coerceIn(0.35f, 3f)
            Image(
                bitmap = image,
                contentDescription = null,
                modifier = Modifier
                    .fillMaxWidth()
                    .aspectRatio(ratio)
                    .testTag("reflow_image"),
                contentScale = ContentScale.Fit,
            )
        } else {
            Text(
                text = strings.reflowImageMissing,
                style = MaterialTheme.typography.labelMedium,
                color = palette.inkMuted,
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 22.dp),
            )
        }
    }
}

@Composable
private fun ReflowBar(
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
private fun ReflowIconButton(
    icon: PulpIcon,
    contentDescription: String,
    testTag: String,
    palette: ReadingPalette,
    onClick: () -> Unit,
    enabled: Boolean = true,
    active: Boolean = false,
    filled: Boolean = false,
    size: Dp = 38.dp,
) {
    SpringPressBox(
        onClick = onClick,
        contentDescription = contentDescription,
        testTag = testTag,
        enabled = enabled,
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
                size = if (size >= 40.dp) 21.dp else 19.dp,
                filled = filled,
                strokeWidth = 2f,
            )
        }
    }
}

@Composable
private fun ReflowTopBar(
    state: ReflowUiState,
    strings: PulpStrings,
    palette: ReadingPalette,
    modifier: Modifier = Modifier,
    onBack: () -> Unit,
    onBookmark: () -> Unit,
    onToc: () -> Unit,
    onType: () -> Unit,
) {
    ReflowBar(
        palette = palette,
        modifier = modifier
            .statusBarsPadding()
            .padding(horizontal = 12.dp, vertical = 8.dp)
            .fillMaxWidth(),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 4.dp, vertical = 5.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            ReflowIconButton(PulpIcon.BACK, strings.backAction, "reflow_back", palette, onBack, size = 36.dp)
            Column(modifier = Modifier.weight(1f).padding(horizontal = 6.dp)) {
                Text(
                    text = state.document?.title ?: state.book?.title ?: "",
                    style = MaterialTheme.typography.titleSmall,
                    color = palette.chromeInk,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text = strings.reflowChapterOf(state.chapterIndex + 1, state.chapterCount.coerceAtLeast(1)),
                    style = MaterialTheme.typography.labelSmall,
                    color = palette.inkMuted,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            ReflowIconButton(
                icon = PulpIcon.BOOKMARK,
                contentDescription = strings.bookmarkAction,
                testTag = "reflow_bookmark",
                palette = palette,
                onClick = onBookmark,
                active = state.bookmarked,
                filled = state.bookmarked,
                size = 36.dp,
            )
            ReflowIconButton(
                icon = PulpIcon.LIST,
                contentDescription = strings.contentsAction,
                testTag = "reflow_toc_button",
                palette = palette,
                onClick = onToc,
                active = false,
                size = 36.dp,
            )
            ReflowIconButton(
                icon = PulpIcon.PALETTE,
                contentDescription = strings.reflowTypefaceTitle,
                testTag = "reflow_type_button",
                palette = palette,
                onClick = onType,
                size = 36.dp,
            )
        }
    }
}

@Composable
private fun ReflowBottomBar(
    state: ReflowUiState,
    strings: PulpStrings,
    palette: ReadingPalette,
    modifier: Modifier = Modifier,
    onPrev: () -> Unit,
    onNext: () -> Unit,
) {
    ReflowBar(
        palette = palette,
        modifier = modifier
            .navigationBarsPadding()
            .padding(horizontal = 12.dp, vertical = 8.dp)
            .fillMaxWidth(),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 6.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            ReflowIconButton(
                icon = PulpIcon.CHEVRON_START,
                contentDescription = strings.prevPage,
                testTag = "reflow_prev_chapter",
                palette = palette,
                onClick = onPrev,
                enabled = state.chapterIndex > 0,
                size = 36.dp,
            )
            Column(
                modifier = Modifier.weight(1f).padding(horizontal = 4.dp),
                verticalArrangement = Arrangement.spacedBy(5.dp),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Text(
                        text = strings.reflowChapterOf(state.chapterIndex + 1, state.chapterCount.coerceAtLeast(1)),
                        style = MaterialTheme.typography.labelSmall,
                        color = palette.chromeInk,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f),
                    )
                    Text(
                        text = strings.readPercent(state.progress),
                        style = MaterialTheme.typography.labelSmall,
                        color = palette.inkMuted,
                    )
                }
                AnimatedProgressBar(
                    progress = state.progress,
                    modifier = Modifier.fillMaxWidth().testTag("reflow_progress"),
                    height = 5.dp,
                    track = palette.inkMuted.copy(alpha = 0.18f),
                    fillStart = palette.accent,
                    fillEnd = palette.accent,
                )
            }
            ReflowIconButton(
                icon = PulpIcon.CHEVRON_END,
                contentDescription = strings.nextPage,
                testTag = "reflow_next_chapter",
                palette = palette,
                onClick = onNext,
                enabled = state.chapterIndex < state.chapterCount - 1,
                size = 36.dp,
            )
        }
    }
}

@Composable
private fun ReflowTocPanel(
    book: ReflowDocument,
    strings: PulpStrings,
    palette: ReadingPalette,
    current: Int,
    onDismiss: () -> Unit,
    onSelect: (Int) -> Unit,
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
                .testTag("reflow_toc_panel"),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    text = strings.outlineTitle,
                    style = MaterialTheme.typography.titleSmall,
                    color = palette.chromeInk,
                    modifier = Modifier.weight(1f),
                )
                ReflowIconButton(PulpIcon.CLOSE, strings.closeAction, "reflow_toc_close", palette, onDismiss, size = 36.dp)
            }
            LazyColumn(
                modifier = Modifier.fillMaxWidth().heightIn(max = 420.dp).testTag("reflow_toc"),
                verticalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                items(count = book.chapters.size) { index ->
                    val title = book.chapters[index].title.trim().ifBlank { "${strings.reflowChapterWord} ${strings.num(index + 1)}" }
                    val selected = index == current
                    SpringPressBox(
                        onClick = { onSelect(index) },
                        contentDescription = title,
                        testTag = "reflow_toc_item_$index",
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(12.dp))
                                .background(if (selected) palette.accent.copy(alpha = 0.14f) else Color.Transparent)
                                .padding(horizontal = 10.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            Text(
                                text = strings.num(index + 1),
                                style = MaterialTheme.typography.labelSmall,
                                color = if (selected) palette.accent else palette.inkMuted,
                            )
                            Text(
                                text = title,
                                style = MaterialTheme.typography.bodyMedium,
                                color = if (selected) palette.accent else palette.chromeInk,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f),
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun ReflowTypePanel(
    state: ReflowUiState,
    strings: PulpStrings,
    palette: ReadingPalette,
    onDismiss: () -> Unit,
    onTheme: (ReaderThemeName) -> Unit,
    onFont: (ReflowFontName) -> Unit,
    onSmaller: () -> Unit,
    onLarger: () -> Unit,
    onReset: () -> Unit,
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
                .padding(horizontal = 16.dp, vertical = 14.dp)
                .testTag("reflow_type_panel"),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    text = strings.reflowTypefaceTitle,
                    style = MaterialTheme.typography.labelMedium,
                    color = palette.inkMuted,
                    modifier = Modifier.weight(1f),
                )
                ReflowIconButton(PulpIcon.CLOSE, strings.closeAction, "reflow_type_close", palette, onDismiss, size = 34.dp)
            }
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.Top) {
                ReaderThemeName.entries.forEach { theme ->
                    val label = when (theme) {
                        ReaderThemeName.PAPER -> strings.themePaper
                        ReaderThemeName.SEPIA -> strings.themeSepia
                        ReaderThemeName.NIGHT -> strings.themeNight
                        ReaderThemeName.AMOLED -> strings.themeAmoled
                    }
                    ReflowThemeSwatch(
                        theme = theme,
                        label = label,
                        selected = state.readingTheme == theme,
                        palette = palette,
                        testTag = "reflow_theme_${theme.name}",
                        onClick = { onTheme(theme) },
                    )
                }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                ReflowFontPill(strings.reflowFontSerif, state.fontName == ReflowFontName.SERIF, "reflow_font_SERIF", palette) {
                    onFont(ReflowFontName.SERIF)
                }
                ReflowFontPill(strings.reflowFontSans, state.fontName == ReflowFontName.SANS, "reflow_font_SANS", palette) {
                    onFont(ReflowFontName.SANS)
                }
                ReflowFontPill(strings.reflowFontMono, state.fontName == ReflowFontName.MONO, "reflow_font_MONO", palette) {
                    onFont(ReflowFontName.MONO)
                }
            }
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                ReflowIconButton(
                    icon = PulpIcon.MINUS,
                    contentDescription = strings.reflowFontSmaller,
                    testTag = "reflow_font_smaller",
                    palette = palette,
                    onClick = onSmaller,
                    enabled = state.fontScale > ReflowViewModel.MIN_SCALE + 0.001f,
                    size = 38.dp,
                )
                Text(
                    text = strings.zoomPercent((state.fontScale * 100f).roundToInt()),
                    style = MaterialTheme.typography.labelLarge,
                    color = palette.chromeInk,
                    modifier = Modifier.testTag("reflow_font_value"),
                )
                ReflowIconButton(
                    icon = PulpIcon.PLUS,
                    contentDescription = strings.reflowFontLarger,
                    testTag = "reflow_font_larger",
                    palette = palette,
                    onClick = onLarger,
                    enabled = state.fontScale < ReflowViewModel.MAX_SCALE - 0.001f,
                    size = 38.dp,
                )
                Spacer(Modifier.weight(1f))
                ReflowFontPill(strings.reflowFontReset, false, "reflow_font_reset", palette, onReset)
            }
        }
    }
}

@Composable
private fun ReflowFontPill(
    label: String,
    selected: Boolean,
    testTag: String,
    palette: ReadingPalette,
    onClick: () -> Unit,
) {
    SpringPressBox(onClick = onClick, contentDescription = label, testTag = testTag) {
        Box(
            modifier = Modifier
                .clip(RoundedCornerShape(999.dp))
                .background(if (selected) palette.accent else Color.Transparent)
                .border(
                    1.dp,
                    if (selected) Color.Transparent else palette.inkMuted.copy(alpha = 0.35f),
                    RoundedCornerShape(999.dp),
                )
                .padding(horizontal = 14.dp, vertical = 8.dp),
        ) {
            Text(
                text = label,
                style = MaterialTheme.typography.labelLarge,
                color = if (selected) Color.White else palette.chromeInk,
                maxLines = 1,
            )
        }
    }
}

@Composable
private fun ReflowThemeSwatch(
    theme: ReaderThemeName,
    label: String,
    selected: Boolean,
    palette: ReadingPalette,
    testTag: String,
    onClick: () -> Unit,
) {
    val preview = remember(theme) { readingPalette(theme) }
    val scale by animateFloatAsState(if (selected) 1.08f else 1f, tween(180), label = "reflowSwatchScale")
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
            Text(
                text = label,
                style = MaterialTheme.typography.labelSmall,
                color = if (selected) palette.accent else palette.inkMuted,
            )
        }
    }
}

@Composable
internal fun ReflowLoadingState(strings: PulpStrings, palette: ReadingPalette) {
    Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        Text(
            text = strings.readerLoading,
            style = MaterialTheme.typography.bodyMedium,
            color = palette.inkMuted,
        )
    }
}

@Composable
internal fun ReflowErrorState(
    error: ReflowError,
    strings: PulpStrings,
    palette: ReadingPalette,
    onRetry: () -> Unit,
    onBack: () -> Unit,
) {
    val body = when (error) {
        ReflowError.NOT_FOUND -> strings.errorNotFound
        ReflowError.CORRUPT -> strings.errorCorrupt
        ReflowError.TOO_LARGE -> strings.errorTooLarge
        ReflowError.UNSUPPORTED -> strings.errorOpenFailed
    }
    Column(
        modifier = Modifier.fillMaxSize().padding(horizontal = 32.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp, Alignment.CenterVertically),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        PulpIconView(PulpIcon.WARNING, null, tint = palette.accent, size = 42.dp)
        Text(
            text = strings.errorTitle,
            style = MaterialTheme.typography.titleLarge,
            color = palette.ink,
            textAlign = TextAlign.Center,
        )
        Text(
            text = body,
            style = MaterialTheme.typography.bodyMedium,
            color = palette.inkMuted,
            textAlign = TextAlign.Center,
        )
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            PulpPill(strings.tryAgain, selected = true, onClick = onRetry, testTag = "reflow_retry")
            PulpPill(strings.backToLibrary, selected = false, onClick = onBack, testTag = "reflow_error_back")
        }
    }
}
