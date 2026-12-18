package dev.pumpkinlabs.pulp.feature.studio.redact

import android.app.Application
import android.graphics.Bitmap
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowLeft
import androidx.compose.material.icons.automirrored.outlined.ArrowRight
import androidx.compose.material.icons.outlined.ChevronLeft
import androidx.compose.material.icons.outlined.ChevronRight
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material.icons.outlined.Undo
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import dev.pumpkinlabs.pulp.core.common.export.NormalizedRect
import dev.pumpkinlabs.pulp.core.common.export.RedactionExportOptions
import dev.pumpkinlabs.pulp.core.common.export.RedactionPlan
import dev.pumpkinlabs.pulp.core.common.model.DocumentSummary
import dev.pumpkinlabs.pulp.core.common.model.OpenErrorKind
import dev.pumpkinlabs.pulp.core.data.PulpGraph
import dev.pumpkinlabs.pulp.core.pdf.editor.ExportOutcome
import dev.pumpkinlabs.pulp.core.pdf.engine.PdfOpenException
import dev.pumpkinlabs.pulp.core.pdf.engine.PdfSession
import dev.pumpkinlabs.pulp.core.ui.components.ConfirmDialog
import dev.pumpkinlabs.pulp.core.ui.components.EmptyState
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
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

data class RedactionUiState(
    val document: DocumentSummary? = null,
    val loading: Boolean = true,
    val passwordRequired: Boolean = false,
    val wrongPassword: Boolean = false,
    val error: String? = null,
    val pageIndex: Int = 0,
    val pageCount: Int = 0,
    val pageBitmap: Bitmap? = null,
    val rendering: Boolean = false,
    val regions: Map<Int, List<NormalizedRect>> = emptyMap(),
    val exporting: Boolean = false,
    val exportDone: Int = 0,
    val exportTotal: Int = 0,
    val lastOutcome: ExportOutcome? = null,
    val exportError: String? = null,
)

class RedactionViewModel(application: Application, private val documentId: String) : AndroidViewModel(application) {
    private val graph = PulpGraph.get(application)
    private val _state = MutableStateFlow(RedactionUiState())
    val state: StateFlow<RedactionUiState> = _state.asStateFlow()
    private var session: PdfSession? = null
    private var password: String? = null
    private var renderJob: kotlinx.coroutines.Job? = null

    init {
        viewModelScope.launch {
            val doc = graph.documents.getDocument(documentId)
            if (doc == null) {
                _state.update { it.copy(loading = false, error = "Document not found") }
                return@launch
            }
            _state.update { it.copy(document = doc) }
            if (doc.isEncrypted) _state.update { it.copy(loading = false, passwordRequired = true) } else open(null)
        }
    }

    fun submitPassword(pwd: String) {
        _state.update { it.copy(loading = true, wrongPassword = false) }
        open(pwd)
    }

    private fun open(pwd: String?) {
        viewModelScope.launch {
            val doc = _state.value.document ?: return@launch
            try {
                val opened = withContext(Dispatchers.IO) { graph.pdfEngine.open(graph.documents.resolveSource(doc), pwd) }
                session?.let { runCatching { it.close() } }
                session = opened
                password = pwd
                _state.update {
                    it.copy(
                        loading = false, passwordRequired = false, wrongPassword = false, error = null,
                        pageIndex = 0, pageCount = opened.pageCount,
                    )
                }
                render(0)
            } catch (e: PdfOpenException) {
                if (e.kind == OpenErrorKind.INVALID_PASSWORD) _state.update { it.copy(loading = false, passwordRequired = true, wrongPassword = true) }
                else _state.update { it.copy(loading = false, error = e.message) }
            } catch (e: Exception) {
                _state.update { it.copy(loading = false, error = e.message ?: "Could not open the document") }
            }
        }
    }

    private fun render(pageIndex: Int) {
        val s = session ?: return
        renderJob?.cancel()
        renderJob = viewModelScope.launch {
            _state.update { it.copy(rendering = true) }
            val bmp = withContext(Dispatchers.IO) {
                val size = s.pageSizesPt.getOrNull(pageIndex) ?: return@withContext null
                val targetW = 1200f
                var w = targetW.roundToInt()
                var h = (w * size.height / size.width).roundToInt().coerceAtLeast(1)
                val maxH = 1800
                if (h > maxH) {
                    val k = maxH.toFloat() / h
                    w = (w * k).roundToInt().coerceAtLeast(1)
                    h = maxH
                }
                runCatching { s.renderPage(pageIndex, w, h) }.getOrNull()
            }
            _state.update { it.copy(pageBitmap = bmp, rendering = false) }
        }
    }

    fun goToPage(index: Int) {
        val count = _state.value.pageCount
        if (count <= 0) return
        val target = index.coerceIn(0, count - 1)
        if (target == _state.value.pageIndex) return
        _state.update { it.copy(pageIndex = target, pageBitmap = null) }
        render(target)
    }

    fun addRegion(rect: NormalizedRect) {
        val page = _state.value.pageIndex
        _state.update { s -> s.copy(regions = s.regions + (page to ((s.regions[page].orEmpty()) + rect.normalized()))) }
    }

    fun undoRegion() {
        val page = _state.value.pageIndex
        _state.update { s ->
            val list = s.regions[page].orEmpty()
            if (list.isEmpty()) s else s.copy(regions = s.regions + (page to list.dropLast(1)))
        }
    }

    fun clearPage() {
        val page = _state.value.pageIndex
        _state.update { s -> s.copy(regions = s.regions + (page to emptyList())) }
    }

    fun export(uri: Uri) {
        val doc = _state.value.document ?: return
        if (_state.value.exporting) return
        val plan = RedactionPlan(_state.value.regions)
        if (!plan.isNotEmpty) {
            _state.update { it.copy(exportError = "Mark at least one area to redact") }
            return
        }
        viewModelScope.launch {
            _state.update { it.copy(exporting = true, exportError = null, exportDone = 0, exportTotal = _state.value.pageCount) }
            try {
                val outcome = graph.exports.exportRedacted(
                    document = doc,
                    annotationsByPage = null,
                    plan = plan,
                    toUri = uri,
                    password = password,
                    options = RedactionExportOptions(),
                    onProgress = { done, total -> _state.update { it.copy(exportDone = done, exportTotal = total) } },
                )
                _state.update { it.copy(exporting = false, lastOutcome = outcome) }
            } catch (e: Exception) {
                _state.update { it.copy(exporting = false, exportError = e.message ?: "Redaction export failed") }
            }
        }
    }

    fun clearOutcome() = _state.update { it.copy(lastOutcome = null) }
    fun clearExportError() = _state.update { it.copy(exportError = null) }

    override fun onCleared() {
        renderJob?.cancel()
        runCatching { session?.close() }
        session = null
        super.onCleared()
    }

    companion object {
        fun factory(application: Application, documentId: String): ViewModelProvider.Factory = object : ViewModelProvider.Factory {
            @Suppress("UNCHECKED_CAST")
            override fun <T : ViewModel> create(modelClass: Class<T>): T = RedactionViewModel(application, documentId) as T
        }
    }
}

private fun fitRect(container: Size, bitmapW: Int, bitmapH: Int): Rect {
    if (bitmapW <= 0 || bitmapH <= 0 || container.width <= 0f || container.height <= 0f) return Rect.Zero
    val scale = min(container.width / bitmapW, container.height / bitmapH)
    val w = bitmapW * scale
    val h = bitmapH * scale
    val left = (container.width - w) / 2f
    val top = (container.height - h) / 2f
    return Rect(left, top, left + w, top + h)
}

private fun normalizePoint(point: Offset, image: Rect): Offset? {
    if (image.width <= 0f || image.height <= 0f) return null
    if (point.x < image.left || point.x > image.right || point.y < image.top || point.y > image.bottom) return null
    return Offset(((point.x - image.left) / image.width).coerceIn(0f, 1f), ((point.y - image.top) / image.height).coerceIn(0f, 1f))
}

@Composable
fun RedactionScreen(documentId: String, onBack: () -> Unit, modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val app = remember(context) { context.applicationContext as android.app.Application }
    val vm: RedactionViewModel = viewModel(key = "redact-$documentId", factory = RedactionViewModel.factory(app, documentId))
    val state by vm.state.collectAsStateWithLifecycle()
    var confirmExport by remember { mutableStateOf(false) }
    val exportLauncher = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/pdf")) { uri ->
        if (uri != null) vm.export(uri)
    }
    val currentRegions = state.regions[state.pageIndex].orEmpty()
    val totalRegions = state.regions.values.sumOf { it.size }

    Box(modifier = modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)) {
        Column(modifier = Modifier.fillMaxSize()) {
            PulpTopBar(title = str("Redaction"), subtitle = state.document?.title, onBack = onBack)
            when {
                state.loading -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { CircularProgressIndicator() }
                state.passwordRequired -> RedactionUnlock(state.wrongPassword, vm::submitPassword)
                state.error != null -> EmptyState(Icons.Outlined.Lock, str("This document could not be opened"), state.error ?: "", modifier = Modifier.fillMaxSize())
                else -> Column(modifier = Modifier.fillMaxSize()) {
                    Surface(shape = RoundedCornerShape(14.dp), color = MaterialTheme.colorScheme.errorContainer, contentColor = MaterialTheme.colorScheme.onErrorContainer, modifier = Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 8.dp)) {
                        Text(
                            str("Irreversible rasterized redaction: the exported copy is rebuilt as images and all original text, links, forms and vector objects are removed on every page. Blacked-out content cannot be recovered."),
                            style = MaterialTheme.typography.labelSmall,
                            modifier = Modifier.padding(12.dp),
                        )
                    }
                    Row(modifier = Modifier.fillMaxWidth().padding(horizontal = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                        IconButton(onClick = { vm.goToPage(state.pageIndex - 1) }, enabled = state.pageIndex > 0) { Icon(Icons.AutoMirrored.Outlined.ArrowLeft, contentDescription = str("Previous page")) }
                        Text(str("Page %1\$d of %2\$d", state.pageIndex + 1, state.pageCount.coerceAtLeast(1)), style = MaterialTheme.typography.labelLarge, modifier = Modifier.weight(1f))
                        TextButton(onClick = { vm.undoRegion() }, enabled = currentRegions.isNotEmpty()) {
                            Icon(Icons.Outlined.Undo, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(4.dp))
                            Text(str("Undo"))
                        }
                        TextButton(onClick = { vm.clearPage() }, enabled = currentRegions.isNotEmpty()) {
                            Icon(Icons.Outlined.DeleteOutline, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(4.dp))
                            Text(str("Clear"))
                        }
                        IconButton(onClick = { vm.goToPage(state.pageIndex + 1) }, enabled = state.pageIndex < state.pageCount - 1) { Icon(Icons.AutoMirrored.Outlined.ArrowRight, contentDescription = str("Next page")) }
                    }
                    Box(modifier = Modifier.weight(1f).fillMaxWidth().padding(horizontal = 14.dp, vertical = 4.dp)) {
                        val bitmap = state.pageBitmap
                        if (bitmap != null) {
                            var dragStart by remember(bitmap, state.pageIndex) { mutableStateOf<Offset?>(null) }
                            var dragEnd by remember(bitmap, state.pageIndex) { mutableStateOf<Offset?>(null) }
                            Image(
                                bitmap = bitmap.asImageBitmap(),
                                contentDescription = str("Page %1\$d", state.pageIndex + 1),
                                contentScale = ContentScale.Fit,
                                modifier = Modifier.fillMaxSize(),
                            )
                            Canvas(
                                modifier = Modifier
                                    .fillMaxSize()
                                    .pointerInput(bitmap, state.pageIndex) {
                                        detectDragGestures(
                                            onDragStart = { offset ->
                                                val image = fitRect(Size(size.width.toFloat(), size.height.toFloat()), bitmap.width, bitmap.height)
                                                dragStart = normalizePoint(offset, image)?.let { Offset(image.left + it.x * image.width, image.top + it.y * image.height) }
                                                dragEnd = dragStart
                                            },
                                            onDrag = { change, _ ->
                                                change.consume()
                                                val image = fitRect(Size(size.width.toFloat(), size.height.toFloat()), bitmap.width, bitmap.height)
                                                dragEnd = normalizePoint(change.position, image)?.let { Offset(image.left + it.x * image.width, image.top + it.y * image.height) }
                                            },
                                            onDragEnd = {
                                                val image = fitRect(Size(size.width.toFloat(), size.height.toFloat()), bitmap.width, bitmap.height)
                                                val s = dragStart; val e = dragEnd
                                                if (s != null && e != null) {
                                                    val ns = normalizePoint(s, image); val ne = normalizePoint(e, image)
                                                    if (ns != null && ne != null) {
                                                        val rect = NormalizedRect(min(ns.x, ne.x), min(ns.y, ne.y), max(ns.x, ne.x), max(ns.y, ne.y))
                                                        if (rect.width > 0.006f && rect.height > 0.004f) vm.addRegion(rect)
                                                    }
                                                }
                                                dragStart = null; dragEnd = null
                                            },
                                            onDragCancel = { dragStart = null; dragEnd = null },
                                        )
                                    },
                            ) {
                                val image = fitRect(size, bitmap.width, bitmap.height)
                                if (image.width <= 0f) return@Canvas
                                currentRegions.forEach { r ->
                                    val n = r.normalized()
                                    val left = image.left + n.left * image.width
                                    val top = image.top + n.top * image.height
                                    val w = n.width * image.width
                                    val h = n.height * image.height
                                    drawRect(Color.Black, Offset(left, top), Size(w, h))
                                    drawRect(Color(0xFFD32F2F), Offset(left, top), Size(w, h), style = Stroke(width = 2.dp.toPx()))
                                }
                                val s = dragStart; val e = dragEnd
                                if (s != null && e != null) {
                                    val left = min(s.x, e.x); val top = min(s.y, e.y)
                                    drawRect(Color.Black.copy(alpha = 0.78f), Offset(left, top), Size(kotlin.math.abs(e.x - s.x), kotlin.math.abs(e.y - s.y)))
                                    drawRect(Color(0xFFD32F2F), Offset(left, top), Size(kotlin.math.abs(e.x - s.x), kotlin.math.abs(e.y - s.y)), style = Stroke(width = 2.dp.toPx()))
                                }
                            }
                            if (state.rendering) {
                                Box(modifier = Modifier.fillMaxSize().background(Color(0x66000000)), contentAlignment = Alignment.Center) { CircularProgressIndicator() }
                            }
                        } else {
                            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { CircularProgressIndicator() }
                        }
                    }
                    Text(
                        str("Drag over the page to mark areas to redact. %1\$d area(s) marked.", totalRegions),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp),
                    )
                    Surface(tonalElevation = 3.dp, modifier = Modifier.fillMaxWidth()) {
                        Column(modifier = Modifier.navigationBarsPadding().padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            if (state.exporting) {
                                LinearProgressIndicator(progress = { if (state.exportTotal > 0) state.exportDone.toFloat() / state.exportTotal else 0f }, modifier = Modifier.fillMaxWidth())
                                Text("${str("Exporting…")} ${state.exportDone} / ${state.exportTotal}", style = MaterialTheme.typography.labelSmall)
                            }
                            Button(
                                onClick = { confirmExport = true },
                                enabled = totalRegions > 0 && !state.exporting,
                                modifier = Modifier.fillMaxWidth(),
                            ) {
                                Icon(Icons.Outlined.Lock, contentDescription = null, modifier = Modifier.size(18.dp))
                                Spacer(Modifier.width(8.dp))
                                Text(str("Apply irreversible redaction"))
                            }
                        }
                    }
                }
            }
        }
    }

    if (confirmExport) {
        ConfirmDialog(
            title = str("Apply irreversible redaction?"),
            text = str("Pulp will create a new image-only PDF with the marked areas permanently burned in. Every page is rasterized, so text selection, links, forms and existing annotations are flattened or removed in the exported copy. The original file is not modified."),
            confirmLabel = str("Redact & export"),
            destructive = true,
            onConfirm = {
                confirmExport = false
                val name = (state.document?.title ?: "document").replace(Regex("[\\\\/:*?\"<>|]"), "_").trim().take(60).ifBlank { "document" }
                exportLauncher.launch("$name-redacted.pdf")
            },
            onDismiss = { confirmExport = false },
        )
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
private fun RedactionUnlock(wrong: Boolean, onSubmit: (String) -> Unit) {
    var pwd by remember { mutableStateOf("") }
    Column(modifier = Modifier.fillMaxSize().padding(24.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
        Text(str("This PDF is password protected"), style = MaterialTheme.typography.titleLarge)
        if (wrong) Text(str("The password is incorrect"), color = MaterialTheme.colorScheme.error, modifier = Modifier.padding(top = 6.dp))
        OutlinedTextField(value = pwd, onValueChange = { pwd = it }, label = { Text(str("Password")) }, singleLine = true, visualTransformation = PasswordVisualTransformation(), modifier = Modifier.fillMaxWidth().padding(top = 14.dp))
        Button(onClick = { onSubmit(pwd) }, enabled = pwd.isNotEmpty(), modifier = Modifier.fillMaxWidth().padding(top = 10.dp)) { Text(str("Unlock")) }
    }
}
