package dev.pumpkinlabs.pulp.feature.studio.ocr

import android.app.Application
import android.net.Uri
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import dev.pumpkinlabs.pulp.core.common.model.DocumentSummary
import dev.pumpkinlabs.pulp.core.common.model.OcrPageText
import dev.pumpkinlabs.pulp.core.common.model.OpenErrorKind
import dev.pumpkinlabs.pulp.core.data.PulpGraph
import dev.pumpkinlabs.pulp.core.pdf.editor.ExportOutcome
import dev.pumpkinlabs.pulp.core.pdf.engine.PdfOpenException
import dev.pumpkinlabs.pulp.core.pdf.ocr.OcrLanguages
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.math.roundToInt

data class OcrUiState(
    val document: DocumentSummary? = null,
    val loading: Boolean = true,
    val passwordRequired: Boolean = false,
    val wrongPassword: Boolean = false,
    val error: String? = null,
    val language: String = "eng",
    val installedLanguages: Set<String> = emptySet(),
    val pageStart: Int = 1,
    val pageEnd: Int = 1,
    val running: Boolean = false,
    val paused: Boolean = false,
    val cancelRequested: Boolean = false,
    val currentPage: Int = 0,
    val totalPages: Int = 0,
    val pages: List<OcrPageText> = emptyList(),
    val exporting: Boolean = false,
    val exportDone: Int = 0,
    val exportTotal: Int = 0,
    val lastOutcome: ExportOutcome? = null,
    val exportError: String? = null,
    val notice: String? = null,
)

class OcrViewModel(application: Application, private val documentId: String) : AndroidViewModel(application) {
    private val graph = PulpGraph.get(application)
    private val _state = MutableStateFlow(OcrUiState())
    val state: StateFlow<OcrUiState> = _state.asStateFlow()
    private var password: String? = null
    private var job: kotlinx.coroutines.Job? = null

    init {
        viewModelScope.launch {
            graph.study.observeOcrPages(documentId).collect { pages -> _state.update { it.copy(pages = pages) } }
        }
        viewModelScope.launch {
            val installed = graph.ocrEngine.installedLanguages()
            _state.update { s ->
                val preferred = listOf("eng", "fas", "ara", "jpn", "kor").firstOrNull { it in installed } ?: s.language
                s.copy(installedLanguages = installed, language = if (s.language !in installed && preferred.isNotEmpty()) preferred else s.language)
            }
        }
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
                _state.update { it.copy(document = doc, loading = false, passwordRequired = true, pageEnd = doc.pageCount.coerceAtLeast(1)) }
            } else {
                verifyAndReady(doc, null)
            }
        }
    }

    fun submitPassword(pwd: String) {
        val doc = _state.value.document ?: return
        viewModelScope.launch {
            _state.update { it.copy(loading = true, wrongPassword = false) }
            verifyAndReady(doc, pwd)
        }
    }

    private suspend fun verifyAndReady(doc: DocumentSummary, pwd: String?) {
        try {
            withContext(Dispatchers.IO) {
                graph.pdfEngine.open(graph.documents.resolveSource(doc), pwd).use { }
            }
            password = pwd
            _state.update {
                it.copy(
                    document = doc, loading = false, passwordRequired = false, wrongPassword = false, error = null,
                    pageStart = it.pageStart.coerceIn(1, doc.pageCount.coerceAtLeast(1)),
                    pageEnd = if (it.pageEnd <= 1 && doc.pageCount > 1) doc.pageCount else it.pageEnd.coerceIn(1, doc.pageCount.coerceAtLeast(1)),
                    totalPages = doc.pageCount,
                )
            }
        } catch (e: PdfOpenException) {
            if (e.kind == OpenErrorKind.INVALID_PASSWORD) _state.update { it.copy(loading = false, passwordRequired = true, wrongPassword = true) }
            else _state.update { it.copy(loading = false, error = e.message) }
        } catch (e: Exception) {
            _state.update { it.copy(loading = false, error = e.message ?: "Could not open document") }
        }
    }

    fun selectLanguage(code: String) = _state.update { it.copy(language = code) }
    fun setPageStart(value: Int) = _state.update { s -> s.copy(pageStart = value.coerceIn(1, (s.document?.pageCount ?: 1).coerceAtLeast(1))) }
    fun setPageEnd(value: Int) = _state.update { s -> s.copy(pageEnd = value.coerceIn(1, (s.document?.pageCount ?: 1).coerceAtLeast(1))) }
    fun clearNotice() = _state.update { it.copy(notice = null) }

    fun startRecognition() {
        val s = _state.value
        val doc = s.document ?: return
        if (s.running) return
        val start = minOf(s.pageStart, s.pageEnd).coerceIn(1, doc.pageCount)
        val end = maxOf(s.pageStart, s.pageEnd).coerceIn(1, doc.pageCount)
        val language = s.language
        job = viewModelScope.launch {
            _state.update { it.copy(running = true, paused = false, cancelRequested = false, currentPage = 0, totalPages = end - start + 1, notice = null) }
            var recognized = 0
            try {
                if (!graph.ocrEngine.ensureLanguageInstalled(language)) {
                    _state.update { it.copy(running = false, notice = "Language data could not be prepared") }
                    return@launch
                }
                _state.update { it.copy(installedLanguages = graph.ocrEngine.installedLanguages()) }
                withContext(Dispatchers.IO) {
                    graph.pdfEngine.open(graph.documents.resolveSource(doc), password).use { session ->
                        for (page1 in start..end) {
                            if (_state.value.cancelRequested) break
                            while (_state.value.paused && !_state.value.cancelRequested) delay(150)
                            if (_state.value.cancelRequested) break
                            _state.update { it.copy(currentPage = page1) }
                            val size = session.pageSizesPt.getOrNull(page1 - 1) ?: continue
                            val requested = 200f / 72f
                            var w = (size.width * requested).roundToInt().coerceAtLeast(1)
                            var h = (size.height * requested).roundToInt().coerceAtLeast(1)
                            val maxSide = 2600
                            if (maxOf(w, h) > maxSide) {
                                val k = maxSide.toFloat() / maxOf(w, h)
                                w = (w * k).roundToInt().coerceAtLeast(1)
                                h = (h * k).roundToInt().coerceAtLeast(1)
                            }
                            while (w.toLong() * h.toLong() > 8_000_000L) {
                                w = (w * 0.85f).roundToInt().coerceAtLeast(1)
                                h = (h * 0.85f).roundToInt().coerceAtLeast(1)
                            }
                            val bitmap = session.renderPage(page1 - 1, w, h) ?: continue
                            try {
                                val result = graph.ocrEngine.recognize(bitmap, language).copy(
                                    pageIndex = page1 - 1,
                                    recognizedAt = System.currentTimeMillis(),
                                )
                                graph.study.saveOcrPages(documentId, listOf(result))
                                recognized++
                            } catch (e: Exception) {
                                _state.update { it.copy(notice = "Page $page1: ${e.message ?: "OCR failed"}") }
                            } finally {
                                bitmap.recycle()
                            }
                        }
                    }
                }
                _state.update {
                    it.copy(
                        running = false, paused = false, cancelRequested = false, currentPage = 0, totalPages = 0,
                        notice = if (it.cancelRequested) "OCR cancelled" else if (recognized > 0) "Recognized $recognized page(s)" else it.notice,
                    )
                }
            } catch (e: PdfOpenException) {
                _state.update { it.copy(running = false, notice = e.message) }
            } catch (e: Exception) {
                _state.update { it.copy(running = false, notice = e.message ?: "OCR failed") }
            }
        }
    }

    fun togglePause() = _state.update { it.copy(paused = !it.paused) }
    fun cancelRecognition() = _state.update { it.copy(cancelRequested = true, paused = false) }

    fun deletePage(pageIndex: Int) {
        viewModelScope.launch { graph.study.deleteOcrPage(documentId, pageIndex) }
    }

    fun exportSearchable(uri: Uri) {
        val doc = _state.value.document ?: return
        if (_state.value.exporting) return
        viewModelScope.launch {
            _state.update { it.copy(exporting = true, exportDone = 0, exportTotal = doc.pageCount, exportError = null) }
            try {
                val pages = _state.value.pages.associateBy { it.pageIndex }
                if (pages.isEmpty()) error("Run OCR on at least one page first")
                val outcome = graph.exports.exportSearchable(
                    document = doc, ocrPages = pages, toUri = uri, password = password,
                    onProgress = { done, total -> _state.update { it.copy(exportDone = done, exportTotal = total) } },
                )
                _state.update { it.copy(exporting = false, lastOutcome = outcome) }
            } catch (e: Exception) {
                _state.update { it.copy(exporting = false, exportError = e.message ?: "Export failed") }
            }
        }
    }

    fun clearOutcome() = _state.update { it.copy(lastOutcome = null) }
    fun clearExportError() = _state.update { it.copy(exportError = null) }

    override fun onCleared() {
        _state.update { it.copy(cancelRequested = true) }
        job?.cancel()
        super.onCleared()
    }

    companion object {
        fun factory(application: Application, documentId: String): ViewModelProvider.Factory = object : ViewModelProvider.Factory {
            @Suppress("UNCHECKED_CAST")
            override fun <T : ViewModel> create(modelClass: Class<T>): T = OcrViewModel(application, documentId) as T
        }
    }
}
