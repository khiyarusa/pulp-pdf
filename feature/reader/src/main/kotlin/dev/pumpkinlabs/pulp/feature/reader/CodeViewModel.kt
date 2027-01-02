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
import dev.pumpkinlabs.pulp.core.rust.CodeLineRecord
import dev.pumpkinlabs.pulp.core.rust.JsonOutlineNodeRecord
import dev.pumpkinlabs.pulp.core.rust.PulpCore
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

data class CodeUiState(
    val loading: Boolean = true,
    val document: DocumentSummary? = null,
    val language: String = "text",
    val lines: List<CodeLineRecord> = emptyList(),
    val tree: List<JsonOutlineNodeRecord> = emptyList(),
    val treeMode: Boolean = false,
    val readingTheme: ReaderThemeName = ReaderThemeName.PAPER,
    val languageSetting: AppLanguage = AppLanguage.FA,
    val error: ReflowError? = null,
)

/** Loads a text or code document and highlights it line by line in Rust, with a JSON tree mode. */
class CodeViewModel(application: Application, private val documentId: String) : ViewModel() {
    private val graph = PulpGraph.get(application)
    private val store = graph.store
    private val _state = MutableStateFlow(CodeUiState())
    val state: StateFlow<CodeUiState> = _state.asStateFlow()

    init {
        viewModelScope.launch {
            graph.settings.settings.collect { settings ->
                _state.value = _state.value.copy(
                    languageSetting = settings.language,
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
        if (bytes.size > MAX_TEXT_BYTES) {
            _state.value = _state.value.copy(loading = false, document = document, error = ReflowError.TOO_LARGE)
            return
        }
        val formatId = ReflowFormats.formatIdFor(document.mimeType)
        val started = SystemClock.uptimeMillis()
        val text = bytes.toString(Charsets.UTF_8).removePrefix("\uFEFF")
        val extension = document.localPath?.substringAfterLast('.', "")?.takeIf { it.isNotBlank() && it.length <= 6 }
        val languageName = if (extension != null) "${document.title}.$extension" else document.title
        val language = withContext(Dispatchers.Default) {
            PulpCore.detectCodeLanguage(languageName, document.mimeType)
        }
        val lines = withContext(Dispatchers.Default) { PulpCore.highlightCode(text, language) }
        val tree = if (formatId == "json") {
            withContext(Dispatchers.Default) { PulpCore.jsonOutline(text).getOrNull() }.orEmpty()
        } else {
            emptyList()
        }
        val elapsed = (SystemClock.uptimeMillis() - started).toInt()
        Log.i(
            "PulpMedia",
            "code_open format=$formatId language=$language lines=${lines.size} nodes=${tree.size} open_ms=$elapsed",
        )
        _state.value = _state.value.copy(
            loading = false,
            document = document,
            language = language,
            lines = lines,
            tree = tree,
            treeMode = false,
            error = null,
        )
        store.touchOpened(documentId)
    }

    fun toggleTree() {
        if (_state.value.tree.isEmpty()) return
        _state.value = _state.value.copy(treeMode = !_state.value.treeMode)
    }

    fun retry() {
        viewModelScope.launch { load() }
    }

    companion object {
        private const val MAX_TEXT_BYTES = 4 * 1024 * 1024

        fun factory(documentId: String) = viewModelFactory {
            initializer {
                val app = this[ViewModelProvider.AndroidViewModelFactory.APPLICATION_KEY] as Application
                CodeViewModel(app, documentId)
            }
        }
    }
}
