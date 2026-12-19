package dev.pumpkinlabs.pulp.feature.studio.ocr

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.DocumentScanner
import androidx.compose.material.icons.outlined.PictureAsPdf
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import dev.pumpkinlabs.pulp.core.ui.components.EmptyState
import dev.pumpkinlabs.pulp.core.ui.components.PulpChip
import dev.pumpkinlabs.pulp.core.ui.components.PulpTopBar
import dev.pumpkinlabs.pulp.core.ui.i18n.str
import dev.pumpkinlabs.pulp.core.ui.util.Formats
import dev.pumpkinlabs.pulp.core.pdf.ocr.OcrLanguages

@Composable
fun OcrScreen(documentId: String, onBack: () -> Unit, modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val app = remember(context) { context.applicationContext as android.app.Application }
    val vm: OcrViewModel = viewModel(key = "ocr-$documentId", factory = OcrViewModel.factory(app, documentId))
    val state by vm.state.collectAsStateWithLifecycle()
    val strings = dev.pumpkinlabs.pulp.core.ui.i18n.LocalPulpStrings.current
    val snackbar = remember { SnackbarHostState() }
    val exportLauncher = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/pdf")) { uri ->
        if (uri != null) vm.exportSearchable(uri)
    }
    LaunchedEffect(state.notice) {
        state.notice?.let {
            snackbar.showSnackbar(strings.format(it))
            vm.clearNotice()
        }
    }

    Box(modifier = modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)) {
        Column(modifier = Modifier.fillMaxSize()) {
            PulpTopBar(
                title = str("OCR & searchable PDF"),
                subtitle = state.document?.title,
                onBack = onBack,
                actions = {
                    IconButton(onClick = {
                        val name = (state.document?.title ?: "document").replace(Regex("[\\\\/:*?\"<>|]"), "_").take(60).ifBlank { "document" }
                        exportLauncher.launch("$name-searchable.pdf")
                    }, enabled = state.pages.isNotEmpty() && !state.exporting && !state.running) {
                        Icon(Icons.Outlined.PictureAsPdf, contentDescription = str("Export"), tint = MaterialTheme.colorScheme.primary)
                    }
                },
            )
            when {
                state.loading -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { CircularProgressIndicator() }
                state.passwordRequired -> UnlockOcr(state, vm::submitPassword)
                state.error != null -> EmptyState(Icons.Outlined.DocumentScanner, str("This document could not be opened"), state.error ?: "", modifier = Modifier.fillMaxSize())                else -> {
                    var startText by remember(state.pageStart) { mutableStateOf(state.pageStart.toString()) }
                    var endText by remember(state.pageEnd) { mutableStateOf(state.pageEnd.toString()) }
                    Column(modifier = Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Surface(shape = RoundedCornerShape(18.dp), tonalElevation = 1.dp, modifier = Modifier.fillMaxWidth()) {
                        Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                            Text(str("Offline OCR"), style = MaterialTheme.typography.titleMedium)
                            Text(
                                str("Recognize scanned pages fully offline with Tesseract 5. Recognized text is saved with the document, is searchable in the reader, and can be exported as an invisible text layer over the page images."),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                            Text(str("Language"), style = MaterialTheme.typography.labelLarge)
                            Row(modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                OcrLanguages.ALL.forEach { lang ->
                                    PulpChip(
                                        "${lang.nativeName} · ${lang.displayName}",
                                        state.language == lang.code,
                                        { vm.selectLanguage(lang.code) },
                                        enabled = !state.running,
                                    )
                                }
                            }
                            Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
                                OutlinedTextField(
                                    value = startText,
                                    onValueChange = { raw ->
                                        startText = raw.filter { c -> c.isDigit() }.take(6)
                                        startText.toIntOrNull()?.let { vm.setPageStart(it) }
                                    },
                                    label = { Text(str("From page")) }, singleLine = true,
                                    enabled = !state.running,
                                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                                    modifier = Modifier.weight(1f), shape = RoundedCornerShape(12.dp),
                                )
                                OutlinedTextField(
                                    value = endText,
                                    onValueChange = { raw ->
                                        endText = raw.filter { c -> c.isDigit() }.take(6)
                                        endText.toIntOrNull()?.let { vm.setPageEnd(it) }
                                    },
                                    label = { Text(str("To page")) }, singleLine = true,
                                    enabled = !state.running,
                                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                                    modifier = Modifier.weight(1f), shape = RoundedCornerShape(12.dp),
                                )
                            }
                            if (state.running) {
                                val total = state.totalPages.coerceAtLeast(1)
                                val done = if (state.currentPage > 0) (state.currentPage - minOf(state.pageStart, state.pageEnd)).coerceAtLeast(0) else 0
                                LinearProgressIndicator(progress = { (done.toFloat() / total).coerceIn(0f, 1f) }, modifier = Modifier.fillMaxWidth().height(6.dp).clip(RoundedCornerShape(4.dp)))
                                Text(
                                    str("Page %1\$d of %2\$d", done.coerceAtMost(total), total) + if (state.paused) " · " + str("Paused") else " · " + str("Recognizing…"),
                                    style = MaterialTheme.typography.labelMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    OutlinedButton(onClick = { vm.togglePause() }) { Text(if (state.paused) str("Resume") else str("Pause")) }
                                    OutlinedButton(onClick = { vm.cancelRecognition() }) { Text(str("Cancel")) }
                                }
                            } else {
                                Button(onClick = { vm.startRecognition() }, modifier = Modifier.fillMaxWidth(), enabled = (state.document?.pageCount ?: 0) > 0) {
                                    Icon(Icons.Outlined.DocumentScanner, contentDescription = null, modifier = Modifier.size(18.dp))
                                    Spacer(Modifier.width(8.dp))
                                    Text(str("Recognize text"))
                                }
                            }
                        }
                    }
                    if (state.exporting) {
                        Surface(shape = RoundedCornerShape(16.dp), tonalElevation = 1.dp, modifier = Modifier.fillMaxWidth()) {
                            Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                Text(str("Exporting…") + " ${state.exportDone} / ${state.exportTotal}", style = MaterialTheme.typography.labelLarge)
                                LinearProgressIndicator(progress = { if (state.exportTotal > 0) state.exportDone.toFloat() / state.exportTotal else 0f }, modifier = Modifier.fillMaxWidth())
                            }
                        }
                    }
                    if (state.pages.isNotEmpty()) {
                        Button(onClick = {
                            val name = (state.document?.title ?: "document").replace(Regex("[\\\\/:*?\"<>|]"), "_").take(60).ifBlank { "document" }
                            exportLauncher.launch("$name-searchable.pdf")
                        }, enabled = !state.exporting && !state.running, modifier = Modifier.fillMaxWidth()) {
                            Icon(Icons.Outlined.PictureAsPdf, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(8.dp))
                            Text(str("Searchable OCR PDF"))
                        }
                        Text(str("%1\$d recognized pages", state.pages.size), style = MaterialTheme.typography.titleSmall)
                        state.pages.forEach { page ->
                            Surface(shape = RoundedCornerShape(14.dp), tonalElevation = 1.dp, modifier = Modifier.fillMaxWidth()) {
                                Column(modifier = Modifier.padding(14.dp)) {
                                    Row(verticalAlignment = Alignment.CenterVertically) {
                                        Text(str("Page %1\$d", page.pageIndex + 1), style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.primary, modifier = Modifier.weight(1f))
                                        Text("${page.language.uppercase()} · ${page.meanConfidence}% · ${Formats.date(page.recognizedAt)}", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                        IconButton(onClick = { vm.deletePage(page.pageIndex) }, modifier = Modifier.size(32.dp)) {
                                            Icon(Icons.Outlined.DeleteOutline, contentDescription = str("Delete"), modifier = Modifier.size(17.dp))
                                        }
                                    }
                                    Spacer(Modifier.height(4.dp))
                                    Text(page.text.ifBlank { "—" }, style = MaterialTheme.typography.bodySmall, maxLines = 5, overflow = TextOverflow.Ellipsis, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                }
                            }
                        }
                    } else {
                        Surface(shape = RoundedCornerShape(16.dp), color = MaterialTheme.colorScheme.surfaceContainerLow, modifier = Modifier.fillMaxWidth()) {
                            Text(
                                str("No pages recognized yet. Choose a language and page range, then tap Recognize text."),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.padding(16.dp),
                            )
                        }
                    }
                    Spacer(Modifier.height(20.dp))
                }
                }
            }
        }
        SnackbarHost(snackbar, modifier = Modifier.align(Alignment.BottomCenter).padding(12.dp))
    }

    state.lastOutcome?.let { outcome ->
        AlertDialog(
            onDismissRequest = { vm.clearOutcome() },
            title = { Text(str("Export complete")) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text("${str("Page count")}: ${outcome.pageCount}")
                    if (outcome.byteCount > 0) Text("${str("Size")}: ${Formats.bytes(outcome.byteCount)}")
                    outcome.warnings.forEach { Text(it, style = MaterialTheme.typography.bodySmall) }
                }
            },
            confirmButton = { TextButton(onClick = { vm.clearOutcome() }) { Text(str("OK")) } },
        )
    }
    state.exportError?.let { msg ->
        AlertDialog(
            onDismissRequest = { vm.clearExportError() },
            title = { Text(str("Export failed")) },
            text = { Text(msg) },
            confirmButton = { TextButton(onClick = { vm.clearExportError() }) { Text(str("OK")) } },
        )
    }
}

@Composable
private fun UnlockOcr(state: OcrUiState, onSubmit: (String) -> Unit) {
    var pwd by remember { mutableStateOf("") }
    Column(modifier = Modifier.fillMaxSize().padding(24.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
        Text(str("This PDF is password protected"), style = MaterialTheme.typography.titleLarge)
        if (state.wrongPassword) Text(str("The password is incorrect"), color = MaterialTheme.colorScheme.error, modifier = Modifier.padding(top = 6.dp))
        OutlinedTextField(
            value = pwd, onValueChange = { pwd = it }, label = { Text(str("Password")) }, singleLine = true,
            visualTransformation = PasswordVisualTransformation(), modifier = Modifier.fillMaxWidth().padding(top = 14.dp),
        )
        Button(onClick = { onSubmit(pwd) }, enabled = pwd.isNotEmpty(), modifier = Modifier.fillMaxWidth().padding(top = 10.dp)) { Text(str("Unlock")) }
    }
}
