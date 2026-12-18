package dev.pumpkinlabs.pulp.feature.studio.pages

import android.app.Application
import android.net.Uri
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import dev.pumpkinlabs.pulp.core.common.export.BlankPageSource
import dev.pumpkinlabs.pulp.core.common.export.ExportKind
import dev.pumpkinlabs.pulp.core.common.export.ExternalPdfPage
import dev.pumpkinlabs.pulp.core.common.export.ImagePageSource
import dev.pumpkinlabs.pulp.core.common.export.NormalizedRect
import dev.pumpkinlabs.pulp.core.common.export.OriginalPage
import dev.pumpkinlabs.pulp.core.common.export.OverlayAnchor
import dev.pumpkinlabs.pulp.core.common.export.PagePlan
import dev.pumpkinlabs.pulp.core.common.export.PagePlanEditor
import dev.pumpkinlabs.pulp.core.common.export.TextOverlaySpec
import dev.pumpkinlabs.pulp.core.common.model.DocumentMode
import dev.pumpkinlabs.pulp.core.common.model.DocumentSummary
import dev.pumpkinlabs.pulp.core.common.model.OpenErrorKind
import dev.pumpkinlabs.pulp.core.data.PulpGraph
import dev.pumpkinlabs.pulp.core.pdf.editor.ExportOutcome
import dev.pumpkinlabs.pulp.core.pdf.engine.PdfOpenException
import dev.pumpkinlabs.pulp.core.pdf.engine.PdfSource
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

data class PendingExternalPdf(val uri: String, val pageCount: Int)

data class PageStudioUiState(
    val document: DocumentSummary? = null,
    val plan: PagePlan? = null,
    val selected: Set<Int> = emptySet(),
    val decorations: List<TextOverlaySpec> = emptyList(),
    val loading: Boolean = true,
    val passwordRequired: Boolean = false,
    val wrongPassword: Boolean = false,
    val error: String? = null,
    val exporting: Boolean = false,
    val exportError: String? = null,
    val lastOutcome: ExportOutcome? = null,
    val pendingExternal: PendingExternalPdf? = null,
    val undoPlan: PagePlan? = null,
    val notice: String? = null,
)

class PageStudioViewModel(application: Application, private val documentId: String) : AndroidViewModel(application) {
    private val graph = PulpGraph.get(application)
    private val _state = MutableStateFlow(PageStudioUiState())
    val state: StateFlow<PageStudioUiState> = _state.asStateFlow()
    private val _events = MutableSharedFlow<String>(extraBufferCapacity = 8)
    val events: SharedFlow<String> = _events.asSharedFlow()
    private var password: String? = null
    private var baseUri: String = ""

    init {
        loadDocument()
    }

    private fun loadDocument() {
        viewModelScope.launch {
            val doc = graph.documents.getDocument(documentId)
            if (doc == null) {
                _state.update { it.copy(loading = false, error = "Document not found") }
                return@launch
            }
            if (doc.isEncrypted) {
                _state.update { it.copy(document = doc, loading = false, passwordRequired = true) }
            } else {
                openWithPassword(null)
            }
        }
    }

    fun submitPassword(pwd: String) {
        _state.update { it.copy(loading = true, wrongPassword = false) }
        openWithPassword(pwd)
    }

    private fun openWithPassword(pwd: String?) {
        viewModelScope.launch {
            val doc = _state.value.document ?: graph.documents.getDocument(documentId)
            if (doc == null) {
                _state.update { it.copy(loading = false, error = "Document not found") }
                return@launch
            }
            try {
                val source = graph.documents.resolveSource(doc)
                withContext(Dispatchers.IO) {
                    graph.pdfEngine.open(source, pwd).use { session ->
                        if (session.pageCount <= 0) error("Empty PDF")
                    }
                }
                password = pwd
                baseUri = when (doc.mode) {
                    DocumentMode.MANAGED -> doc.localPath ?: doc.uri
                    DocumentMode.REFERENCE -> doc.uri
                }
                val plan = PagePlan(baseUri = baseUri, pages = (0 until doc.pageCount).map { OriginalPage(it) }, baseDocumentId = doc.id)
                _state.update {
                    it.copy(
                        document = doc, plan = plan, selected = emptySet(), loading = false,
                        passwordRequired = false, wrongPassword = false, error = null, undoPlan = null,
                    )
                }
            } catch (e: PdfOpenException) {
                if (e.kind == OpenErrorKind.INVALID_PASSWORD) {
                    _state.update { it.copy(loading = false, passwordRequired = true, wrongPassword = true) }
                } else {
                    _state.update { it.copy(loading = false, error = e.message) }
                }
            } catch (e: Exception) {
                _state.update { it.copy(loading = false, error = e.message ?: "Could not open this document") }
            }
        }
    }

    fun toggleSelection(index: Int) = _state.update { s ->
        val next = if (index in s.selected) s.selected - index else s.selected + index
        s.copy(selected = next)
    }

    fun selectAll() = _state.update { s ->
        val plan = s.plan ?: return@update s
        s.copy(selected = if (s.selected.size == plan.pageCount) emptySet() else plan.pages.indices.toSet())
    }

    fun clearSelection() = _state.update { it.copy(selected = emptySet()) }

    private fun updatePlan(transform: (PagePlan) -> PagePlan) {
        _state.update { s ->
            val plan = s.plan ?: return@update s
            val next = transform(plan)
            if (next === plan) return@update s
            s.copy(plan = next, undoPlan = plan, selected = s.selected.filter { it in next.pages.indices }.toSet(), notice = null)
        }
    }

    fun undoPlan() = _state.update { s ->
        if (s.undoPlan == null) s else s.copy(plan = s.undoPlan, undoPlan = null, selected = emptySet())
    }

    private fun insertionIndex(s: PageStudioUiState): Int {
        val plan = s.plan ?: return 0
        return if (s.selected.isEmpty()) plan.pageCount else (s.selected.maxOrNull() ?: -1) + 1
    }

    fun moveSelected(forward: Boolean) {
        _state.update { s ->
            val plan = s.plan ?: return@update s
            val list = plan.pages.toMutableList()
            val sel = s.selected.toMutableSet()
            val positions = if (forward) sel.sortedDescending() else sel.sorted()
            for (pos in positions) {
                val target = if (forward) pos + 1 else pos - 1
                if (target !in list.indices || target in sel) continue
                val tmp = list[pos]
                list[pos] = list[target]
                list[target] = tmp
                sel.remove(pos)
                sel.add(target)
            }
            val next = plan.copy(pages = list)
            if (list == plan.pages) s else s.copy(plan = next, undoPlan = plan, selected = sel.toSet())
        }
    }

    fun rotateSelected(clockwise: Boolean = true) = updatePlan { PagePlanEditor.rotate(it, _state.value.selected, if (clockwise) 1 else 3) }
    fun duplicateSelected() = updatePlan { PagePlanEditor.duplicate(it, _state.value.selected) }
    fun deleteSelected() = updatePlan { PagePlanEditor.remove(it, _state.value.selected).also { _ -> } }
    fun deleteSelectedAndClear() {
        val sel = _state.value.selected
        if (sel.isEmpty()) return
        updatePlan { PagePlanEditor.remove(it, sel) }
        _state.update { it.copy(selected = emptySet()) }
    }

    fun cropSelected(preset: NormalizedRect?) = updatePlan { plan ->
        var p = plan
        _state.value.selected.forEach { idx -> p = PagePlanEditor.setCrop(p, idx, preset) }
        p
    }

    fun addBlankPage(widthPt: Float, heightPt: Float) = updatePlan { plan ->
        PagePlanEditor.insert(plan, insertionIndex(_state.value), listOf(BlankPageSource(widthPt = widthPt, heightPt = heightPt)))
    }

    fun inspectExternalPdf(uri: Uri) {
        viewModelScope.launch {
            try {
                withContext(Dispatchers.IO) {
                    try {
                        getApplication<Application>().contentResolver.takePersistableUriPermission(uri, android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION)
                    } catch (_: SecurityException) { }
                    graph.pdfEngine.open(PdfSource.ContentUri(uri.toString()), null).use { session ->
                        _state.update { it.copy(pendingExternal = PendingExternalPdf(uri.toString(), session.pageCount)) }
                    }
                }
            } catch (e: PdfOpenException) {
                val msg = if (e.kind == OpenErrorKind.PASSWORD_REQUIRED) "Password-protected PDFs cannot be inserted here. Export an unlocked copy first." else e.message
                _events.tryEmit(msg)
            } catch (e: Exception) {
                _events.tryEmit(e.message ?: "Could not read the selected PDF")
            }
        }
    }

    fun confirmExternalPdf(startPage: Int, endPage: Int) {
        val pending = _state.value.pendingExternal ?: return
        val start = startPage.coerceIn(1, pending.pageCount)
        val end = endPage.coerceIn(start, pending.pageCount)
        val specs = (start..end).map { ExternalPdfPage(documentId = "external", uri = pending.uri, pageIndex = it - 1) }
        updatePlan { PagePlanEditor.insert(it, insertionIndex(_state.value), specs) }
        _state.update { it.copy(pendingExternal = null) }
    }

    fun dismissExternal() = _state.update { it.copy(pendingExternal = null) }

    fun addImages(uris: List<Uri>) {
        if (uris.isEmpty()) return
        val specs = uris.mapIndexed { index, uri -> ImagePageSource(uri = uri.toString(), displayName = "Image ${index + 1}") }
        updatePlan { PagePlanEditor.insert(it, insertionIndex(_state.value), specs) }
    }

    fun addDecoration(spec: TextOverlaySpec) = _state.update { it.copy(decorations = it.decorations + spec) }
    fun removeDecoration(index: Int) = _state.update { s -> s.copy(decorations = s.decorations.filterIndexed { i, _ -> i != index }) }

    fun export(uri: Uri, selectedOnly: Boolean = false) {
        val s = _state.value
        val plan = s.plan ?: return
        if (s.exporting) return
        val exportPlan = if (selectedOnly) {
            PagePlanEditor.extract(plan, s.selected)
        } else plan
        viewModelScope.launch {
            _state.update { it.copy(exporting = true, exportError = null) }
            try {
                val outcome = graph.exports.rewritePages(exportPlan, uri, password, metadata = null, decorations = s.decorations)
                _state.update { it.copy(exporting = false, lastOutcome = outcome) }
            } catch (e: Exception) {
                _state.update { it.copy(exporting = false, exportError = e.message ?: "Export failed") }
            }
        }
    }

    fun clearOutcome() = _state.update { it.copy(lastOutcome = null) }
    fun clearExportError() = _state.update { it.copy(exportError = null) }

    companion object {
        fun factory(application: Application, documentId: String): ViewModelProvider.Factory = object : ViewModelProvider.Factory {
            @Suppress("UNCHECKED_CAST")
            override fun <T : ViewModel> create(modelClass: Class<T>): T = PageStudioViewModel(application, documentId) as T
        }
    }
}
