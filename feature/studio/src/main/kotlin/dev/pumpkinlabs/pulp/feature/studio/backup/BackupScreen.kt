package dev.pumpkinlabs.pulp.feature.studio.backup

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.CloudOff
import androidx.compose.material.icons.outlined.Folder
import androidx.compose.material.icons.outlined.FolderOpen
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material.icons.outlined.Restore
import androidx.compose.material.icons.outlined.UploadFile
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import dev.pumpkinlabs.pulp.core.common.backup.BackupKind
import dev.pumpkinlabs.pulp.core.common.backup.RestoreSelection
import dev.pumpkinlabs.pulp.core.data.data.BackupManager
import dev.pumpkinlabs.pulp.core.ui.components.PasswordDialog
import dev.pumpkinlabs.pulp.core.ui.components.PulpBottomSheet
import dev.pumpkinlabs.pulp.core.ui.components.PulpChip
import dev.pumpkinlabs.pulp.core.ui.components.PulpTopBar
import dev.pumpkinlabs.pulp.core.ui.i18n.LocalPulpStrings
import dev.pumpkinlabs.pulp.core.ui.i18n.str
import dev.pumpkinlabs.pulp.core.ui.util.Formats
import java.text.DateFormat
import java.util.Date

@Composable
fun BackupScreen(onBack: () -> Unit, modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val app = remember(context) { context.applicationContext as android.app.Application }
    val vm: BackupViewModel = viewModel(factory = defaultViewModelFactory(app))
    val state by vm.state.collectAsStateWithLifecycle()
    val history by vm.history.collectAsStateWithLifecycle()
    val strings = LocalPulpStrings.current
    val snackbar = remember { SnackbarHostState() }
    val prefs = state.preferences

    var passphrase by remember { mutableStateOf("") }
    var backupNote by remember { mutableStateOf("") }

    val manualBackupLauncher = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/octet-stream")) { uri ->
        if (uri != null) {
            vm.createManualBackup(uri, passphrase, prefs.backupIncludeDocuments, backupNote)
            passphrase = ""
            backupNote = ""
        }
    }
    val folderPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri ->
        if (uri != null) vm.chooseBackupFolder(uri)
    }
    val restorePicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) vm.startRestoreFromUri(uri)
    }

    LaunchedEffect(state.message) {
        state.message?.let { snackbar.showSnackbar(strings.format(it)); vm.clearMessage() }
    }
    LaunchedEffect(state.error) {
        state.error?.let { snackbar.showSnackbar(strings.format(it)); vm.clearError() }
    }

    Box(modifier = modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)) {
        Column(modifier = Modifier.fillMaxSize()) {
            PulpTopBar(title = str("Backup & Restore"), onBack = onBack)
            Column(
                modifier = Modifier.fillMaxSize().verticalScroll(rememberScrollState()).navigationBarsPadding().padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                Surface(shape = RoundedCornerShape(16.dp), color = MaterialTheme.colorScheme.tertiaryContainer, contentColor = MaterialTheme.colorScheme.onTertiaryContainer, modifier = Modifier.fillMaxWidth()) {
                    Row(modifier = Modifier.padding(14.dp), verticalAlignment = Alignment.Top) {
                        Icon(Icons.Outlined.CloudOff, contentDescription = null, modifier = Modifier.size(20.dp))
                        Spacer(Modifier.width(10.dp))
                        Text(
                            str("Pulp never uploads your documents or data. Android cloud backup is disabled. Every snapshot and backup package stays wherever you save it."),
                            style = MaterialTheme.typography.bodySmall,
                        )
                    }
                }

                // Manual backup
                SectionCard(str("Create a backup"), Icons.Outlined.UploadFile) {
                    Text(
                        str("A .pulpbackup package contains a manifest, editable annotations, study data, collections and settings. It is verified before it is written. Optionally include managed PDF copies; reference PDFs are never copied."),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    OutlinedTextField(
                        value = passphrase, onValueChange = { passphrase = it.take(200) }, label = { Text(str("Passphrase (optional)")) },
                        supportingText = { Text(str("Use at least 8 characters to encrypt with AES-256-GCM (PBKDF2-HMAC-SHA256).")) },
                        singleLine = true, visualTransformation = PasswordVisualTransformation(),
                        modifier = Modifier.fillMaxWidth(), shape = RoundedCornerShape(12.dp),
                    )
                    OutlinedTextField(
                        value = backupNote, onValueChange = { backupNote = it.take(300) }, label = { Text(str("Note (optional)")) },
                        singleLine = true, modifier = Modifier.fillMaxWidth(), shape = RoundedCornerShape(12.dp),
                    )
                    SwitchRow(str("Include managed PDF copies"), prefs.backupIncludeDocuments) { vm.setIncludeDocuments(it) }
                    Button(
                        onClick = {
                            val name = "pulp-backup-${timestampForFile()}.pulpbackup"
                            manualBackupLauncher.launch(name)
                        },
                        enabled = !state.busy && (passphrase.isBlank() || passphrase.length >= 8),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Icon(Icons.Outlined.UploadFile, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(8.dp))
                        Text(str("Create backup file"))
                    }
                    prefs.lastBackupAt?.let { Text(str("Last backup") + ": " + Formats.dateTime(it), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }
                }

                // Restore
                SectionCard(str("Restore from a backup"), Icons.Outlined.Restore) {
                    Text(
                        str("Choose a .pulpbackup package or an internal recovery snapshot. Pulp verifies every checksum and shows a preview before anything is restored."),
                        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Button(onClick = { restorePicker.launch(arrayOf("application/octet-stream", "application/zip", "*/*")) }, enabled = !state.busy, modifier = Modifier.fillMaxWidth()) {
                        Icon(Icons.Outlined.FolderOpen, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(8.dp))
                        Text(str("Choose backup file"))
                    }
                }

                // Automatic snapshots
                SectionCard(str("Automatic recovery snapshots"), Icons.Outlined.Folder) {
                    Text(
                        str("Pulp can keep rolling internal recovery snapshots and optionally copy an unencrypted backup to a folder you choose. Scheduled external copies are skipped while automatic encryption is enabled because passphrases are never stored."),
                        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Row(modifier = Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        PulpChip(str("Off"), prefs.backupFrequency == "off", { vm.setFrequency("off") })
                        PulpChip(str("Daily"), prefs.backupFrequency == "daily", { vm.setFrequency("daily") })
                        PulpChip(str("Weekly"), prefs.backupFrequency == "weekly", { vm.setFrequency("weekly") })
                    }
                    SwitchRow(str("Encrypt scheduled backups"), prefs.backupEncrypt) { vm.setBackupEncrypt(it) }
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(str("Backup folder"), style = MaterialTheme.typography.bodyMedium)
                            val folderLabel = prefs.backupFolderUri?.let { raw ->
                                runCatching { Uri.decode(Uri.parse(raw).lastPathSegment.orEmpty().substringAfterLast(':').ifBlank { raw }) }.getOrDefault(raw)
                            }
                            Text(
                                folderLabel ?: str("Not selected"),
                                style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis,
                            )
                        }
                        if (prefs.backupFolderUri != null) TextButton(onClick = { vm.clearBackupFolder() }) { Text(str("Clear")) }
                        OutlinedButton(onClick = { folderPicker.launch(null) }) { Text(str("Choose")) }
                    }
                    var retentionDraft by remember(prefs.backupRetention) { mutableFloatStateOf(prefs.backupRetention.coerceIn(1, 20).toFloat()) }
                    Text("${str("Retention")}: ${retentionDraft.toInt()} " + str("snapshots"), style = MaterialTheme.typography.bodyMedium)
                    Slider(
                        value = retentionDraft.coerceIn(1f, 20f),
                        onValueChange = { retentionDraft = it.coerceIn(1f, 20f) },
                        onValueChangeFinished = { vm.setRetention(retentionDraft.toInt().coerceIn(1, 20)) },
                        valueRange = 1f..20f,
                        steps = 18,
                        modifier = Modifier.fillMaxWidth(),
                    )
                }

                // Internal snapshots
                SectionCard(str("Internal recovery snapshots"), Icons.Outlined.Restore) {
                    OutlinedButton(onClick = { vm.createInternalSnapshot() }, enabled = !state.busy, modifier = Modifier.fillMaxWidth()) {
                        Icon(Icons.Outlined.Add, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(8.dp))
                        Text(str("Create snapshot now"))
                    }
                    if (state.snapshots.isEmpty()) {
                        Text(str("No snapshots yet"), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    } else {
                        state.snapshots.forEach { snap ->
                            Row(modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(snap.name, style = MaterialTheme.typography.labelMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                    Text(Formats.dateTime(snap.modifiedAt) + " · " + Formats.bytes(snap.sizeBytes), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                }
                                TextButton(onClick = { vm.startRestoreFromSnapshot(snap) }, enabled = !state.busy) { Text(str("Restore")) }
                            }
                        }
                    }
                }

                // Storage usage
                SectionCard(str("Storage usage"), Icons.Outlined.FolderOpen) {
                    Text("${str("Pulp app data")}: ${Formats.bytes(state.storageTotal)}", style = MaterialTheme.typography.titleSmall)
                    state.storageCategories.forEach { cat ->
                        Row(modifier = Modifier.fillMaxWidth().padding(vertical = 2.dp)) {
                            Text(cat.label, style = MaterialTheme.typography.bodySmall, modifier = Modifier.weight(1f))
                            Text(Formats.bytes(cat.bytes), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                }

                // History
                SectionCard(str("Backup history"), Icons.Outlined.CheckCircle) {
                    if (history.isEmpty()) {
                        Text(str("No backups yet"), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    } else {
                        history.forEach { entry ->
                            Row(modifier = Modifier.fillMaxWidth().padding(vertical = 5.dp), verticalAlignment = Alignment.CenterVertically) {
                                Icon(if (entry.encrypted) Icons.Outlined.Lock else Icons.Outlined.CheckCircle, contentDescription = null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(18.dp))
                                Spacer(Modifier.width(8.dp))
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(entry.fileName, style = MaterialTheme.typography.labelMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                    Text(
                                        Formats.dateTime(entry.createdAt) + " · " + Formats.bytes(entry.sizeBytes) + " · " + entry.kind.lowercase().replace('_', ' ') + if (entry.encrypted) " · encrypted" else "",
                                        style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                }
                                if (entry.verified) Icon(Icons.Outlined.CheckCircle, contentDescription = str("Verified"), tint = MaterialTheme.colorScheme.tertiary, modifier = Modifier.size(16.dp))
                            }
                        }
                    }
                }
                Spacer(Modifier.height(24.dp))
            }
        }

        if (state.busy) {
            Surface(
                color = MaterialTheme.colorScheme.scrim.copy(alpha = 0.32f),
                modifier = Modifier.fillMaxSize().pointerInput(Unit) {
                    awaitPointerEventScope {
                        while (true) {
                            val event = awaitPointerEvent()
                            event.changes.forEach { it.consume() }
                        }
                    }
                },
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Surface(shape = RoundedCornerShape(18.dp), tonalElevation = 6.dp, shadowElevation = 8.dp) {
                        Column(modifier = Modifier.padding(22.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(10.dp)) {
                            CircularProgressIndicator(modifier = Modifier.size(28.dp), strokeWidth = 3.dp)
                            Text(state.operation.ifBlank { str("Working…") }, style = MaterialTheme.typography.bodyMedium)
                        }
                    }
                }
            }
        }
        SnackbarHost(snackbar, modifier = Modifier.align(Alignment.BottomCenter).padding(12.dp))
    }

    val previewState = state.restorePreview
    if (previewState != null && previewState.needsPassphrase) {
        PasswordDialog(
            title = str("Encrypted backup"),
            message = if (previewState.wrongPassphrase) str("Wrong passphrase or damaged backup") else str("Enter the passphrase for this backup"),
            onUnlock = { vm.submitRestorePassphrase(it) },
            onDismiss = { vm.dismissRestorePreview() },
        )
    }
    if (previewState != null && previewState.preview != null) {
        RestorePreviewSheet(preview = previewState.preview, busy = state.busy, onRestore = { selection, replace -> vm.performRestore(selection, replace) }, onDismiss = { vm.dismissRestorePreview() })
    }
    state.restoreResult?.let { result ->
        AlertDialog(
            onDismissRequest = { vm.clearRestoreResult() },
            title = { Text(str("Restore complete")) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text("${str("Documents")}: ${result.documents}")
                    Text("${str("Annotations")}: ${result.annotations}")
                    Text("${str("Notes")}: ${result.notes}")
                    Text("${str("Flashcards")}: ${result.flashcards}")
                    Text("${str("Bookmarks")}: ${result.bookmarks}")
                    Text("${str("OCR")}: ${result.ocrPages}")
                    if (result.settingsRestored) Text(str("Settings") + ": " + str("Restored"))
                    result.warnings.forEach { Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error) }
                }
            },
            confirmButton = { TextButton(onClick = { vm.clearRestoreResult() }) { Text(str("OK")) } },
        )
    }
}

private fun defaultViewModelFactory(app: android.app.Application): androidx.lifecycle.ViewModelProvider.Factory =
    object : androidx.lifecycle.ViewModelProvider.Factory {
        @Suppress("UNCHECKED_CAST")
        override fun <T : androidx.lifecycle.ViewModel> create(modelClass: Class<T>): T = BackupViewModel(app) as T
    }

private fun timestampForFile(): String {
    val cal = java.util.Calendar.getInstance()
    return String.format(
        java.util.Locale.US, "%04d%02d%02d-%02d%02d%02d",
        cal.get(java.util.Calendar.YEAR), cal.get(java.util.Calendar.MONTH) + 1, cal.get(java.util.Calendar.DAY_OF_MONTH),
        cal.get(java.util.Calendar.HOUR_OF_DAY), cal.get(java.util.Calendar.MINUTE), cal.get(java.util.Calendar.SECOND),
    )
}

@Composable
private fun SectionCard(title: String, icon: androidx.compose.ui.graphics.vector.ImageVector, content: @Composable ColumnScope.() -> Unit) {
    Surface(shape = RoundedCornerShape(18.dp), tonalElevation = 1.dp, modifier = Modifier.fillMaxWidth()) {
        Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(icon, contentDescription = null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(20.dp))
                Spacer(Modifier.width(8.dp))
                Text(title, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
            }
            content()
        }
    }
}

@Composable
private fun SwitchRow(label: String, checked: Boolean, onChange: (Boolean) -> Unit) {
    Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text(label, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
        Switch(checked = checked, onCheckedChange = onChange)
    }
}

@Composable
private fun RestorePreviewSheet(preview: dev.pumpkinlabs.pulp.core.common.backup.BackupPreview, busy: Boolean, onRestore: (RestoreSelection, Boolean) -> Unit, onDismiss: () -> Unit) {
    val manifest = preview.manifest
    var documents by remember { mutableStateOf(true) }
    var annotations by remember { mutableStateOf(true) }
    var study by remember { mutableStateOf(true) }
    var collections by remember { mutableStateOf(true) }
    var settings by remember { mutableStateOf(true) }
    var includeFiles by remember { mutableStateOf(manifest.includesDocuments) }
    var replaceExisting by remember { mutableStateOf(false) }
    val date = remember(manifest.createdAtEpochMs) { DateFormat.getDateTimeInstance(DateFormat.MEDIUM, DateFormat.SHORT).format(Date(manifest.createdAtEpochMs)) }
    PulpBottomSheet(onDismiss = { if (!busy) onDismiss() }) {
        Column(modifier = Modifier.fillMaxWidth().heightIn(max = 620.dp).verticalScroll(rememberScrollState()).padding(horizontal = 20.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(str("Restore preview"), style = MaterialTheme.typography.titleLarge)
            if (!preview.valid) {
                Surface(shape = RoundedCornerShape(12.dp), color = MaterialTheme.colorScheme.errorContainer, modifier = Modifier.fillMaxWidth()) {
                    Column(modifier = Modifier.padding(12.dp)) {
                        Text(str("Backup verification failed"), style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.onErrorContainer)
                        preview.verificationErrors.take(5).forEach { Text("• $it", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onErrorContainer) }
                    }
                }
            } else {
                Text(str("Verified") + " · " + preview.manifest.appVersion + " · " + date, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.tertiary)
            }
            Text(
                "${str("Documents")}: ${manifest.documentCount} · ${str("Annotations")}: ${manifest.annotationCount} · ${str("Notes")}: ${manifest.noteCount} · ${str("Flashcards")}: ${manifest.flashcardCount} · ${str("Bookmarks")}: ${manifest.bookmarkCount}",
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            if (manifest.note.isNotBlank()) Text(str("Note") + ": " + manifest.note, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            if (manifest.encrypted) Text(str("Encrypted package · decrypted for this preview"), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.primary)
            Text(str("Annotations") + " in this backup were created in Pulp " + manifest.appVersion + ". Managed PDF copies: " + if (manifest.includesDocuments) str("included") else str("not included"), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Spacer(Modifier.height(4.dp))
            CheckRow(str("Documents"), documents) { documents = it }
            if (manifest.includesDocuments) CheckRow(str("Include managed PDF files from backup"), includeFiles) { includeFiles = it }
            CheckRow(str("Annotations"), annotations) { annotations = it }
            CheckRow(str("Study data (notes, flashcards, bookmarks, sessions, OCR)"), study) { study = it }
            CheckRow(str("Collections"), collections) { collections = it }
            CheckRow(str("Settings"), settings) { settings = it }
            Spacer(Modifier.height(4.dp))
            Surface(shape = RoundedCornerShape(12.dp), color = if (replaceExisting) MaterialTheme.colorScheme.errorContainer else MaterialTheme.colorScheme.surfaceContainerLow, modifier = Modifier.fillMaxWidth()) {
                Row(modifier = Modifier.padding(10.dp), verticalAlignment = Alignment.CenterVertically) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(str("Full restore (replace existing data)"), style = MaterialTheme.typography.titleSmall)
                        Text(
                            if (replaceExisting) str("Existing data in the selected categories will be permanently replaced.") else str("Merge with existing data. Matching IDs are updated; other items stay."),
                            style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    Switch(checked = replaceExisting, onCheckedChange = { replaceExisting = it })
                }
            }
            Text(
                str("Reference PDFs are links to files on this device. After restoring on another device, re-import those PDFs from your storage."),
                style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Row(modifier = Modifier.fillMaxWidth().padding(top = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(onClick = onDismiss, enabled = !busy, modifier = Modifier.weight(1f)) { Text(str("Cancel")) }
                Button(
                    onClick = { onRestore(RestoreSelection(documents = documents, annotations = annotations, study = study, collections = collections, settings = settings, includeDocumentFiles = includeFiles), replaceExisting) },
                    enabled = preview.valid && !busy && (documents || annotations || study || collections || settings),
                    modifier = Modifier.weight(1f),
                ) { Text(if (replaceExisting) str("Replace & restore") else str("Restore")) }
            }
            Spacer(Modifier.height(8.dp))
        }
    }
}

@Composable
private fun CheckRow(label: String, checked: Boolean, onChange: (Boolean) -> Unit) {
    Row(modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(8.dp)).clickable { onChange(!checked) }.padding(vertical = 2.dp), verticalAlignment = Alignment.CenterVertically) {
        Checkbox(checked = checked, onCheckedChange = onChange)
        Text(label, style = MaterialTheme.typography.bodyMedium)
    }
}
