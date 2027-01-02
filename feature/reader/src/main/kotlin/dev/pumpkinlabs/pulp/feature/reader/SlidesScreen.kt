package dev.pumpkinlabs.pulp.feature.reader

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import dev.pumpkinlabs.pulp.core.rust.ReflowBlock
import dev.pumpkinlabs.pulp.core.rust.ReflowBlockKind
import dev.pumpkinlabs.pulp.core.rust.SlideData
import dev.pumpkinlabs.pulp.core.ui.components.AnimatedProgressBar
import dev.pumpkinlabs.pulp.core.ui.components.PulpIcon
import dev.pumpkinlabs.pulp.core.ui.i18n.LocalPulpStrings
import dev.pumpkinlabs.pulp.core.ui.i18n.PulpStrings
import dev.pumpkinlabs.pulp.core.ui.text.asTextDirection
import dev.pumpkinlabs.pulp.core.ui.text.contentDirection
import dev.pumpkinlabs.pulp.core.ui.theme.ReadingPalette
import dev.pumpkinlabs.pulp.core.ui.theme.readingPalette
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.launch

@Composable
fun SlidesScreen(
    documentId: String,
    onBack: () -> Unit,
    initialSlide: Int? = null,
    viewModel: SlidesViewModel = viewModel(key = "slides-$documentId", factory = SlidesViewModel.factory(documentId, initialSlide)),
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val strings = LocalPulpStrings.current
    val palette = remember(state.readingTheme) { readingPalette(state.readingTheme) }
    val scope = rememberCoroutineScope()

    BackHandler { onBack() }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(palette.background)
            .testTag("slides_root"),
    ) {
        val error = state.error
        val deck = state.deck
        when {
            error != null -> ReflowErrorState(
                error = error,
                strings = strings,
                palette = palette,
                onRetry = viewModel::retry,
                onBack = onBack,
            )
            state.loading || deck == null -> ReflowLoadingState(strings, palette)
            else -> {
                val count = deck.slides.size.coerceAtLeast(1)
                val pager = rememberPagerState(
                    initialPage = state.currentSlide.coerceIn(0, count - 1),
                    pageCount = { count },
                )
                LaunchedEffect(pager) {
                    snapshotFlow { pager.currentPage }.distinctUntilChanged().collect { index ->
                        viewModel.setSlide(index)
                    }
                }
                Column(modifier = Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding()) {
                    OfficeBar(
                        palette = palette,
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp).fillMaxWidth(),
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth().padding(horizontal = 4.dp, vertical = 5.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            OfficeIconButton(PulpIcon.BACK, strings.backAction, "slides_back", palette, onBack, size = 36.dp)
                            Column(modifier = Modifier.weight(1f).padding(horizontal = 6.dp)) {
                                Text(
                                    text = state.document?.title ?: deck.title,
                                    style = MaterialTheme.typography.titleSmall,
                                    color = palette.chromeInk,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                Text(
                                    text = strings.slideOf(pager.currentPage + 1, count),
                                    style = MaterialTheme.typography.labelSmall,
                                    color = palette.inkMuted,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                        }
                    }
                    HorizontalPager(
                        state = pager,
                        modifier = Modifier.fillMaxWidth().weight(1f).testTag("slides_pager"),
                        contentPadding = PaddingValues(horizontal = 18.dp, vertical = 12.dp),
                        pageSpacing = 14.dp,
                    ) { index ->
                        SlideCard(
                            index = index,
                            slide = deck.slides.getOrNull(index),
                            palette = palette,
                            strings = strings,
                        )
                    }
                    OfficeBar(
                        palette = palette,
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp).fillMaxWidth(),
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth().padding(horizontal = 6.dp, vertical = 6.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            OfficeIconButton(
                                icon = PulpIcon.CHEVRON_START,
                                contentDescription = strings.prevPage,
                                testTag = "slides_prev",
                                palette = palette,
                                onClick = {
                                    scope.launch { pager.animateScrollToPage((pager.currentPage - 1).coerceAtLeast(0)) }
                                },
                                enabled = pager.currentPage > 0,
                                size = 36.dp,
                            )
                            Column(modifier = Modifier.weight(1f).padding(horizontal = 4.dp)) {
                                Text(
                                    text = strings.slideOf(pager.currentPage + 1, count),
                                    style = MaterialTheme.typography.labelSmall,
                                    color = palette.chromeInk,
                                    maxLines = 1,
                                )
                                AnimatedProgressBar(
                                    progress = (pager.currentPage + 1).toFloat() / count,
                                    modifier = Modifier.fillMaxWidth().padding(top = 4.dp).testTag("slides_progress"),
                                    height = 5.dp,
                                    track = palette.inkMuted.copy(alpha = 0.18f),
                                    fillStart = palette.accent,
                                    fillEnd = palette.accent,
                                )
                            }
                            OfficeIconButton(
                                icon = PulpIcon.CHEVRON_END,
                                contentDescription = strings.nextPage,
                                testTag = "slides_next",
                                palette = palette,
                                onClick = {
                                    scope.launch { pager.animateScrollToPage((pager.currentPage + 1).coerceAtMost(count - 1)) }
                                },
                                enabled = pager.currentPage < count - 1,
                                size = 36.dp,
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun SlideCard(index: Int, slide: SlideData?, palette: ReadingPalette, strings: PulpStrings) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .clip(RoundedCornerShape(22.dp))
            .background(palette.sheet)
            .border(1.dp, palette.inkMuted.copy(alpha = 0.18f), RoundedCornerShape(22.dp))
            .padding(horizontal = 22.dp, vertical = 20.dp)
            .testTag("slide_card_$index"),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        if (slide == null) return@Column
        val layoutDir = LocalLayoutDirection.current
        val title = slide.title.trim().ifBlank { "${strings.slideWord} ${strings.num(index + 1)}" }
        val titleDir = contentDirection(title, layoutDir)
        Text(
            text = title,
            style = MaterialTheme.typography.headlineMedium.copy(
                fontFamily = FontFamily.Serif,
                fontWeight = FontWeight.Bold,
                textDirection = titleDir.asTextDirection(),
                textAlign = if (titleDir == LayoutDirection.Rtl) TextAlign.Right else TextAlign.Left,
            ),
            color = palette.ink,
            modifier = Modifier.fillMaxWidth(),
        )
        slide.blocks.forEach { block ->
            SlideBlock(block, palette, strings, layoutDir)
        }
    }
}

@Composable
private fun SlideBlock(
    block: ReflowBlock,
    palette: ReadingPalette,
    strings: PulpStrings,
    layoutDir: LayoutDirection,
) {
    val dir = contentDirection(block.text, layoutDir)
    val base = MaterialTheme.typography.bodyLarge.copy(
        fontSize = 17.sp,
        lineHeight = 28.sp,
        color = palette.ink,
        textDirection = dir.asTextDirection(),
        textAlign = if (dir == LayoutDirection.Rtl) TextAlign.Right else TextAlign.Left,
    )
    when (block.kind) {
        ReflowBlockKind.HEADING -> Text(
            text = block.text,
            style = base.copy(fontWeight = FontWeight.Bold, fontSize = 19.sp),
            modifier = Modifier.fillMaxWidth(),
        )
        ReflowBlockKind.LIST_ITEM -> CompositionLocalProvider(LocalLayoutDirection provides dir) {
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(text = "•", style = base)
                Text(text = block.text, style = base, modifier = Modifier.weight(1f))
            }
        }
        ReflowBlockKind.QUOTE -> Text(
            text = block.text,
            style = base.copy(color = palette.inkMuted),
            modifier = Modifier.fillMaxWidth(),
        )
        else -> Text(text = block.text, style = base, modifier = Modifier.fillMaxWidth())
    }
}
