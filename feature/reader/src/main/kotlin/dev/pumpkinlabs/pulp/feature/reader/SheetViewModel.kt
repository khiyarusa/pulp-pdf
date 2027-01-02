package dev.pumpkinlabs.pulp.feature.reader

import android.app.Application
import android.os.SystemClock
import android.util.Log
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import dev.pumpkinlabs.pulp.core.common.model.DocumentSummary
import dev.pumpkinlabs.pulp.core.data.AppLanguage
import dev.pumpkinlabs.pulp.core.data.PulpGraph
import dev.pumpkinlabs.pulp.core.data.ReaderThemeName
import dev.pumpkinlabs.pulp.core.data.ReflowFormats
import dev.pumpkinlabs.pulp.core.rust.PulpCore
import dev.pumpkinlabs.pulp.core.rust.SheetData
import dev.pumpkinlabs.pulp.core.rust.SheetDocument
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

data class SheetUiState(
    val loading: Boolean = true,
    val document: DocumentSummary? = null,
    val book: SheetDocument? = null,
    val sheetIndex: Int = 0,
    val readingTheme: ReaderThemeName = ReaderThemeName.PAPER,
    val language: AppLanguage = AppLanguage.FA,
    val error: ReflowError? = null,
) {
    val sheetCount: Int get() = book?.sheets?.size ?: 0
    val current: SheetData? get() = book?.sheets?.getOrNull(sheetIndex)
}

/** Drives the spreadsheet viewer: extracts XLSX/ODS/CSV/TSV in Rust and tracks the active sheet. */
class SheetViewModel(
    application: Application,
    private val documentId: String,
    private val initialSheetOverride: Int? = null,
) : ViewModel() {
    private val graph = PulpGraph.get(application)
    private val store = graph.store
    private val _state = MutableStateFlow(SheetUiState())
    val state: StateFlow<SheetUiState> = _state.asStateFlow()

    init {
        viewModelScope.launch {
            graph.settings.settings.collect { settings ->
                _state.value = _state.value.copy(
                    language = settings.language,
                    readingTheme = settings.readerTheme,
                )
            }
        }
        viewModelScope.launch { load() }
    }

    private suspend fun load() {
        _state.value = _state.value.copy(loading = true, error = null)
        val document = store.getDocument(documentId)
        if (document == null) {
            _state.value = _state.value.copy(loading = false, error = ReflowError.NOT_FOUND)
            return
        }
        val bytes = store.readBytes(document)
        if (bytes == null) {
            _state.value = _state.value.copy(loading = false, document = document, error = ReflowError.NOT_FOUND)
            return
        }
        val formatId = ReflowFormats.formatIdFor(document.mimeType)
        val started = SystemClock.uptimeMillis()
        val result = withContext(Dispatchers.Default) {
            PulpCore.extractSheet(bytes, formatId, document.title)
        }
        val book = result.getOrNull()
        if (book == null) {
            val message = result.exceptionOrNull()?.message.orEmpty()
            val error = when {
                message.contains("too large", ignoreCase = true) -> ReflowError.TOO_LARGE
                message.contains("unsupported", ignoreCase = true) -> ReflowError.UNSUPPORTED
                else -> ReflowError.CORRUPT
            }
            _state.value = _state.value.copy(loading = false, document = document, error = error)
            return
        }
        val elapsed = (SystemClock.uptimeMillis() - started).toInt()
        Log.i(
            "PulpOffice",
            "sheet_open format=${book.formatId} sheets=${book.sheets.size} rows=${book.sheets.firstOrNull()?.rows?.size ?: 0} open_ms=$elapsed",
        )
        val startSheet = (initialSheetOverride ?: document.lastPage).coerceIn(0, (book.sheets.size - 1).coerceAtLeast(0))
        _state.value = _state.value.copy(
            loading = false,
            document = document,
            book = book,
            sheetIndex = startSheet,
            error = null,
        )
        store.touchOpened(documentId)
    }

    fun selectSheet(index: Int) {
        val book = _state.value.book ?: return
        val clamped = index.coerceIn(0, (book.sheets.size - 1).coerceAtLeast(0))
        if (clamped == _state.value.sheetIndex) return
        _state.value = _state.value.copy(sheetIndex = clamped)
        val count = book.sheets.size
        val progress = if (count <= 0) 0f else (clamped + 1).toFloat() / count
        viewModelScope.launch { store.saveProgress(documentId, clamped, 0f, progress) }
    }

    fun retry() {
        viewModelScope.launch { load() }
    }

    companion object {
        fun factory(documentId: String, initialSheet: Int? = null) = viewModelFactory {
            initializer {
                val app = this[ViewModelProvider.AndroidViewModelFactory.APPLICATION_KEY] as Application
                SheetViewModel(app, documentId, initialSheet)
            }
        }
    }
}
