package dev.pumpkinlabs.pulp.feature.studio.tools

import android.app.Application
import android.net.Uri
import android.provider.OpenableColumns
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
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
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.Description
import androidx.compose.material.icons.outlined.Image
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material.icons.outlined.PictureAsPdf
import androidx.compose.material.icons.outlined.UploadFile
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import dev.pumpkinlabs.pulp.core.common.export.CompressExportOptions
import dev.pumpkinlabs.pulp.core.common.export.PdfMetadataEdit
import dev.pumpkinlabs.pulp.core.common.model.DocumentSummary
import dev.pumpkinlabs.pulp.core.common.model.OpenErrorKind
import dev.pumpkinlabs.pulp.core.data.PulpGraph
import dev.pumpkinlabs.pulp.core.pdf.editor.ExportOutcome
import dev.pumpkinlabs.pulp.core.pdf.editor.PdfEncryptionSpec
import dev.pumpkinlabs.pulp.core.pdf.engine.PdfOpenException
import dev.pumpkinlabs.pulp.core.ui.components.EmptyState
import dev.pumpkinlabs.pulp.core.ui.components.PulpChip
import dev.pumpkinlabs.pulp.core.ui.components.PulpTopBar
import dev.pumpkinlabs.pulp.core.ui.i18n.str
import dev.pumpkinlabs.pulp.core.ui.util.Formats
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private fun safeFileBase(title: String?): String = (title ?: "document").replace(Regex("[\\\\/:*?\"<>|]"), "_").trim().take(60).ifBlank { "document" }

@Composable
private fun ToolOutcomeDialog(outcome: ExportOutcome?, sourceBytes: Long = -1L, onDismiss: () -> Unit) {
    if (outcome != null) {
        AlertDialog(
            onDismissRequest = onDismiss,
            title = { Text(str("Export complete")) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(str("Page count") + ": ${outcome.pageCount}")
                    if (outcome.byteCount > 0) Text(str("Size") + ": ${Formats.bytes(outcome.byteCount)}" + if (sourceBytes > 0) " (" + str("source") + ": ${Formats.bytes(sourceBytes)})" else "")
                    outcome.warnings.forEach { Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }
                }
            },
            confirmButton = { TextButton(onClick = onDismiss) { Text(str("OK")) } },
        )
    }
}

@Composable
private fun ToolErrorDialog(message: String?, onDismiss: () -> Unit) {
    if (message != null) {
        AlertDialog(
            onDismissRequest = onDismiss,
            title = { Text(str("Export failed")) },
            text = { Text(message) },
            confirmButton = { TextButton(onClick = onDismiss) { Text(str("OK")) } },
        )
    }
}

@Composable
private fun ToolUnlock(wrong: Boolean, onSubmit: (String) -> Unit) {
    var pwd by remember { mutableStateOf("") }
    Column(modifier = Modifier.fillMaxSize().padding(24.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
        Text(str("This PDF is password protected"), style = MaterialTheme.typography.titleLarge)
        if (wrong) Text(str("The password is incorrect"), color = MaterialTheme.colorScheme.error, modifier = Modifier.padding(top = 6.dp))
        OutlinedTextField(value = pwd, onValueChange = { pwd = it }, label = { Text(str("Password")) }, singleLine = true, visualTransformation = PasswordVisualTransformation(), modifier = Modifier.fillMaxWidth().padding(top = 14.dp))
        Button(onClick = { onSubmit(pwd) }, enabled = pwd.isNotEmpty(), modifier = Modifier.fillMaxWidth().padding(top = 10.dp)) { Text(str("Unlock")) }
    }
}

@Composable
private fun ToolSection(title: String, content: @Composable () -> Unit) {
    Surface(shape = RoundedCornerShape(18.dp), tonalElevation = 1.dp, modifier = Modifier.fillMaxWidth()) {
        Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(title, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
            content()
        }
    }
}

@Composable
private fun ToolSwitch(label: String, checked: Boolean, onChange: (Boolean) -> Unit) {
    Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text(label, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
        Switch(checked = checked, onCheckedChange = onChange)
    }
}

// ============================================================================================
// Metadata & security
// ============================================================================================

data class MetadataUiState(
    val document: DocumentSummary? = null,
    val loading: Boolean = true,
    val passwordRequired: Boolean = false,
    val wrongPassword: Boolean = false,
    val error: String? = null,
    val ready: Boolean = false,
    val exporting: Boolean = false,
    val busyLabel: String = "",
    val lastOutcome: ExportOutcome? = null,
    val exportError: String? = null,
    val keywords: String = "",
)

class MetadataViewModel(application: Application, private val documentId: String) : AndroidViewModel(application) {
    private val graph = PulpGraph.get(application)
    private val _state = MutableStateFlow(MetadataUiState())
    val state: StateFlow<MetadataUiState> = _state.asStateFlow()
    private var password: String? = null

    init {
        viewModelScope.launch {
            val doc = graph.documents.getDocument(documentId)
            if (doc == null) {
                _state.update { it.copy(loading = false, error = "Document not found") }
                return@launch
            }
            _state.update { it.copy(document = doc) }
            if (doc.isEncrypted) _state.update { it.copy(loading = false, passwordRequired = true) } else verify(doc, null)
        }
    }

    fun submitPassword(pwd: String) {
        val doc = _state.value.document ?: return
        _state.update { it.copy(loading = true, wrongPassword = false) }
        verify(doc, pwd)
    }

    private fun verify(doc: DocumentSummary, pwd: String?) {
        viewModelScope.launch {
            try {
                val metadata = withContext(Dispatchers.IO) {
                    graph.pdfEngine.open(graph.documents.resolveSource(doc), pwd).use { it.metadata }
                }
                password = pwd
                _state.update {
                    it.copy(
                        loading = false, ready = true, passwordRequired = false, wrongPassword = false,
                        keywords = metadata.keywords,
                    )
                }
            } catch (e: PdfOpenException) {
                if (e.kind == OpenErrorKind.INVALID_PASSWORD) _state.update { it.copy(loading = false, passwordRequired = true, wrongPassword = true) }
                else _state.update { it.copy(loading = false, error = e.message) }
            } catch (e: Exception) {
                _state.update { it.copy(loading = false, error = e.message ?: "Could not open document") }
            }
        }
    }

    fun saveMetadata(uri: Uri, edit: PdfMetadataEdit) = runExport("Exporting updated metadata…") { graph.exports.updateMetadata(_state.value.document!!, edit, uri, password) }
    fun exportEncrypted(uri: Uri, spec: PdfEncryptionSpec) = runExport("Exporting encrypted copy…") { graph.exports.encryptDocument(_state.value.document!!, spec, uri, password) }

    private fun runExport(label: String, block: suspend () -> ExportOutcome) {
        if (_state.value.exporting) return
        viewModelScope.launch {
            _state.update { it.copy(exporting = true, busyLabel = label, exportError = null) }
            try {
                val outcome = withContext(Dispatchers.IO) { block() }
                _state.update { it.copy(exporting = false, lastOutcome = outcome) }
            } catch (e: Exception) {
                _state.update { it.copy(exporting = false, exportError = e.message ?: "Export failed") }
            }
        }
    }

    fun clearOutcome() = _state.update { it.copy(lastOutcome = null) }
    fun clearError() = _state.update { it.copy(exportError = null) }

    companion object {
        fun factory(application: Application, documentId: String): ViewModelProvider.Factory = object : ViewModelProvider.Factory {
            @Suppress("UNCHECKED_CAST")
            override fun <T : ViewModel> create(modelClass: Class<T>): T = MetadataViewModel(application, documentId) as T
        }
    }
}

@Composable
fun MetadataSecurityScreen(documentId: String, onBack: () -> Unit, modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val app = remember(context) { context.applicationContext as android.app.Application }
    val vm: MetadataViewModel = viewModel(key = "meta-$documentId", factory = MetadataViewModel.factory(app, documentId))
    val state by vm.state.collectAsStateWithLifecycle()
    val doc = state.document
    var title by remember(doc?.id) { mutableStateOf(doc?.title.orEmpty()) }
    var author by remember(doc?.id) { mutableStateOf(doc?.author.orEmpty()) }
    var subject by remember(doc?.id) { mutableStateOf(doc?.subject.orEmpty()) }
    var keywords by remember(doc?.id, state.keywords) { mutableStateOf(state.keywords) }
    var userPassword by remember { mutableStateOf("") }
    var ownerPassword by remember { mutableStateOf("") }
    var allowPrinting by remember { mutableStateOf(true) }
    var allowCopying by remember { mutableStateOf(true) }
    var allowAnnotations by remember { mutableStateOf(true) }
    var allowModification by remember { mutableStateOf(true) }
    var pendingEncrypt by remember { mutableStateOf(false) }
    val metaLauncher = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/pdf")) { uri ->
        if (uri != null) vm.saveMetadata(uri, PdfMetadataEdit(title.trim(), author.trim(), subject.trim(), keywords.trim()))
    }
    val encLauncher = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/pdf")) { uri ->
        if (uri != null) {
            vm.exportEncrypted(uri, PdfEncryptionSpec(userPassword, ownerPassword, allowPrinting, allowCopying, allowAnnotations, allowModification))
            userPassword = ""
            ownerPassword = ""
        }
    }

    Box(modifier = modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)) {
        Column(modifier = Modifier.fillMaxSize()) {
            PulpTopBar(title = str("Metadata & security"), subtitle = doc?.title, onBack = onBack)
            when {
                state.loading -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { CircularProgressIndicator() }
                state.passwordRequired -> ToolUnlock(state.wrongPassword, vm::submitPassword)
                state.error != null -> EmptyState(Icons.Outlined.Lock, str("This document could not be opened"), state.error ?: "", modifier = Modifier.fillMaxSize())
                state.ready -> Column(modifier = Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
                    Text(
                        str("Changes are written to a new PDF copy. The original source document is never modified."),
                        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    ToolSection(str("Document metadata")) {
                        OutlinedTextField(value = title, onValueChange = { title = it.take(300) }, label = { Text(str("Title")) }, singleLine = true, modifier = Modifier.fillMaxWidth(), shape = RoundedCornerShape(12.dp))
                        OutlinedTextField(value = author, onValueChange = { author = it.take(200) }, label = { Text(str("Author")) }, singleLine = true, modifier = Modifier.fillMaxWidth(), shape = RoundedCornerShape(12.dp))
                        OutlinedTextField(value = subject, onValueChange = { subject = it.take(500) }, label = { Text(str("Subject")) }, singleLine = true, modifier = Modifier.fillMaxWidth(), shape = RoundedCornerShape(12.dp))
                        OutlinedTextField(value = keywords, onValueChange = { keywords = it.take(500) }, label = { Text(str("Keywords")) }, singleLine = true, modifier = Modifier.fillMaxWidth(), shape = RoundedCornerShape(12.dp))
                        Button(onClick = { metaLauncher.launch(safeFileBase(title.ifBlank { doc?.title }) + "-metadata.pdf") }, enabled = !state.exporting, modifier = Modifier.fillMaxWidth()) {
                            Icon(Icons.Outlined.UploadFile, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(8.dp))
                            Text(str("Export updated metadata"))
                        }
                    }
                    ToolSection(str("Encrypt exported copy (AES-256)")) {
                        Text(
                            str("Encrypting creates a new password-protected PDF. Pulp does not store these passwords. Losing them means losing access to the exported copy."),
                            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        OutlinedTextField(value = userPassword, onValueChange = { userPassword = it.take(200) }, label = { Text(str("User password") + " *") }, singleLine = true, visualTransformation = PasswordVisualTransformation(), modifier = Modifier.fillMaxWidth(), shape = RoundedCornerShape(12.dp))
                        OutlinedTextField(value = ownerPassword, onValueChange = { ownerPassword = it.take(200) }, label = { Text(str("Owner password") + " *") }, singleLine = true, visualTransformation = PasswordVisualTransformation(), modifier = Modifier.fillMaxWidth(), shape = RoundedCornerShape(12.dp))
                        ToolSwitch(str("Allow printing"), allowPrinting) { allowPrinting = it }
                        ToolSwitch(str("Allow copying text"), allowCopying) { allowCopying = it }
                        ToolSwitch(str("Allow annotations"), allowAnnotations) { allowAnnotations = it }
                        ToolSwitch(str("Allow modification"), allowModification) { allowModification = it }
                        Button(
                            onClick = { pendingEncrypt = true },
                            enabled = !state.exporting && userPassword.isNotEmpty() && ownerPassword.isNotEmpty(),
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Icon(Icons.Outlined.Lock, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(8.dp))
                            Text(str("Export encrypted copy"))
                        }
                    }
                    if (state.exporting) {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp)
                            Text(state.busyLabel, style = MaterialTheme.typography.bodySmall)
                        }
                    }
                    Spacer(Modifier.height(20.dp))
                }
            }
        }
    }
    if (pendingEncrypt) {
        AlertDialog(
            onDismissRequest = { pendingEncrypt = false },
            title = { Text(str("Export encrypted copy?")) },
            text = { Text(str("The exported PDF will require the user password to open. Pulp cannot recover forgotten passwords. The original file is unchanged.")) },
            confirmButton = {
                TextButton(onClick = {
                    pendingEncrypt = false
                    encLauncher.launch(safeFileBase(doc?.title) + "-protected.pdf")
                }) { Text(str("Continue")) }
            },
            dismissButton = { TextButton(onClick = { pendingEncrypt = false }) { Text(str("Cancel")) } },
        )
    }
    ToolOutcomeDialog(state.lastOutcome, onDismiss = { vm.clearOutcome() })
    ToolErrorDialog(state.exportError, onDismiss = { vm.clearError() })
}

// ============================================================================================
// Compress & extract
// ============================================================================================

data class ConvertUiState(
    val document: DocumentSummary? = null,
    val loading: Boolean = true,
    val passwordRequired: Boolean = false,
    val wrongPassword: Boolean = false,
    val error: String? = null,
    val ready: Boolean = false,
    val exporting: Boolean = false,
    val label: String = "",
    val done: Int = 0,
    val total: Int = 0,
    val lastOutcome: ExportOutcome? = null,
    val exportError: String? = null,
)

class ConvertViewModel(application: Application, private val documentId: String) : AndroidViewModel(application) {
    private val graph = PulpGraph.get(application)
    private val _state = MutableStateFlow(ConvertUiState())
    val state: StateFlow<ConvertUiState> = _state.asStateFlow()
    private var password: String? = null

    init {
        viewModelScope.launch {
            val doc = graph.documents.getDocument(documentId)
            if (doc == null) {
                _state.update { it.copy(loading = false, error = "Document not found") }
                return@launch
            }
            _state.update { it.copy(document = doc) }
            if (doc.isEncrypted) _state.update { it.copy(loading = false, passwordRequired = true) } else verify(doc, null)
        }
    }

    fun submitPassword(pwd: String) {
        val doc = _state.value.document ?: return
        _state.update { it.copy(loading = true, wrongPassword = false) }
        verify(doc, pwd)
    }

    private fun verify(doc: DocumentSummary, pwd: String?) {
        viewModelScope.launch {
            try {
                withContext(Dispatchers.IO) { graph.pdfEngine.open(graph.documents.resolveSource(doc), pwd).use { } }
                password = pwd
                _state.update { it.copy(loading = false, ready = true, passwordRequired = false, wrongPassword = false) }
            } catch (e: PdfOpenException) {
                if (e.kind == OpenErrorKind.INVALID_PASSWORD) _state.update { it.copy(loading = false, passwordRequired = true, wrongPassword = true) }
                else _state.update { it.copy(loading = false, error = e.message) }
            } catch (e: Exception) {
                _state.update { it.copy(loading = false, error = e.message ?: "Could not open document") }
            }
        }
    }

    fun extractText(uri: Uri) = run("Extracting text…", false) { graph.exports.exportText(_state.value.document!!, uri, password) }
    fun extractImages(uri: Uri) = run("Extracting images…", false) { graph.exports.exportImagesZip(_state.value.document!!, uri, password) }

    fun compress(uri: Uri, dpi: Int, quality: Int, flattenAnnotations: Boolean) = run("Compressing PDF…", true) {
        graph.exports.exportCompressed(
            document = _state.value.document!!, annotationsByPage = null, toUri = uri, password = password,
            options = CompressExportOptions(dpi = dpi, jpegQuality = quality, flattenAnnotations = flattenAnnotations),
            onProgress = { done, total -> _state.update { it.copy(done = done, total = total) } },
        )
    }

    private fun run(label: String, progress: Boolean, block: suspend () -> ExportOutcome) {
        if (_state.value.exporting) return
        viewModelScope.launch {
            _state.update { it.copy(exporting = true, label = label, exportError = null, done = 0, total = if (progress) _state.value.document?.pageCount ?: 0 else 0) }
            try {
                val outcome = withContext(Dispatchers.IO) { block() }
                _state.update { it.copy(exporting = false, lastOutcome = outcome) }
            } catch (e: Exception) {
                _state.update { it.copy(exporting = false, exportError = e.message ?: "Export failed") }
            }
        }
    }

    fun clearOutcome() = _state.update { it.copy(lastOutcome = null) }
    fun clearError() = _state.update { it.copy(exportError = null) }

    companion object {
        fun factory(application: Application, documentId: String): ViewModelProvider.Factory = object : ViewModelProvider.Factory {
            @Suppress("UNCHECKED_CAST")
            override fun <T : ViewModel> create(modelClass: Class<T>): T = ConvertViewModel(application, documentId) as T
        }
    }
}

@Composable
fun ConvertScreen(documentId: String, onBack: () -> Unit, modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val app = remember(context) { context.applicationContext as android.app.Application }
    val vm: ConvertViewModel = viewModel(key = "convert-$documentId", factory = ConvertViewModel.factory(app, documentId))
    val state by vm.state.collectAsStateWithLifecycle()
    val doc = state.document
    var dpi by remember { mutableStateOf(150) }
    var quality by remember { mutableStateOf(72) }
    var flatten by remember { mutableStateOf(true) }
    val textLauncher = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("text/plain")) { uri -> if (uri != null) vm.extractText(uri) }
    val zipLauncher = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/zip")) { uri -> if (uri != null) vm.extractImages(uri) }
    val compressLauncher = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/pdf")) { uri -> if (uri != null) vm.compress(uri, dpi, quality, flatten) }

    Box(modifier = modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)) {
        Column(modifier = Modifier.fillMaxSize()) {
            PulpTopBar(title = str("Compress & extract"), subtitle = doc?.title, onBack = onBack)
            when {
                state.loading -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { CircularProgressIndicator() }
                state.passwordRequired -> ToolUnlock(state.wrongPassword, vm::submitPassword)
                state.error != null -> EmptyState(Icons.Outlined.Description, str("This document could not be opened"), state.error ?: "", modifier = Modifier.fillMaxSize())
                state.ready -> Column(modifier = Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
                    ToolSection(str("Extract content")) {
                        Text(str("Extract embedded text (including OCR text where available) or save images embedded in the PDF."), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            OutlinedButton(onClick = { textLauncher.launch(safeFileBase(doc?.title) + ".txt") }, enabled = !state.exporting, modifier = Modifier.weight(1f)) { Text(str("Plain text (.txt)")) }
                            OutlinedButton(onClick = { zipLauncher.launch(safeFileBase(doc?.title) + "-images.zip") }, enabled = !state.exporting, modifier = Modifier.weight(1f)) { Text(str("Images (.zip)")) }
                        }
                    }
                    ToolSection(str("Rasterized compression")) {
                        Text(
                            str("Rebuilds every page as a JPEG at the chosen DPI and quality. This can greatly reduce size for scans and image-heavy PDFs, but the exported copy loses selectable text, links and forms."),
                            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        Text(str("Resolution"), style = MaterialTheme.typography.labelLarge)
                        Row(modifier = Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            listOf(96, 120, 150, 200).forEach { option -> PulpChip("$option DPI", dpi == option, { dpi = option }) }
                        }
                        Text("${str("JPEG quality")}: $quality", style = MaterialTheme.typography.bodyMedium)
                        Slider(value = quality.toFloat(), onValueChange = { quality = it.toInt().coerceIn(40, 92) }, valueRange = 40f..92f, modifier = Modifier.fillMaxWidth())
                        ToolSwitch(str("Include Pulp annotations"), flatten) { flatten = it }
                        Button(onClick = { compressLauncher.launch(safeFileBase(doc?.title) + "-compressed.pdf") }, enabled = !state.exporting, modifier = Modifier.fillMaxWidth()) {
                            Icon(Icons.Outlined.PictureAsPdf, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(8.dp))
                            Text(str("Create compressed copy"))
                        }
                    }
                    if (state.exporting) {
                        Surface(shape = RoundedCornerShape(14.dp), tonalElevation = 1.dp, modifier = Modifier.fillMaxWidth()) {
                            Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp)
                                    Text(state.label + if (state.total > 0) " ${state.done}/${state.total}" else "", style = MaterialTheme.typography.labelLarge)
                                }
                                if (state.total > 0) LinearProgressIndicator(progress = { state.done.toFloat() / state.total.coerceAtLeast(1) }, modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(4.dp)))
                            }
                        }
                    }
                    Spacer(Modifier.height(20.dp))
                }
            }
        }
    }
    ToolOutcomeDialog(state.lastOutcome, sourceBytes = doc?.sizeBytes ?: -1L, onDismiss = { vm.clearOutcome() })
    ToolErrorDialog(state.exportError, onDismiss = { vm.clearError() })
}

// ============================================================================================
// Images to PDF
// ============================================================================================

data class ImagesToPdfUiState(
    val images: List<Uri> = emptyList(),
    val busy: Boolean = false,
    val lastOutcome: ExportOutcome? = null,
    val error: String? = null,
    val message: String? = null,
)

class ImagesToPdfViewModel(application: Application) : AndroidViewModel(application) {
    private val graph = PulpGraph.get(application)
    private val _state = MutableStateFlow(ImagesToPdfUiState())
    val state: StateFlow<ImagesToPdfUiState> = _state.asStateFlow()

    fun addImages(uris: List<Uri>) {
        if (uris.isEmpty()) return
        _state.update { s ->
            val next = (s.images + uris).distinct()
            if (next.size > 2000) s.copy(message = "Limit is 2000 images") else s.copy(images = next)
        }
    }

    fun removeImage(uri: Uri) = _state.update { it.copy(images = it.images - uri) }
    fun clearImages() = _state.update { it.copy(images = emptyList()) }

    fun createPdf(uri: Uri) {
        if (_state.value.busy) return
        val images = _state.value.images
        if (images.isEmpty()) return
        viewModelScope.launch {
            _state.update { it.copy(busy = true, error = null) }
            try {
                val outcome = graph.exports.exportImagesAsPdf(images.map { it.toString() }, uri)
                _state.update { it.copy(busy = false, lastOutcome = outcome) }
            } catch (e: Exception) {
                _state.update { it.copy(busy = false, error = e.message ?: "Could not create PDF") }
            }
        }
    }

    fun clearOutcome() = _state.update { it.copy(lastOutcome = null) }
    fun clearError() = _state.update { it.copy(error = null) }
    fun clearMessage() = _state.update { it.copy(message = null) }
}

@Composable
fun ImagesToPdfScreen(onBack: () -> Unit, modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val app = remember(context) { context.applicationContext as android.app.Application }
    val vm: ImagesToPdfViewModel = viewModel(factory = object : ViewModelProvider.Factory {
        @Suppress("UNCHECKED_CAST")
        override fun <T : ViewModel> create(modelClass: Class<T>): T = ImagesToPdfViewModel(app) as T
    })
    val state by vm.state.collectAsStateWithLifecycle()
    val addLauncher = rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { uris -> vm.addImages(uris) }
    val pdfLauncher = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/pdf")) { uri -> if (uri != null) vm.createPdf(uri) }
    val snackbar = remember { androidx.compose.material3.SnackbarHostState() }
    androidx.compose.runtime.LaunchedEffect(state.message) {
        state.message?.let { snackbar.showSnackbar(it); vm.clearMessage() }
    }

    Box(modifier = modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)) {
        Column(modifier = Modifier.fillMaxSize()) {
            PulpTopBar(title = str("Images to PDF"), onBack = onBack)
            if (state.images.isEmpty()) {
                EmptyState(
                    icon = Icons.Outlined.Image,
                    title = str("No images selected"),
                    body = str("Choose photos or scanned images from your device. Each image becomes one PDF page, fitted to A4 while keeping its aspect ratio."),
                    actionLabel = str("Choose images"),
                    onAction = { addLauncher.launch(arrayOf("image/*")) },
                    modifier = Modifier.weight(1f),
                )
            } else {
                Column(modifier = Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(str("%1\$d images selected", state.images.size), style = MaterialTheme.typography.titleSmall)
                    state.images.forEachIndexed { index, uri ->
                        Surface(shape = RoundedCornerShape(12.dp), tonalElevation = 1.dp, modifier = Modifier.fillMaxWidth()) {
                            Row(modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                                Text("${index + 1}", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary, modifier = Modifier.width(30.dp))
                                Text(
                                    uri.lastPathSegment?.substringAfterLast('/') ?: uri.toString(),
                                    style = MaterialTheme.typography.bodySmall, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f),
                                )
                                IconButton(onClick = { vm.removeImage(uri) }, enabled = !state.busy) { Icon(Icons.Outlined.DeleteOutline, contentDescription = str("Remove"), modifier = Modifier.size(18.dp)) }
                            }
                        }
                    }
                }
                Surface(tonalElevation = 3.dp, modifier = Modifier.fillMaxWidth()) {
                    Row(modifier = Modifier.padding(12.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedButton(onClick = { addLauncher.launch(arrayOf("image/*")) }, enabled = !state.busy, modifier = Modifier.weight(1f)) { Text(str("Add images")) }
                        Button(onClick = { pdfLauncher.launch("images-${System.currentTimeMillis() / 1000}.pdf") }, enabled = !state.busy, modifier = Modifier.weight(1f)) {
                            if (state.busy) CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp, color = MaterialTheme.colorScheme.onPrimary) else Text(str("Create PDF"))
                        }
                    }
                }
            }
        }
        androidx.compose.material3.SnackbarHost(snackbar, modifier = Modifier.align(Alignment.BottomCenter).padding(12.dp))
    }
    ToolOutcomeDialog(state.lastOutcome, onDismiss = { vm.clearOutcome() })
    ToolErrorDialog(state.error, onDismiss = { vm.clearError() })
}
