package dev.pumpkinlabs.pulp.feature.reader

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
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
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import dev.pumpkinlabs.pulp.core.common.model.DocumentSummary
import dev.pumpkinlabs.pulp.core.ui.components.PulpIcon
import dev.pumpkinlabs.pulp.core.ui.components.PulpIconView
import dev.pumpkinlabs.pulp.core.ui.components.PulpPill
import dev.pumpkinlabs.pulp.core.ui.i18n.LocalPulpStrings
import dev.pumpkinlabs.pulp.core.ui.i18n.PulpStrings
import dev.pumpkinlabs.pulp.core.ui.theme.ReadingPalette
import dev.pumpkinlabs.pulp.core.ui.theme.readingPalette

/** Safe archive browser: folders, entry sizes and opening a document inside the archive. */
@Composable
fun ArchiveScreen(
    documentId: String,
    onBack: () -> Unit,
    onOpenDocument: (DocumentSummary) -> Unit,
    viewModel: ArchiveViewModel = viewModel(key = "archive-$documentId", factory = ArchiveViewModel.factory(documentId)),
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val strings = LocalPulpStrings.current
    val palette = remember(state.readingTheme) { readingPalette(state.readingTheme) }

    LaunchedEffect(state.opened) {
        val opened = state.opened
        if (opened != null) {
            viewModel.consumeOpened()
            onOpenDocument(opened)
        }
    }

    BackHandler {
        if (state.path.isNotEmpty()) viewModel.goUp() else onBack()
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(palette.background)
            .testTag("archive_root"),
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
                                testTag = "archive_back",
                                palette = palette,
                                onClick = onBack,
                                size = 36.dp,
                            )
                            Column(modifier = Modifier.weight(1f).padding(horizontal = 6.dp)) {
                                Text(
                                    text = state.document?.title ?: strings.archiveWord,
                                    style = MaterialTheme.typography.titleSmall,
                                    color = palette.chromeInk,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                Text(
                                    text = "${state.format.uppercase()} · ${strings.filesCount(state.fileCount)}",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = palette.inkMuted,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                        }
                    }
                    if (state.path.isNotEmpty()) {
                        Row(
                            modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 2.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            PulpPill(
                                text = "..",
                                selected = false,
                                onClick = viewModel::goUp,
                                testTag = "archive_up",
                            )
                            Text(
                                text = state.path,
                                style = MaterialTheme.typography.labelSmall,
                                color = palette.inkMuted,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f),
                            )
                        }
                    }
                    if (state.rows.isEmpty()) {
                        Box(
                            modifier = Modifier.fillMaxWidth().weight(1f),
                            contentAlignment = Alignment.Center,
                        ) {
                            Text(
                                text = strings.archiveEmpty,
                                style = MaterialTheme.typography.bodyMedium,
                                color = palette.inkMuted,
                            )
                        }
                    } else {
                        LazyColumn(
                            modifier = Modifier
                                .fillMaxWidth()
                                .weight(1f)
                                .padding(horizontal = 12.dp, vertical = 8.dp)
                                .testTag("archive_list"),
                            verticalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            itemsIndexed(state.rows) { position, row ->
                                ArchiveRowView(
                                    position = position,
                                    row = row,
                                    palette = palette,
                                    strings = strings,
                                    onFolder = viewModel::openFolder,
                                    onFile = viewModel::openEntry,
                                )
                            }
                        }
                    }
                    if (state.opening || state.openFailed) {
                        Text(
                            text = if (state.opening) strings.readerLoading else strings.archiveOpenFailed,
                            style = MaterialTheme.typography.labelMedium,
                            color = if (state.openFailed) palette.accent else palette.inkMuted,
                            textAlign = TextAlign.Center,
                            modifier = Modifier.fillMaxWidth().padding(horizontal = 18.dp, vertical = 8.dp),
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun ArchiveRowView(
    position: Int,
    row: ArchiveRow,
    palette: ReadingPalette,
    strings: PulpStrings,
    onFolder: (String) -> Unit,
    onFile: (ArchiveEntryUi) -> Unit,
) {
    val shape = RoundedCornerShape(14.dp)
    val base = Modifier
        .fillMaxWidth()
        .clip(shape)
        .background(palette.sheet)
        .border(1.dp, palette.inkMuted.copy(alpha = 0.14f), shape)
    when (row) {
        is ArchiveRow.Folder -> Row(
            modifier = base
                .clickable { onFolder(row.path) }
                .padding(horizontal = 14.dp, vertical = 12.dp)
                .testTag("archive_row_$position"),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            PulpIconView(icon = PulpIcon.BOOK, contentDescription = null, tint = palette.accent, size = 20.dp)
            Text(
                text = row.name,
                style = MaterialTheme.typography.bodyMedium,
                color = palette.ink,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
            PulpIconView(icon = PulpIcon.CHEVRON_END, contentDescription = null, tint = palette.inkMuted, size = 18.dp)
        }
        is ArchiveRow.File -> Row(
            modifier = base
                .clickable { onFile(row.entry) }
                .padding(horizontal = 14.dp, vertical = 10.dp)
                .testTag("archive_row_$position"),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            PulpIconView(icon = PulpIcon.NOTE, contentDescription = null, tint = palette.inkMuted, size = 20.dp)
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = row.entry.name.substringAfterLast('/'),
                    style = MaterialTheme.typography.bodyMedium,
                    color = palette.ink,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text = archiveSizeLabel(row.entry.size, strings),
                    style = MaterialTheme.typography.labelSmall,
                    color = palette.inkMuted,
                    maxLines = 1,
                )
            }
            if (row.entry.encrypted) {
                PulpIconView(icon = PulpIcon.LOCK, contentDescription = null, tint = palette.accent, size = 18.dp)
            }
        }
    }
}

private fun archiveSizeLabel(bytes: Long, strings: PulpStrings): String {
    val kb = 1024L
    val mb = kb * 1024L
    return when {
        bytes >= mb -> "${strings.num((bytes / mb).toInt())} MB"
        bytes >= kb -> "${strings.num((bytes / kb).toInt())} KB"
        else -> "${strings.num(bytes.toInt())} B"
    }
}
