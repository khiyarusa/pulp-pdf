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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import dev.pumpkinlabs.pulp.core.ui.components.PulpIcon
import dev.pumpkinlabs.pulp.core.ui.components.PulpPill
import dev.pumpkinlabs.pulp.core.ui.i18n.LocalPulpStrings
import dev.pumpkinlabs.pulp.core.ui.theme.ReadingPalette
import dev.pumpkinlabs.pulp.core.ui.theme.readingPalette
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** Backup & Restore: create verified `.pulpbackup` packages, preview them and restore safely. */
@Composable
fun BackupScreen(
    onBack: () -> Unit,
    viewModel: BackupViewModel = viewModel(key = "backup", factory = BackupViewModel.factory()),
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val strings = LocalPulpStrings.current
    val palette = remember(state.readingTheme) { readingPalette(state.readingTheme) }
    val context = LocalContext.current
    var unlockPassphrase by remember { mutableStateOf("") }

    BackHandler { onBack() }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(palette.background)
            .testTag("backup_root"),
    ) {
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
                        testTag = "backup_back",
                        palette = palette,
                        onClick = onBack,
                        size = 36.dp,
                    )
                    Column(modifier = Modifier.weight(1f).padding(horizontal = 6.dp)) {
                        Text(
                            text = strings.backupTitle,
                            style = MaterialTheme.typography.titleSmall,
                            color = palette.chromeInk,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        Text(
                            text = strings.studyExportHint,
                            style = MaterialTheme.typography.labelSmall,
                            color = palette.inkMuted,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
            }
            val status = state.status
            if (status != null) {
                Row(
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Text(
                        text = status,
                        style = MaterialTheme.typography.labelMedium,
                        color = palette.accent,
                        modifier = Modifier.weight(1f).testTag("backup_status"),
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                    val file = state.lastFile
                    if (file != null && !state.busy) {
                        PulpPill(
                            text = strings.backupShare,
                            selected = false,
                            onClick = { shareDocument(context, file, strings.backupShare, "application/octet-stream") },
                            testTag = "backup_share",
                        )
                    }
                }
            }
            val error = state.error
            if (error != null) {
                Text(
                    text = error,
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.error,
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 4.dp).testTag("backup_error"),
                )
            }
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f)
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 16.dp, vertical = 8.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    PulpPill(
                        text = strings.backupIncludeDocs,
                        selected = state.includeDocuments,
                        onClick = viewModel::toggleIncludeDocuments,
                        testTag = "backup_include_docs",
                    )
                    PulpPill(
                        text = strings.backupCreate,
                        selected = true,
                        onClick = viewModel::createBackup,
                        testTag = "backup_create",
                    )
                }
                StudioField(
                    label = strings.backupPassphrase,
                    value = state.passphrase,
                    onChange = viewModel::setPassphrase,
                    tag = "backup_passphrase",
                    palette = palette,
                    password = true,
                )
                Text(
                    text = strings.backupFilesTitle,
                    style = MaterialTheme.typography.titleSmall,
                    color = palette.ink,
                    modifier = Modifier.padding(top = 4.dp),
                )
                if (state.files.isEmpty()) {
                    Text(
                        text = strings.backupNoFiles,
                        style = MaterialTheme.typography.bodyMedium,
                        color = palette.inkMuted,
                        modifier = Modifier.testTag("backup_empty"),
                    )
                } else {
                    state.files.forEachIndexed { index, item ->
                        val selected = state.selectedFile?.absolutePath == item.file.absolutePath
                        val shape = RoundedCornerShape(14.dp)
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(shape)
                                .background(palette.sheet)
                                .border(
                                    width = if (selected) 2.dp else 1.dp,
                                    color = if (selected) palette.accent else palette.inkMuted.copy(alpha = 0.18f),
                                    shape = shape,
                                )
                                .clickable { viewModel.selectFile(item.file) }
                                .padding(horizontal = 14.dp, vertical = 10.dp)
                                .testTag("backup_file_$index"),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                Text(
                                    text = item.name,
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = palette.ink,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.fillMaxWidth(),
                                )
                                Text(
                                    text = "${strings.num((item.sizeBytes / 1024).toInt())} KB · ${formatStamp(item.modifiedAt)}",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = palette.inkMuted,
                                    maxLines = 1,
                                )
                            }
                        }
                    }
                }
                val selectedFile = state.selectedFile
                if (selectedFile != null) {
                    Text(
                        text = strings.backupPreviewTitle,
                        style = MaterialTheme.typography.titleSmall,
                        color = palette.ink,
                        modifier = Modifier.padding(top = 4.dp),
                    )
                    if (state.previewNeedsPassphrase) {
                        StudioField(
                            label = strings.backupPassphrase,
                            value = unlockPassphrase,
                            onChange = { unlockPassphrase = it },
                            tag = "backup_unlock_passphrase",
                            palette = palette,
                            password = true,
                        )
                        PulpPill(
                            text = strings.unlockAction,
                            selected = true,
                            onClick = { viewModel.inspectWithPassphrase(unlockPassphrase) },
                            testTag = "backup_unlock",
                        )
                    }
                    val preview = state.preview
                    if (preview != null) {
                        Column(
                            modifier = Modifier.fillMaxWidth().testTag("backup_preview"),
                            verticalArrangement = Arrangement.spacedBy(4.dp),
                        ) {
                            Text(
                                text = strings.backupSummary(
                                    preview.manifest.documentCount,
                                    preview.manifest.annotationCount,
                                    preview.manifest.noteCount,
                                    preview.manifest.flashcardCount,
                                ),
                                style = MaterialTheme.typography.bodyMedium,
                                color = palette.ink,
                                modifier = Modifier.fillMaxWidth(),
                            )
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                Text(
                                    text = strings.backupValid(preview.valid),
                                    style = MaterialTheme.typography.labelMedium,
                                    color = if (preview.valid) palette.accent else MaterialTheme.colorScheme.error,
                                    modifier = Modifier.testTag("backup_validity"),
                                )
                                if (preview.manifest.encrypted) {
                                    Text(
                                        text = strings.backupEncryptedBadge,
                                        style = MaterialTheme.typography.labelMedium,
                                        color = palette.accent,
                                        modifier = Modifier.testTag("backup_encrypted_badge"),
                                    )
                                }
                            }
                        }
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            PulpPill(
                                text = strings.backupRestore,
                                selected = true,
                                onClick = viewModel::restoreSelected,
                                testTag = "backup_restore",
                            )
                            PulpPill(
                                text = strings.backupRestoreReplace,
                                selected = state.replaceExisting,
                                onClick = viewModel::toggleReplaceExisting,
                                testTag = "backup_replace",
                            )
                        }
                    }
                    val result = state.restoreResult
                    if (result != null) {
                        Text(
                            text = strings.backupSummary(result.documents, result.annotations, result.notes, result.flashcards),
                            style = MaterialTheme.typography.labelMedium,
                            color = palette.accent,
                            modifier = Modifier.testTag("backup_restore_result"),
                        )
                    }
                }
                if (state.history.isNotEmpty()) {
                    Text(
                        text = strings.backupHistoryTitle,
                        style = MaterialTheme.typography.titleSmall,
                        color = palette.ink,
                        modifier = Modifier.padding(top = 4.dp),
                    )
                    state.history.take(6).forEachIndexed { index, entry ->
                        Text(
                            text = "${entry.fileName} · ${strings.num((entry.sizeBytes / 1024).toInt())} KB",
                            style = MaterialTheme.typography.labelSmall,
                            color = palette.inkMuted,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.fillMaxWidth().testTag("backup_history_$index"),
                        )
                    }
                }
            }
        }
    }
}

private fun formatStamp(epochMs: Long): String =
    runCatching { SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.US).format(Date(epochMs)) }.getOrDefault("")
