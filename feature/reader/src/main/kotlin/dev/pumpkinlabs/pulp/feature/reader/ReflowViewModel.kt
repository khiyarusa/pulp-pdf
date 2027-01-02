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
import dev.pumpkinlabs.pulp.core.data.ReflowFontName
import dev.pumpkinlabs.pulp.core.data.ReflowFormats
import dev.pumpkinlabs.pulp.core.rust.PulpCore
import dev.pumpkinlabs.pulp.core.rust.ReflowDocument
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

enum class ReflowError { NOT_FOUND, CORRUPT, TOO_LARGE, UNSUPPORTED }

data class ReflowUiState(
    val loading: Boolean = true,
    val document: DocumentSummary? = null,
    val book: ReflowDocument? = null,
    val chapterIndex: Int = 0,
    val readingTheme: ReaderThemeName = ReaderThemeName.PAPER,
    val fontScale: Float = 1f,
    val fontName: ReflowFontName = ReflowFontName.SERIF,
    val bookmarks: Set<Int> = emptySet(),
    val language: AppLanguage = AppLanguage.FA,
    val error: ReflowError? = null,
) {
    val chapterCount: Int get() = book?.chapters?.size ?: 0
    val progress: Float
        get() = if (chapterCount <= 0) 0f else (chapterIndex + 1).toFloat() / chapterCount
    val bookmarked: Boolean get() = bookmarks.contains(chapterIndex)
}

/**
 * Drives the reflow reader: extracts a non-PDF document in Rust, tracks the chapter being read,
 * persists reading progress, bookmarks and typography/theme choices through the shared settings.
 */
class ReflowViewModel(
    application: Application,
    private val documentId: String,
    private val initialChapterOverride: Int? = null,
) : ViewModel() {
    private val graph = PulpGraph.get(application)
    private val store = graph.store
    private val _state = MutableStateFlow(ReflowUiState())
    val state: StateFlow<ReflowUiState> = _state.asStateFlow()
    private var progressJob: Job? = null

    init {
        viewModelScope.launch {
            graph.settings.settings.collect { settings ->
                _state.value = _state.value.copy(
                    language = settings.language,
                    readingTheme = settings.readerTheme,
                    fontScale = settings.reflowFontScale,
                    fontName = settings.reflowFont,
                )
            }
        }
        viewModelScope.launch {
            store.observeBookmarks(documentId).collect { list ->
                _state.value = _state.value.copy(bookmarks = list.map { it.pageIndex }.toSet())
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
        val started = SystemClock.uptimeMillis()
        val formatId = ReflowFormats.formatIdFor(document.mimeType)
        val result = withContext(Dispatchers.Default) {
            PulpCore.extractReflow(bytes, formatId, document.title)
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
        val chapters = book.chapters.size
        val startChapter = (initialChapterOverride ?: document.lastPage).coerceIn(0, (chapters - 1).coerceAtLeast(0))
        val elapsed = (SystemClock.uptimeMillis() - started).toInt()
        Log.i(
            "PulpReflow",
            "reflow_open format=${book.formatId} chapters=$chapters blocks=${book.chapters.sumOf { it.blocks.size }} images=${book.images.size} open_ms=$elapsed",
        )
        _state.value = _state.value.copy(
            loading = false,
            document = document,
            book = book,
            chapterIndex = startChapter,
            error = null,
        )
        store.touchOpened(documentId)
    }

    fun setChapter(index: Int) {
        val current = _state.value
        val book = current.book ?: return
        val clamped = index.coerceIn(0, (book.chapters.size - 1).coerceAtLeast(0))
        if (clamped == current.chapterIndex) return
        _state.value = current.copy(chapterIndex = clamped)
        scheduleProgress(clamped)
    }

    private fun scheduleProgress(chapter: Int) {
        val count = _state.value.chapterCount
        val progress = if (count <= 0) 0f else (chapter + 1).toFloat() / count
        progressJob?.cancel()
        progressJob = viewModelScope.launch {
            delay(350)
            store.saveProgress(documentId, chapter, 0f, progress)
        }
    }

    fun toggleBookmark() {
        val chapter = _state.value.chapterIndex
        viewModelScope.launch { store.toggleBookmark(documentId, chapter) }
    }

    fun setTheme(theme: ReaderThemeName) {
        viewModelScope.launch { graph.settings.setReaderTheme(theme) }
    }

    fun setFontName(font: ReflowFontName) {
        viewModelScope.launch { graph.settings.setReflowFont(font) }
    }

    fun stepFont(delta: Float) {
        val next = (_state.value.fontScale + delta).coerceIn(MIN_SCALE, MAX_SCALE)
        viewModelScope.launch { graph.settings.setReflowFontScale(next) }
    }

    fun resetFont() {
        viewModelScope.launch { graph.settings.setReflowFontScale(1f) }
    }

    fun retry() {
        viewModelScope.launch { load() }
    }

    companion object {
        const val MIN_SCALE = 0.8f
        const val MAX_SCALE = 1.8f
        const val SCALE_STEP = 0.1f

        fun factory(documentId: String, initialChapter: Int? = null) = viewModelFactory {
            initializer {
                val app = this[ViewModelProvider.AndroidViewModelFactory.APPLICATION_KEY] as Application
                ReflowViewModel(app, documentId, initialChapter)
            }
        }
    }
}
