package dev.pumpkinlabs.pulp.feature.library

import android.app.Application
import android.net.Uri
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import dev.pumpkinlabs.pulp.core.common.model.DocumentSummary
import dev.pumpkinlabs.pulp.core.data.AppLanguage
import dev.pumpkinlabs.pulp.core.data.DocumentKind
import dev.pumpkinlabs.pulp.core.data.ImportOutcome
import dev.pumpkinlabs.pulp.core.data.PulpGraph
import dev.pumpkinlabs.pulp.core.data.ReflowFormats
import dev.pumpkinlabs.pulp.core.rust.FormatInfo
import dev.pumpkinlabs.pulp.core.rust.PulpCore
import dev.pumpkinlabs.pulp.core.rust.SearchHitRecord
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

enum class LibraryFilter { ALL, READING, FAVORITES, FINISHED }

enum class LibrarySort { RECENT_READ, RECENT_ADDED, TITLE, PROGRESS }

enum class LibraryViewMode { GRID, LIST }

sealed interface LibraryEvent {
    data class Rejected(val format: FormatInfo) : LibraryEvent
    data class Failed(val reason: String) : LibraryEvent
    data class Imported(val count: Int) : LibraryEvent
    data class Deleted(val document: DocumentSummary) : LibraryEvent
    data object Restored : LibraryEvent
}

data class LibraryUiState(
    val loading: Boolean = true,
    val allBooks: List<DocumentSummary> = emptyList(),
    val visibleBooks: List<DocumentSummary> = emptyList(),
    val continueBook: DocumentSummary? = null,
    val query: String = "",
    val filter: LibraryFilter = LibraryFilter.ALL,
    val sort: LibrarySort = LibrarySort.RECENT_READ,
    val viewMode: LibraryViewMode = LibraryViewMode.GRID,
    val importing: Boolean = false,
    val language: AppLanguage = AppLanguage.FA,
    val dark: Boolean = false,
    val textHits: List<SearchHitRecord> = emptyList(),
    val textSearching: Boolean = false,
) {
    val readingCount: Int get() = allBooks.count { LibraryLogic.isReading(it) }
    val favoriteCount: Int get() = allBooks.count { it.favorite }
    val finishedCount: Int get() = allBooks.count { LibraryLogic.isFinished(it) }
}

class LibraryViewModel(application: Application) : AndroidViewModel(application) {
    private val graph = PulpGraph.get(application)
    private val store = graph.store

    private var booksLogged = false
    private var warmJob: Job? = null
    private var searchJob: Job? = null
    private val _state = MutableStateFlow(LibraryUiState())
    val state: StateFlow<LibraryUiState> = _state.asStateFlow()

    private val _events = MutableSharedFlow<LibraryEvent>(extraBufferCapacity = 8)
    val events: SharedFlow<LibraryEvent> = _events.asSharedFlow()

    init {
        viewModelScope.launch {
            store.observeActive().collect { books ->
                _state.value = recompute(_state.value.copy(loading = false, allBooks = books))
                if (!booksLogged) {
                    booksLogged = true
                    android.util.Log.i(
                        "PulpStart",
                        "library_books_emitted_ms=${android.os.SystemClock.uptimeMillis() - android.os.Process.getStartUptimeMillis()} count=${books.size}",
                    )
                }
                warmIndex(books)
            }
        }
        viewModelScope.launch {
            graph.settings.settings.collect { settings ->
                _state.value = _state.value.copy(language = settings.language, dark = settings.dark)
            }
        }
    }

    private fun recompute(current: LibraryUiState): LibraryUiState {
        val visible = LibraryLogic.apply(current.allBooks, current.filter, current.sort, current.query, PulpCore::contains)
        return current.copy(visibleBooks = visible, continueBook = LibraryLogic.continueBook(current.allBooks))
    }

    /**
     * Builds the full-text index for text-based documents after startup so the first search is
     * instant; PDFs are indexed on demand during a search so startup and PDF opening stay light.
     */
    private fun warmIndex(books: List<DocumentSummary>) {
        warmJob?.cancel()
        val textBooks = books.filter { ReflowFormats.kindFor(it.mimeType) != DocumentKind.PDF }
        if (textBooks.isEmpty()) return
        warmJob = viewModelScope.launch(Dispatchers.IO) {
            delay(3_000)
            for (book in textBooks) {
                runCatching { graph.searchIndex.indexDocument(book) }
            }
        }
    }

    fun setQuery(query: String) {
        _state.value = recompute(_state.value.copy(query = query))
        searchJob?.cancel()
        val trimmed = query.trim()
        if (trimmed.length < 2) {
            _state.value = _state.value.copy(textHits = emptyList(), textSearching = false)
            return
        }
        _state.value = _state.value.copy(textSearching = true)
        searchJob = viewModelScope.launch {
            delay(220)
            val books = _state.value.allBooks
            val started = android.os.SystemClock.uptimeMillis()
            val hits = runCatching { graph.searchIndex.search(trimmed, books, 60) }.getOrDefault(emptyList())
            val elapsed = (android.os.SystemClock.uptimeMillis() - started).toInt()
            if (_state.value.query.trim() != trimmed) return@launch
            val indexed = runCatching { graph.searchIndex.indexedCount() }.getOrDefault(0)
            android.util.Log.i(
                "PulpSearch",
                "text_search query_len=${trimmed.length} hits=${hits.size} books=${books.size} indexed=$indexed search_ms=$elapsed",
            )
            _state.value = _state.value.copy(textHits = hits, textSearching = false)
        }
    }

    fun setFilter(filter: LibraryFilter) {
        _state.value = recompute(_state.value.copy(filter = filter))
    }

    fun setSort(sort: LibrarySort) {
        _state.value = recompute(_state.value.copy(sort = sort))
    }

    fun setViewMode(mode: LibraryViewMode) {
        _state.value = _state.value.copy(viewMode = mode)
    }

    fun toggleFavorite(book: DocumentSummary) {
        viewModelScope.launch { store.setFavorite(book.id, !book.favorite) }
    }

    fun delete(book: DocumentSummary) {
        viewModelScope.launch {
            store.deleteDocument(book.id)
            runCatching { graph.searchIndex.remove(book.id) }
            _events.emit(LibraryEvent.Deleted(book))
        }
    }

    fun restore(bookId: String) {
        viewModelScope.launch {
            store.restoreDocument(bookId)
            _events.emit(LibraryEvent.Restored)
        }
    }

    fun toggleLanguage() {
        viewModelScope.launch {
            val next = if (_state.value.language == AppLanguage.FA) AppLanguage.EN else AppLanguage.FA
            graph.settings.setLanguage(next)
        }
    }

    fun toggleDark() {
        viewModelScope.launch { graph.settings.setDark(!_state.value.dark) }
    }

    fun importUris(uris: List<Uri>) {
        if (uris.isEmpty()) return
        viewModelScope.launch {
            _state.value = _state.value.copy(importing = true)
            var imported = 0
            for (uri in uris) {
                when (val outcome = store.importFromUri(uri)) {
                    is ImportOutcome.Imported -> imported++
                    is ImportOutcome.Rejected -> _events.emit(LibraryEvent.Rejected(outcome.format))
                    is ImportOutcome.Failed -> _events.emit(LibraryEvent.Failed(outcome.reason))
                }
            }
            _state.value = _state.value.copy(importing = false)
            if (imported > 0) _events.emit(LibraryEvent.Imported(imported))
        }
    }

    /** Imports a bundled sample (debug-only evidence seeding goes through the same import path). */
    fun importBytes(name: String, bytes: ByteArray, onDone: ((Boolean) -> Unit)? = null) {
        viewModelScope.launch {
            val ok = when (val outcome = store.importFromBytes(name, bytes)) {
                is ImportOutcome.Imported -> true
                is ImportOutcome.Rejected -> {
                    _events.emit(LibraryEvent.Rejected(outcome.format)); false
                }
                is ImportOutcome.Failed -> {
                    _events.emit(LibraryEvent.Failed(outcome.reason)); false
                }
            }
            onDone?.invoke(ok)
        }
    }
}
