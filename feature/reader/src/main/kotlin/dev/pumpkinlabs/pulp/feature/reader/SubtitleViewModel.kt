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
import dev.pumpkinlabs.pulp.core.rust.SubtitleCueRecord
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

data class SubtitleUiState(
    val loading: Boolean = true,
    val document: DocumentSummary? = null,
    val format: String = "srt",
    val cues: List<SubtitleCueRecord> = emptyList(),
    val readingTheme: ReaderThemeName = ReaderThemeName.PAPER,
    val language: AppLanguage = AppLanguage.FA,
    val error: ReflowError? = null,
)

/** Loads an SRT or WebVTT subtitle document and parses its timed cues in Rust. */
class SubtitleViewModel(application: Application, private val documentId: String) : ViewModel() {
    private val graph = PulpGraph.get(application)
    private val store = graph.store
    private val _state = MutableStateFlow(SubtitleUiState())
    val state: StateFlow<SubtitleUiState> = _state.asStateFlow()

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
        val format = ReflowFormats.formatIdFor(document.mimeType)
        val started = SystemClock.uptimeMillis()
        val parsed = withContext(Dispatchers.Default) { PulpCore.parseSubtitle(bytes, format) }
        val track = parsed.getOrNull()
        if (track == null) {
            val message = parsed.exceptionOrNull()?.message.orEmpty()
            val error = when {
                message.contains("large", ignoreCase = true) -> ReflowError.TOO_LARGE
                message.contains("support", ignoreCase = true) -> ReflowError.UNSUPPORTED
                else -> ReflowError.CORRUPT
            }
            _state.value = _state.value.copy(loading = false, document = document, format = format, error = error)
            return
        }
        val elapsed = (SystemClock.uptimeMillis() - started).toInt()
        Log.i("PulpMedia", "subtitle_open format=$format cues=${track.cues.size} open_ms=$elapsed")
        _state.value = _state.value.copy(
            loading = false,
            document = document,
            format = format,
            cues = track.cues,
            error = null,
        )
        store.touchOpened(documentId)
    }

    fun retry() {
        viewModelScope.launch { load() }
    }

    companion object {
        fun factory(documentId: String) = viewModelFactory {
            initializer {
                val app = this[ViewModelProvider.AndroidViewModelFactory.APPLICATION_KEY] as Application
                SubtitleViewModel(app, documentId)
            }
        }
    }
}
