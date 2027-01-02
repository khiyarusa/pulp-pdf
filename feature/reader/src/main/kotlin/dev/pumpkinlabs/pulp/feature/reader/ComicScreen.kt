package dev.pumpkinlabs.pulp.feature.reader

import android.graphics.Bitmap
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Image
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
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import dev.pumpkinlabs.pulp.core.ui.components.AnimatedProgressBar
import dev.pumpkinlabs.pulp.core.ui.components.PulpIcon
import dev.pumpkinlabs.pulp.core.ui.i18n.LocalPulpStrings
import dev.pumpkinlabs.pulp.core.ui.i18n.PulpStrings
import dev.pumpkinlabs.pulp.core.ui.theme.ReadingPalette
import dev.pumpkinlabs.pulp.core.ui.theme.readingPalette
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.launch

/** Paged comic reader with natural page order, warm neighbours and an optional right-to-left mode. */
@Composable
fun ComicScreen(
    documentId: String,
    onBack: () -> Unit,
    viewModel: ComicViewModel = viewModel(key = "comic-$documentId", factory = ComicViewModel.factory(documentId)),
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
            .testTag("comic_root"),
    ) {
        val error = state.error
        when {
            error != null -> ReflowErrorState(
                error = error,
                strings = strings,
                palette = palette,
                onRetry = viewModel::retry,
                onBack = onBack,
            )
            state.loading || state.pages.isEmpty() -> ReflowLoadingState(strings, palette)
            else -> {
                val count = state.pageCount
                val pager = rememberPagerState(
                    initialPage = state.currentPage.coerceIn(0, count - 1),
                    pageCount = { count },
                )
                LaunchedEffect(pager) {
                    snapshotFlow { pager.currentPage }.distinctUntilChanged().collect { index ->
                        viewModel.setPage(index)
                    }
                }
                LaunchedEffect(state.currentPage) {
                    if (state.currentPage != pager.currentPage) {
                        pager.animateScrollToPage(state.currentPage)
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
                            OfficeIconButton(PulpIcon.BACK, strings.backAction, "comic_back", palette, onBack, size = 36.dp)
                            Column(modifier = Modifier.weight(1f).padding(horizontal = 6.dp)) {
                                Text(
                                    text = state.document?.title ?: strings.imageWord,
                                    style = MaterialTheme.typography.titleSmall,
                                    color = palette.chromeInk,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                Text(
                                    text = strings.pageOf(pager.currentPage + 1, count),
                                    style = MaterialTheme.typography.labelSmall,
                                    color = palette.inkMuted,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                            OfficeIconButton(
                                icon = PulpIcon.CHEVRON_START,
                                contentDescription = strings.rtlReading,
                                testTag = "comic_rtl",
                                palette = palette,
                                onClick = viewModel::toggleRtl,
                                active = state.rightToLeft,
                                size = 36.dp,
                            )
                        }
                    }
                    val pageDirection = if (state.rightToLeft) LayoutDirection.Rtl else LayoutDirection.Ltr
                    CompositionLocalProvider(LocalLayoutDirection provides pageDirection) {
                        HorizontalPager(
                            state = pager,
                            modifier = Modifier.fillMaxWidth().weight(1f).testTag("comic_pager"),
                            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 10.dp),
                            pageSpacing = 12.dp,
                        ) { index ->
                            val bitmap = viewModel.bitmapFor(index) ?: if (index == state.currentPage) state.bitmap else null
                            ComicPageCard(
                                index = index,
                                bitmap = bitmap,
                                label = strings.pageOf(index + 1, count),
                                palette = palette,
                                strings = strings,
                            )
                        }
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
                                testTag = "comic_prev",
                                palette = palette,
                                onClick = {
                                    scope.launch { pager.animateScrollToPage((pager.currentPage - 1).coerceAtLeast(0)) }
                                },
                                enabled = pager.currentPage > 0,
                                size = 36.dp,
                            )
                            Column(modifier = Modifier.weight(1f).padding(horizontal = 4.dp)) {
                                Text(
                                    text = strings.pageOf(pager.currentPage + 1, count),
                                    style = MaterialTheme.typography.labelSmall,
                                    color = palette.chromeInk,
                                    maxLines = 1,
                                )
                                AnimatedProgressBar(
                                    progress = (pager.currentPage + 1).toFloat() / count,
                                    modifier = Modifier.fillMaxWidth().padding(top = 4.dp).testTag("comic_progress"),
                                    height = 5.dp,
                                    track = palette.inkMuted.copy(alpha = 0.18f),
                                    fillStart = palette.accent,
                                    fillEnd = palette.accent,
                                )
                            }
                            OfficeIconButton(
                                icon = PulpIcon.CHEVRON_END,
                                contentDescription = strings.nextPage,
                                testTag = "comic_next",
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
private fun ComicPageCard(
    index: Int,
    bitmap: Bitmap?,
    label: String,
    palette: ReadingPalette,
    strings: PulpStrings,
) {
    Box(
        modifier = Modifier
            .fillMaxSize()
            .clip(RoundedCornerShape(20.dp))
            .background(palette.sheet)
            .border(1.dp, palette.inkMuted.copy(alpha = 0.16f), RoundedCornerShape(20.dp))
            .testTag("comic_page_$index"),
        contentAlignment = Alignment.Center,
    ) {
        if (bitmap != null) {
            Image(
                bitmap = bitmap.asImageBitmap(),
                contentDescription = label,
                modifier = Modifier.fillMaxSize().testTag("comic_image"),
                contentScale = ContentScale.Fit,
            )
        } else {
            Text(
                text = strings.readerLoading,
                style = MaterialTheme.typography.bodyMedium,
                color = palette.inkMuted,
            )
        }
    }
}
