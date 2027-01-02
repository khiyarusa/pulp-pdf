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
import dev.pumpkinlabs.pulp.core.rust.SlideDeck
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

data class SlidesUiState(
    val loading: Boolean = true,
    val document: DocumentSummary? = null,
    val deck: SlideDeck? = null,
    val currentSlide: Int = 0,
    val readingTheme: ReaderThemeName = ReaderThemeName.PAPER,
    val language: AppLanguage = AppLanguage.FA,
    val error: ReflowError? = null,
) {
    val slideCount: Int get() = deck?.slides?.size ?: 0
}

/** Drives the slide viewer: extracts PPTX/ODP in Rust and tracks the visible slide. */
class SlidesViewModel(
    application: Application,
    private val documentId: String,
    private val initialSlideOverride: Int? = null,
) : ViewModel() {
    private val graph = PulpGraph.get(application)
    private val store = graph.store
    private val _state = MutableStateFlow(SlidesUiState())
    val state: StateFlow<SlidesUiState> = _state.asStateFlow()
    private var progressJob: Job? = null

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
            PulpCore.extractSlides(bytes, formatId, document.title)
        }
        val deck = result.getOrNull()
        if (deck == null) {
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
        Log.i("PulpOffice", "slides_open format=${deck.formatId} slides=${deck.slides.size} open_ms=$elapsed")
        val startSlide = (initialSlideOverride ?: document.lastPage).coerceIn(0, (deck.slides.size - 1).coerceAtLeast(0))
        _state.value = _state.value.copy(
            loading = false,
            document = document,
            deck = deck,
            currentSlide = startSlide,
            error = null,
        )
        store.touchOpened(documentId)
    }

    fun setSlide(index: Int) {
        val deck = _state.value.deck ?: return
        val clamped = index.coerceIn(0, (deck.slides.size - 1).coerceAtLeast(0))
        if (clamped == _state.value.currentSlide) return
        _state.value = _state.value.copy(currentSlide = clamped)
        val count = deck.slides.size
        val progress = if (count <= 0) 0f else (clamped + 1).toFloat() / count
        progressJob?.cancel()
        progressJob = viewModelScope.launch {
            delay(350)
            store.saveProgress(documentId, clamped, 0f, progress)
        }
    }

    fun retry() {
        viewModelScope.launch { load() }
    }

    companion object {
        fun factory(documentId: String, initialSlide: Int? = null) = viewModelFactory {
            initializer {
                val app = this[ViewModelProvider.AndroidViewModelFactory.APPLICATION_KEY] as Application
                SlidesViewModel(app, documentId, initialSlide)
            }
        }
    }
}
