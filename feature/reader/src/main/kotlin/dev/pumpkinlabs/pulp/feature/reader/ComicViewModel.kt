package dev.pumpkinlabs.pulp.feature.reader

import android.app.Application
import android.graphics.Bitmap
import android.os.SystemClock
import android.util.Log
import android.util.LruCache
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
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** One comic page: the archive entry index and its file name. */
data class ComicPage(val index: Int, val name: String)

data class ComicUiState(
    val loading: Boolean = true,
    val document: DocumentSummary? = null,
    val pages: List<ComicPage> = emptyList(),
    val currentPage: Int = 0,
    val bitmap: Bitmap? = null,
    val pageLoading: Boolean = false,
    val rightToLeft: Boolean = false,
    val readingTheme: ReaderThemeName = ReaderThemeName.PAPER,
    val language: AppLanguage = AppLanguage.FA,
    val error: ReflowError? = null,
) {
    val pageCount: Int get() = pages.size
}

/**
 * Drives the comic reader (CBZ/CBR/CB7/CBT): lists image pages in Rust, sorts them naturally,
 * extracts and decodes pages off the main thread and keeps the neighbours warm.
 */
class ComicViewModel(application: Application, private val documentId: String) : ViewModel() {
    private val graph = PulpGraph.get(application)
    private val store = graph.store
    private val _state = MutableStateFlow(ComicUiState())
    val state: StateFlow<ComicUiState> = _state.asStateFlow()
    private var archiveBytes: ByteArray? = null
    private var formatId: String = "cbz"
    private var progressJob: Job? = null
    private var pageJob: Job? = null
    private val cache = LruCache<Int, Bitmap>(3)

    init {
        viewModelScope.launch {
            graph.settings.settings.collect { settings ->
                _state.value = _state.value.copy(
                    language = settings.language,
                    readingTheme = settings.readerTheme,
                    rightToLeft = settings.comicRtl,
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
        formatId = ReflowFormats.formatIdFor(document.mimeType)
        val started = SystemClock.uptimeMillis()
        val listing = withContext(Dispatchers.Default) { PulpCore.listArchive(bytes, formatId) }
        val archive = listing.getOrNull()
        if (archive == null) {
            val message = listing.exceptionOrNull()?.message.orEmpty()
            val error = when {
                message.contains("password", ignoreCase = true) -> ReflowError.UNSUPPORTED
                message.contains("safety limit", ignoreCase = true) -> ReflowError.TOO_LARGE
                else -> ReflowError.CORRUPT
            }
            _state.value = _state.value.copy(loading = false, document = document, error = error)
            return
        }
        val pages = archive.entries
            .filter { !it.isDir && ReflowFormats.isImageName(it.name) }
            .sortedWith { a, b -> compareNatural(a.name, b.name) }
            .map { ComicPage(it.index.toInt(), it.name) }
        if (pages.isEmpty()) {
            _state.value = _state.value.copy(loading = false, document = document, error = ReflowError.CORRUPT)
            return
        }
        archiveBytes = bytes
        val start = document.lastPage.coerceIn(0, pages.size - 1)
        val elapsed = (SystemClock.uptimeMillis() - started).toInt()
        Log.i("PulpMedia", "comic_open format=$formatId pages=${pages.size} open_ms=$elapsed")
        _state.value = _state.value.copy(
            loading = false,
            document = document,
            pages = pages,
            currentPage = start,
            error = null,
        )
        store.touchOpened(documentId)
        loadPage(start)
    }

    fun setPage(index: Int) {
        val pages = _state.value.pages
        if (pages.isEmpty()) return
        val clamped = index.coerceIn(0, pages.size - 1)
        if (clamped == _state.value.currentPage) return
        _state.value = _state.value.copy(currentPage = clamped)
        loadPage(clamped)
        val progress = (clamped + 1).toFloat() / pages.size
        progressJob?.cancel()
        progressJob = viewModelScope.launch {
            delay(350)
            store.saveProgress(documentId, clamped, 0f, progress)
        }
    }

    /** Returns a page bitmap already decoded in the warm cache, or null when it must load. */
    fun bitmapFor(index: Int): Bitmap? = cache.get(index)

    fun toggleRtl() {
        val next = !_state.value.rightToLeft
        _state.value = _state.value.copy(rightToLeft = next)
        viewModelScope.launch { graph.settings.setComicRtl(next) }
    }

    private fun loadPage(index: Int) {
        val page = _state.value.pages.getOrNull(index) ?: return
        val cached = cache.get(index)
        if (cached != null) {
            _state.value = _state.value.copy(bitmap = cached, pageLoading = false)
            prefetch(index)
            return
        }
        pageJob?.cancel()
        pageJob = viewModelScope.launch {
            _state.value = _state.value.copy(pageLoading = true)
            val bytes = archiveBytes
            val bitmap = if (bytes == null) {
                null
            } else {
                withContext(Dispatchers.Default) {
                    val raw = PulpCore.extractArchiveEntry(bytes, formatId, page.index).getOrNull()
                    if (raw == null) null else decodeBitmapSampled(raw, 1440, 1440)
                }
            }
            if (bitmap == null) {
                if (_state.value.currentPage == index) {
                    _state.value = _state.value.copy(pageLoading = false, error = ReflowError.CORRUPT)
                }
                return@launch
            }
            cache.put(index, bitmap)
            if (_state.value.currentPage == index) {
                _state.value = _state.value.copy(bitmap = bitmap, pageLoading = false)
            }
            prefetch(index)
        }
    }

    private fun prefetch(index: Int) {
        val bytes = archiveBytes ?: return
        val pages = _state.value.pages
        for (neighbor in listOf(index + 1, index - 1)) {
            if (neighbor !in pages.indices || cache.get(neighbor) != null) continue
            viewModelScope.launch(Dispatchers.Default) {
                val raw = PulpCore.extractArchiveEntry(bytes, formatId, pages[neighbor].index).getOrNull() ?: return@launch
                val bitmap = decodeBitmapSampled(raw, 1440, 1440) ?: return@launch
                cache.put(neighbor, bitmap)
            }
        }
    }

    fun retry() {
        viewModelScope.launch { load() }
    }

    override fun onCleared() {
        pageJob?.cancel()
        progressJob?.cancel()
        cache.evictAll()
        super.onCleared()
    }

    companion object {
        fun factory(documentId: String) = viewModelFactory {
            initializer {
                val app = this[ViewModelProvider.AndroidViewModelFactory.APPLICATION_KEY] as Application
                ComicViewModel(app, documentId)
            }
        }
    }
}
