package dev.pumpkinlabs.pulp.feature.reader

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import dev.pumpkinlabs.pulp.core.ui.components.PulpIcon
import dev.pumpkinlabs.pulp.core.ui.i18n.LocalPulpStrings
import dev.pumpkinlabs.pulp.core.ui.i18n.PulpStrings
import dev.pumpkinlabs.pulp.core.ui.text.asTextDirection
import dev.pumpkinlabs.pulp.core.ui.text.contentDirection
import dev.pumpkinlabs.pulp.core.ui.theme.ReadingPalette
import dev.pumpkinlabs.pulp.core.ui.theme.readingPalette

/** Cue list for SRT and WebVTT subtitles, timed from the Rust parser. */
@Composable
fun SubtitleScreen(
    documentId: String,
    onBack: () -> Unit,
    viewModel: SubtitleViewModel = viewModel(key = "subtitle-$documentId", factory = SubtitleViewModel.factory(documentId)),
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val strings = LocalPulpStrings.current
    val palette = remember(state.readingTheme) { readingPalette(state.readingTheme) }
    val layoutDirection = LocalLayoutDirection.current

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(palette.background)
            .testTag("subtitle_root"),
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
                Column(modifier = Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding()) {
                    OfficeBar(
                        palette = palette,
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp).fillMaxWidth(),
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth().padding(horizontal = 4.dp, vertical = 5.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            OfficeIconButton(
                                icon = PulpIcon.BACK,
                                contentDescription = strings.backAction,
                                testTag = "subtitle_back",
                                palette = palette,
                                onClick = onBack,
                                size = 36.dp,
                            )
                            Column(modifier = Modifier.weight(1f).padding(horizontal = 6.dp)) {
                                Text(
                                    text = state.document?.title ?: strings.subtitleWord,
                                    style = MaterialTheme.typography.titleSmall,
                                    color = palette.chromeInk,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                Text(
                                    text = "${state.format.uppercase()} · ${strings.cuesCount(state.cues.size)}",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = palette.inkMuted,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                        }
                    }
                    LazyColumn(
                        modifier = Modifier
                            .fillMaxWidth()
                            .weight(1f)
                            .padding(horizontal = 12.dp, vertical = 8.dp)
                            .testTag("subtitle_list"),
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        itemsIndexed(state.cues) { index, cue ->
                            SubtitleCueRow(
                                index = index,
                                startSeconds = (cue.startMs / 1000UL).toInt(),
                                endSeconds = (cue.endMs / 1000UL).toInt(),
                                text = cue.text,
                                strings = strings,
                                palette = palette,
                                layoutDirection = layoutDirection,
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun SubtitleCueRow(
    index: Int,
    startSeconds: Int,
    endSeconds: Int,
    text: String,
    strings: PulpStrings,
    palette: ReadingPalette,
    layoutDirection: LayoutDirection,
) {
    val shape = RoundedCornerShape(14.dp)
    val direction = contentDirection(text, layoutDirection)
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(shape)
            .background(palette.sheet)
            .border(1.dp, palette.inkMuted.copy(alpha = 0.14f), shape)
            .padding(horizontal = 14.dp, vertical = 10.dp)
            .testTag("subtitle_cue_$index"),
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text(
                text = strings.num(index + 1),
                style = MaterialTheme.typography.labelSmall,
                color = palette.accent,
                maxLines = 1,
            )
            Text(
                text = "${strings.clock(startSeconds)} – ${strings.clock(endSeconds)}",
                style = MaterialTheme.typography.labelSmall,
                color = palette.inkMuted,
                maxLines = 1,
                modifier = Modifier.weight(1f),
            )
        }
        Text(
            text = text,
            style = MaterialTheme.typography.bodyMedium,
            color = palette.ink,
            textAlign = TextAlign.Start,
            textDirection = direction.asTextDirection(),
            modifier = Modifier.fillMaxWidth(),
        )
    }
}
