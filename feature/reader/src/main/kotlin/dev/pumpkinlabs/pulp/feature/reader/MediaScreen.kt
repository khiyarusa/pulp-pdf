package dev.pumpkinlabs.pulp.feature.reader

import android.view.Surface
import android.view.SurfaceHolder
import android.view.SurfaceView
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import dev.pumpkinlabs.pulp.core.ui.components.PulpIcon
import dev.pumpkinlabs.pulp.core.ui.components.PulpIconView
import dev.pumpkinlabs.pulp.core.ui.components.PulpPill
import dev.pumpkinlabs.pulp.core.ui.i18n.LocalPulpStrings
import dev.pumpkinlabs.pulp.core.ui.i18n.PulpStrings
import dev.pumpkinlabs.pulp.core.ui.text.asTextDirection
import dev.pumpkinlabs.pulp.core.ui.text.contentDirection
import dev.pumpkinlabs.pulp.core.ui.theme.readingPalette

/** Media player for audio and video documents with seek, timed bookmarks and subtitle overlay. */
@Composable
fun MediaScreen(
    documentId: String,
    onBack: () -> Unit,
    viewModel: MediaViewModel = viewModel(key = "media-$documentId", factory = MediaViewModel.factory(documentId)),
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val strings = LocalPulpStrings.current
    val palette = remember(state.readingTheme) { readingPalette(state.readingTheme) }
    val layoutDirection = LocalLayoutDirection.current
    var dragPosition by remember { mutableStateOf<Float?>(null) }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(if (state.isVideo) Color.Black else palette.background)
            .testTag("media_root"),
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
            state.loading -> ReflowLoadingState(strings, palette)
            else -> {
                if (state.isVideo) {
                    VideoSurface(
                        onSurface = viewModel::attachSurface,
                        onDetach = viewModel::detachSurface,
                        modifier = Modifier.fillMaxSize(),
                    )
                }
                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .statusBarsPadding()
                        .navigationBarsPadding(),
                ) {
                    OfficeBar(
                        palette = palette,
                        modifier = Modifier
                            .padding(horizontal = 12.dp, vertical = 8.dp)
                            .fillMaxWidth(),
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth().padding(horizontal = 4.dp, vertical = 5.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            OfficeIconButton(
                                icon = PulpIcon.BACK,
                                contentDescription = strings.backAction,
                                testTag = "media_back",
                                palette = palette,
                                onClick = onBack,
                                size = 36.dp,
                            )
                            Column(modifier = Modifier.weight(1f).padding(horizontal = 6.dp)) {
                                Text(
                                    text = state.document?.title ?: strings.mediaWord,
                                    style = MaterialTheme.typography.titleSmall,
                                    color = palette.chromeInk,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                Text(
                                    text = mediaMetaLine(state, strings),
                                    style = MaterialTheme.typography.labelSmall,
                                    color = palette.inkMuted,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                        }
                    }
                    if (state.isVideo) {
                        Spacer(modifier = Modifier.fillMaxWidth().weight(1f))
                    } else {
                        Box(
                            modifier = Modifier.fillMaxWidth().weight(1f),
                            contentAlignment = Alignment.Center,
                        ) {
                            Column(
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.spacedBy(12.dp),
                                modifier = Modifier.padding(horizontal = 24.dp),
                            ) {
                                Box(
                                    modifier = Modifier
                                        .size(96.dp)
                                        .clip(CircleShape)
                                        .background(palette.accent.copy(alpha = 0.14f)),
                                    contentAlignment = Alignment.Center,
                                ) {
                                    PulpIconView(
                                        icon = PulpIcon.BOOK,
                                        contentDescription = null,
                                        tint = palette.accent,
                                        size = 44.dp,
                                    )
                                }
                                Text(
                                    text = state.document?.title ?: strings.mediaWord,
                                    style = MaterialTheme.typography.titleMedium,
                                    color = palette.ink,
                                    textAlign = TextAlign.Center,
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.fillMaxWidth(),
                                )
                                Text(
                                    text = "${strings.clock(state.positionMs / 1000)} / ${strings.clock(state.durationMs / 1000)}",
                                    style = MaterialTheme.typography.labelMedium,
                                    color = palette.inkMuted,
                                    textAlign = TextAlign.Center,
                                    modifier = Modifier.fillMaxWidth(),
                                )
                            }
                        }
                    }
                    val cue = state.activeCue
                    if (cue != null) {
                        Box(
                            modifier = Modifier.fillMaxWidth().padding(horizontal = 24.dp, vertical = 6.dp),
                            contentAlignment = Alignment.Center,
                        ) {
                            val direction = contentDirection(cue.text, layoutDirection)
                            Text(
                                text = cue.text,
                                style = MaterialTheme.typography.bodyMedium,
                                color = palette.chromeInk,
                                textAlign = TextAlign.Center,
                                textDirection = direction.asTextDirection(),
                                modifier = Modifier
                                    .clip(RoundedCornerShape(12.dp))
                                    .background(palette.chrome.copy(alpha = 0.92f))
                                    .padding(horizontal = 14.dp, vertical = 8.dp)
                                    .testTag("media_cue"),
                            )
                        }
                    }
                    OfficeBar(
                        palette = palette,
                        modifier = Modifier
                            .padding(horizontal = 12.dp, vertical = 8.dp)
                            .fillMaxWidth(),
                    ) {
                        Column(
                            modifier = Modifier.fillMaxWidth().padding(horizontal = 10.dp, vertical = 6.dp),
                            verticalArrangement = Arrangement.spacedBy(2.dp),
                        ) {
                            Slider(
                                value = (dragPosition ?: state.positionMs.toFloat()).coerceIn(0f, state.durationMs.coerceAtLeast(1).toFloat()),
                                onValueChange = { dragPosition = it },
                                onValueChangeFinished = {
                                    val target = dragPosition
                                    dragPosition = null
                                    if (target != null) viewModel.seekTo(target.toInt())
                                },
                                valueRange = 0f..state.durationMs.coerceAtLeast(1).toFloat(),
                                colors = SliderDefaults.colors(
                                    thumbColor = palette.accent,
                                    activeTrackColor = palette.accent,
                                    inactiveTrackColor = palette.inkMuted.copy(alpha = 0.28f),
                                ),
                                modifier = Modifier.fillMaxWidth().testTag("media_seek"),
                            )
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                            ) {
                                OfficeIconButton(
                                    icon = if (state.playing) PulpIcon.PAUSE else PulpIcon.PLAY,
                                    contentDescription = if (state.playing) strings.pauseAction else strings.playAction,
                                    testTag = "media_play",
                                    palette = palette,
                                    onClick = viewModel::togglePlay,
                                    enabled = state.prepared,
                                    filled = true,
                                    size = 44.dp,
                                )
                                Text(
                                    text = "${strings.clock(state.positionMs / 1000)} / ${strings.clock(state.durationMs / 1000)}",
                                    style = MaterialTheme.typography.labelMedium,
                                    color = palette.chromeInk,
                                    maxLines = 1,
                                    modifier = Modifier.weight(1f),
                                )
                                OfficeIconButton(
                                    icon = PulpIcon.BOOKMARK,
                                    contentDescription = strings.bookmarkAction,
                                    testTag = "media_bookmark",
                                    palette = palette,
                                    onClick = viewModel::toggleBookmark,
                                    active = state.bookmarkedNow,
                                    filled = state.bookmarkedNow,
                                    size = 36.dp,
                                )
                                OfficeIconButton(
                                    icon = PulpIcon.NOTE,
                                    contentDescription = strings.subtitlesAction,
                                    testTag = "media_subtitles",
                                    palette = palette,
                                    onClick = viewModel::toggleSubtitles,
                                    enabled = state.cues.isNotEmpty(),
                                    active = state.showSubtitles && state.cues.isNotEmpty(),
                                    size = 36.dp,
                                )
                            }
                            if (state.bookmarks.isNotEmpty()) {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .horizontalScroll(rememberScrollState())
                                        .testTag("media_bookmarks"),
                                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    state.bookmarks.forEachIndexed { index, second ->
                                        PulpPill(
                                            text = strings.clock(second),
                                            selected = false,
                                            onClick = { viewModel.seekToSeconds(second) },
                                            testTag = "media_bookmark_$index",
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

private fun mediaMetaLine(state: MediaUiState, strings: PulpStrings): String {
    val parts = mutableListOf<String>()
    state.document?.let { parts.add(it.title.substringAfterLast('.', "").uppercase()) }
    if (state.durationMs > 0) parts.add(strings.clock(state.durationMs / 1000))
    if (state.cues.isNotEmpty()) parts.add(strings.cuesCount(state.cues.size))
    return parts.filter { it.isNotBlank() }.joinToString(" · ")
}

@Composable
private fun VideoSurface(
    onSurface: (Surface) -> Unit,
    onDetach: () -> Unit,
    modifier: Modifier = Modifier,
) {
    AndroidView(
        modifier = modifier,
        factory = { context ->
            SurfaceView(context).apply {
                holder.addCallback(
                    object : SurfaceHolder.Callback {
                        override fun surfaceCreated(holder: SurfaceHolder) {
                            onSurface(holder.surface)
                        }

                        override fun surfaceChanged(holder: SurfaceHolder, format: Int, width: Int, height: Int) = Unit

                        override fun surfaceDestroyed(holder: SurfaceHolder) {
                            onDetach()
                        }
                    },
                )
            }
        },
    )
}
