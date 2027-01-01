package dev.pumpkinlabs.pulp.feature.reader

import android.app.Application
import android.graphics.Bitmap
import android.util.Log
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import dev.pumpkinlabs.pulp.core.common.model.DocumentSummary
import dev.pumpkinlabs.pulp.core.common.model.PageSizePt
import dev.pumpkinlabs.pulp.core.data.AppLanguage
import dev.pumpkinlabs.pulp.core.data.OpenOutcome
import dev.pumpkinlabs.pulp.core.data.PageFilterName
import dev.pumpkinlabs.pulp.core.data.PulpGraph
import dev.pumpkinlabs.pulp.core.data.ReaderThemeName
import dev.pumpkinlabs.pulp.core.pdf.engine.PdfSession
import dev.pumpkinlabs.pulp.core.rust.AnnotationRecord
import dev.pumpkinlabs.pulp.core.rust.AnnotationStyleRecord
import dev.pumpkinlabs.pulp.core.rust.StrokePointRecord
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap

enum class ReaderError { NOT_FOUND, CORRUPT, TOO_LARGE, OPEN_FAILED, STORAGE }

data class ReaderUiState(
    val loading: Boolean = true,
    val document: DocumentSummary? = null,
    val pageCount: Int = 0,
    val pageSize: PageSizePt = PageSizePt(595f, 842f),
    val currentPage: Int = 0,
    val bookmarks: Set<Int> = emptySet(),
    val annotations: List<AnnotationRecord> = emptyList(),
    val corruptAnnotations: Int = 0,
    val readingTheme: ReaderThemeName = ReaderThemeName.PAPER,
    val pageFilter: PageFilterName = PageFilterName.NORMAL,
    val pagedMode: Boolean = true,
    val penMode: Boolean = false,
    val penColorArgb: Long = 0xFFE0661B,
    val penWidthPt: Float = 3f,
    val canUndo: Boolean = false,
    val canRedo: Boolean = false,
    val error: ReaderError? = null,
    val passwordRequired: Boolean = false,
    val passwordWrong: Boolean = false,
    val language: AppLanguage = AppLanguage.FA,
    val saving: Boolean = false,
)

class ReaderViewModel(application: Application, private val documentId: String) : ViewModel() {
    private val graph = PulpGraph.get(application)
    private val store = graph.store
    private val annotationStore = graph.annotationStore

    private val _state = MutableStateFlow(ReaderUiState())
    val state: StateFlow<ReaderUiState> = _state.asStateFlow()

    private var renderer: PageRenderer? = null
    private var sessionSizes: List<PageSizePt>? = null
    private val sizeCache = ConcurrentHashMap<Int, PageSizePt>()
    @Volatile
    private var openStartedAt = 0L
    @Volatile
    private var firstPageLogged = false
    private var progressJob: Job? = null
    private val undoStack = ArrayDeque<AnnotationRecord>()
    private val redoStack = ArrayDeque<AnnotationRecord>()

    init {
        viewModelScope.launch {
            graph.settings.settings.collect { settings ->
                _state.value = _state.value.copy(
                    language = settings.language,
                    readingTheme = settings.readerTheme,
                    pageFilter = settings.pageFilter,
                    pagedMode = settings.pagedMode,
                )
            }
        }
        viewModelScope.launch {
            store.observeBookmarks(documentId).collect { list ->
                _state.value = _state.value.copy(bookmarks = list.map { it.pageIndex }.toSet())
            }
        }
        viewModelScope.launch { openDocument(null) }
    }

    private suspend fun openDocument(password: String?) {
        openStartedAt = System.currentTimeMillis()
        firstPageLogged = false
        _state.value = _state.value.copy(loading = true, error = null)
        val document = store.getDocument(documentId)
        if (document == null) {
            _state.value = _state.value.copy(loading = false, error = ReaderError.NOT_FOUND)
            return
        }
        when (val outcome = store.openSession(document, password)) {
            is OpenOutcome.Opened -> attachSession(document, outcome.session)
            is OpenOutcome.PasswordRequired -> {
                _state.value = _state.value.copy(
                    loading = false,
                    document = document,
                    passwordRequired = true,
                    passwordWrong = outcome.wrongAttempt,
                )
            }
            is OpenOutcome.Failed -> {
                _state.value = _state.value.copy(
                    loading = false,
                    document = document,
                    error = when (outcome.reason) {
                        "too_large" -> ReaderError.TOO_LARGE
                        "not_found" -> ReaderError.NOT_FOUND
                        "corrupt" -> ReaderError.CORRUPT
                        else -> ReaderError.OPEN_FAILED
                    },
                )
            }
        }
    }

    private suspend fun attachSession(document: DocumentSummary, session: PdfSession) {
        val pageCount = session.pageCount
        if (pageCount <= 0) {
            runCatching { session.close() }
            _state.value = _state.value.copy(loading = false, document = document, error = ReaderError.CORRUPT)
            return
        }
        if (document.isEncrypted) {
            runCatching { store.updateAfterUnlock(document.id, session) }
        }
        renderer?.close()
        // Sizes are resolved lazily by the session; only the page we are about to draw is touched.
        val sizes = withContext(Dispatchers.IO) { runCatching { session.pageSizesPt }.getOrNull() }
        sessionSizes = sizes
        sizeCache.clear()
        val initialPage = document.lastPage.coerceIn(0, pageCount - 1)
        val initialSize = withContext(Dispatchers.IO) {
            runCatching { sizes?.getOrNull(initialPage) }.getOrNull()
        } ?: PageSizePt(595f, 842f)
        sizeCache[initialPage] = initialSize
        renderer = PageRenderer(session, sizes ?: List(pageCount) { PageSizePt(595f, 842f) })
        val loaded = annotationStore.loadForDocument(documentId)
        undoStack.clear()
        redoStack.clear()
        _state.value = _state.value.copy(
            loading = false,
            document = store.getDocument(documentId) ?: document,
            pageCount = pageCount,
            pageSize = initialSize,
            currentPage = initialPage,
            annotations = loaded.annotations,
            corruptAnnotations = loaded.corruptCount,
            passwordRequired = false,
            passwordWrong = false,
            error = null,
            canUndo = false,
            canRedo = false,
        )
        store.touchOpened(documentId)
        persistProgress(initialPage)
    }

    fun cachedPageSize(page: Int): PageSizePt? = sizeCache[page]

    /** Resolves a page's size off the main thread (the PDF session opens the page lazily). */
    suspend fun pageSizeFor(page: Int): PageSizePt {
        sizeCache[page]?.let { return it }
        val sizes = sessionSizes ?: return _state.value.pageSize
        val resolved = withContext(Dispatchers.IO) {
            runCatching { sizes.getOrNull(page) }.getOrNull()
        } ?: return _state.value.pageSize
        sizeCache[page] = resolved
        if (_state.value.currentPage == page) {
            _state.value = _state.value.copy(pageSize = resolved)
        }
        return resolved
    }

    suspend fun renderPage(pageIndex: Int, widthPx: Int): Bitmap? {
        val started = openStartedAt
        val bitmap = renderer?.render(pageIndex, widthPx)
        if (bitmap != null && !firstPageLogged && started > 0L) {
            firstPageLogged = true
            val elapsed = System.currentTimeMillis() - started
            Log.i("PulpOpen", "open_to_first_page_ms=$elapsed")
        }
        return bitmap
    }

    fun cachedPage(pageIndex: Int, widthPx: Int): Bitmap? = renderer?.cached(pageIndex, widthPx)

    fun unlock(password: String) {
        viewModelScope.launch { openDocument(password) }
    }

    fun retry() {
        viewModelScope.launch { openDocument(null) }
    }

    fun setPage(pageIndex: Int) {
        val current = _state.value
        if (pageIndex == current.currentPage || pageIndex !in 0 until current.pageCount) return
        val cached = sizeCache[pageIndex]
        _state.value = current.copy(currentPage = pageIndex, pageSize = cached ?: current.pageSize)
        persistProgress(pageIndex)
        if (cached == null) {
            viewModelScope.launch { pageSizeFor(pageIndex) }
        }
    }

    private fun persistProgress(pageIndex: Int) {
        val pageCount = _state.value.pageCount.coerceAtLeast(1)
        progressJob?.cancel()
        progressJob = viewModelScope.launch {
            val progress = ((pageIndex + 1).toFloat() / pageCount).coerceIn(0f, 1f)
            store.saveProgress(documentId, pageIndex, 0f, progress)
        }
    }

    fun toggleBookmark() {
        val page = _state.value.currentPage
        viewModelScope.launch { store.toggleBookmark(documentId, page) }
    }

    fun setTheme(theme: ReaderThemeName) {
        _state.value = _state.value.copy(readingTheme = theme)
        viewModelScope.launch { graph.settings.setReaderTheme(theme) }
    }

    fun setFilter(filter: PageFilterName) {
        _state.value = _state.value.copy(pageFilter = filter)
        viewModelScope.launch { graph.settings.setPageFilter(filter) }
    }

    fun setPagedMode(paged: Boolean) {
        _state.value = _state.value.copy(pagedMode = paged)
        viewModelScope.launch { graph.settings.setPagedMode(paged) }
    }

    fun setPenMode(enabled: Boolean) {
        _state.value = _state.value.copy(penMode = enabled)
    }

    fun setPenColor(argb: Long) {
        _state.value = _state.value.copy(penColorArgb = argb)
    }

    fun setPenWidth(widthPt: Float) {
        _state.value = _state.value.copy(penWidthPt = widthPt.coerceIn(0.5f, 24f))
    }

    /** Saves a finished pen stroke through the Rust codec and the checksummed atomic store. */
    fun addStroke(pageIndex: Int, points: List<StrokePointRecord>) {
        if (points.size < 2) return
        val current = _state.value
        val now = System.currentTimeMillis()
        val maxZ = current.annotations.filter { it.pageIndex == pageIndex }.maxOfOrNull { it.zIndex } ?: 0
        viewModelScope.launch {
            val size = pageSizeFor(pageIndex)
            val record = AnnotationRecord(
                id = UUID.randomUUID().toString(),
                documentId = documentId,
                pageIndex = pageIndex,
                typeOrdinal = 0,
                style = AnnotationStyleRecord(
                    colorArgb = current.penColorArgb,
                    alpha = 1f,
                    widthPt = current.penWidthPt,
                    brushOrdinal = 0,
                    textureOrdinal = 0,
                    smoothing = 0.35f,
                    pressureEnabled = true,
                    taper = true,
                    fontSizePt = 12f,
                    fillColorArgb = null,
                    seed = 0L,
                ),
                points = points,
                rects = emptyList(),
                text = "",
                imageBytes = null,
                imageMime = "image/png",
                rotationDeg = 0f,
                zIndex = maxZ + 1,
                groupId = null,
                locked = false,
                pageWidthPt = size.width,
                pageHeightPt = size.height,
                createdAt = now,
                updatedAt = now,
            )
            _state.value = _state.value.copy(saving = true)
            val saved = annotationStore.save(record)
            if (saved) {
                undoStack.addLast(record)
                redoStack.clear()
                _state.value = _state.value.copy(
                    annotations = _state.value.annotations + record,
                    canUndo = true,
                    canRedo = false,
                    saving = false,
                )
            } else {
                _state.value = _state.value.copy(saving = false)
            }
        }
    }

    fun undo() {
        val record = undoStack.removeLastOrNull() ?: return
        viewModelScope.launch {
            annotationStore.delete(record.id)
            redoStack.addLast(record)
            _state.value = _state.value.copy(
                annotations = _state.value.annotations.filterNot { it.id == record.id },
                canUndo = undoStack.isNotEmpty(),
                canRedo = true,
            )
        }
    }

    fun redo() {
        val record = redoStack.removeLastOrNull() ?: return
        viewModelScope.launch {
            val saved = annotationStore.save(record)
            if (saved) {
                undoStack.addLast(record)
                _state.value = _state.value.copy(
                    annotations = _state.value.annotations + record,
                    canUndo = true,
                    canRedo = redoStack.isNotEmpty(),
                )
            } else {
                redoStack.addLast(record)
            }
        }
    }

    override fun onCleared() {
        val active = renderer
        renderer = null
        if (active != null) {
            Thread { active.close() }.start()
        }
        super.onCleared()
    }

    companion object {
        fun factory(documentId: String) = viewModelFactory {
            initializer {
                val app = this[ViewModelProvider.AndroidViewModelFactory.APPLICATION_KEY] as Application
                ReaderViewModel(app, documentId)
            }
        }
    }
}
