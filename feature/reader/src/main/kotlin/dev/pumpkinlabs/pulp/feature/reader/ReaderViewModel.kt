package dev.pumpkinlabs.pulp.feature.reader

import android.app.Application
import android.os.SystemClock
import android.graphics.Bitmap
import android.util.Log
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import dev.pumpkinlabs.pulp.core.common.model.AnnotationType
import dev.pumpkinlabs.pulp.core.common.model.DocumentSummary
import dev.pumpkinlabs.pulp.core.common.model.OutlineNode
import dev.pumpkinlabs.pulp.core.common.model.PageSizePt
import dev.pumpkinlabs.pulp.core.common.model.PdfSearchHit
import dev.pumpkinlabs.pulp.core.common.model.TextSelection
import dev.pumpkinlabs.pulp.core.data.AnnotationStore
import dev.pumpkinlabs.pulp.core.data.AppLanguage
import dev.pumpkinlabs.pulp.core.data.OpenOutcome
import dev.pumpkinlabs.pulp.core.data.PageFilterName
import dev.pumpkinlabs.pulp.core.data.PulpGraph
import dev.pumpkinlabs.pulp.core.data.ReaderThemeName
import dev.pumpkinlabs.pulp.core.pdf.engine.PdfSession
import dev.pumpkinlabs.pulp.core.rust.AnnotationRecord
import dev.pumpkinlabs.pulp.core.rust.AnnotationStyleRecord
import dev.pumpkinlabs.pulp.core.rust.PageRectRecord
import dev.pumpkinlabs.pulp.core.rust.PulpCore
import dev.pumpkinlabs.pulp.core.rust.StrokePointRecord
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import kotlin.math.max
import kotlin.math.min
import kotlin.random.Random

enum class ReaderError { NOT_FOUND, CORRUPT, TOO_LARGE, OPEN_FAILED, STORAGE }

/** Overlay panels available inside the reader (contents, thumbnails, bookmarks). */
enum class ReaderPanel { NONE, OUTLINE, THUMBS, BOOKMARKS }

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
    val tool: AnnotationTool = AnnotationTool.SELECT,
    val penStyle: PenStyle = PenStyle.BALLPOINT,
    val shapeKind: ShapeKind = ShapeKind.RECTANGLE,
    val selectedId: String? = null,
    val penColorArgb: Long = 0xFFE0661B,
    val penWidthPt: Float = 3f,
    val canUndo: Boolean = false,
    val canRedo: Boolean = false,
    val error: ReaderError? = null,
    val passwordRequired: Boolean = false,
    val passwordWrong: Boolean = false,
    val language: AppLanguage = AppLanguage.FA,
    val saving: Boolean = false,
    val panel: ReaderPanel = ReaderPanel.NONE,
    val outline: List<OutlineNode> = emptyList(),
    val outlineLoading: Boolean = false,
    val outlineLoaded: Boolean = false,
    val pageJumpOpen: Boolean = false,
    val keepAwake: Boolean = false,
    val dimLevel: Float = 0f,
    val orientationLocked: Boolean = false,
    val rotationSteps: Int = 0,
    val sizeRevision: Int = 0,
    val searchOpen: Boolean = false,
    val searchQuery: String = "",
    val searchResults: List<PdfSearchHit> = emptyList(),
    val searchBusy: Boolean = false,
    val searchHighlight: PdfSearchHit? = null,
    val textSelection: TextSelection? = null,
    val linkUri: String? = null,
) {
    /** Any tool other than SELECT captures gestures on the page (pages do not swipe). */
    val annotationActive: Boolean get() = tool != AnnotationTool.SELECT
    val selectedAnnotation: AnnotationRecord? get() = annotations.firstOrNull { it.id == selectedId }
}

/**
 * One undoable edit: the full set of affected records before and after the change. Add, delete,
 * move/restyle and erase all reduce to this pair, so undo/redo is a single code path.
 */
private data class AnnotationEdit(val before: List<AnnotationRecord>, val after: List<AnnotationRecord>)

class ReaderViewModel(
    application: Application,
    private val documentId: String,
    private val initialPageOverride: Int? = null,
) : ViewModel() {
    private val graph = PulpGraph.get(application)
    private val store = graph.store
    private val annotationStore = graph.annotationStore

    private val _state = MutableStateFlow(ReaderUiState())
    val state: StateFlow<ReaderUiState> = _state.asStateFlow()

    private var renderer: PageRenderer? = null
    @Volatile
    private var openStartedAt = 0L
    @Volatile
    private var firstPageLogged = false
    private var progressJob: Job? = null
    private var searchJob: Job? = null
    private val undoStack = ArrayDeque<AnnotationEdit>()
    private val redoStack = ArrayDeque<AnnotationEdit>()
    private var session: PdfSession? = null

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
        openStartedAt = SystemClock.uptimeMillis()
        firstPageLogged = false
        _state.value = _state.value.copy(loading = true, error = null)
        val docStart = SystemClock.uptimeMillis()
        val document = store.getDocument(documentId)
        val docQueryMs = SystemClock.uptimeMillis() - docStart
        if (document == null) {
            _state.value = _state.value.copy(loading = false, error = ReaderError.NOT_FOUND)
            return
        }
        val prefetched = if (password == null) graph.prefetcher.take(documentId) else null
        coroutineScope {
            // The annotation query overlaps the native PDF open instead of running after it.
            val annotations = async(Dispatchers.IO) {
                runCatching { annotationStore.loadForDocument(documentId) }.getOrNull()
            }
            val openStart = SystemClock.uptimeMillis()
            val outcome = if (prefetched != null) prefetched.await() else store.openSession(document, password)
            val sessionMs = SystemClock.uptimeMillis() - openStart
            when (outcome) {
                is OpenOutcome.Opened -> attachSession(document, outcome.session, annotations, docQueryMs, sessionMs, prefetched != null)
                is OpenOutcome.PasswordRequired -> {
                    annotations.cancel()
                    _state.value = _state.value.copy(
                        loading = false,
                        document = document,
                        passwordRequired = true,
                        passwordWrong = outcome.wrongAttempt,
                    )
                }
                is OpenOutcome.Failed -> {
                    annotations.cancel()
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
    }

    private suspend fun attachSession(
        document: DocumentSummary,
        pdfSession: PdfSession,
        annotations: Deferred<AnnotationStore.LoadResult?>,
        docQueryMs: Long,
        sessionMs: Long,
        prefetched: Boolean,
    ) {
        val pageCount = pdfSession.pageCount
        if (pageCount <= 0) {
            annotations.cancel()
            runCatching { pdfSession.close() }
            _state.value = _state.value.copy(loading = false, document = document, error = ReaderError.CORRUPT)
            return
        }
        if (document.isEncrypted) {
            runCatching { store.updateAfterUnlock(document.id, pdfSession) }
        }
        renderer?.close()
        session = pdfSession
        // Page dimensions arrive with the first render (one native page open instead of two); until
        // then the sheet uses the document's last known size or a standard portrait page.
        val initialPage = (initialPageOverride ?: document.lastPage).coerceIn(0, pageCount - 1)
        val initialSize = _state.value.pageSize.takeIf { _state.value.document?.id == document.id } ?: PageSizePt(595f, 842f)
        renderer = PageRenderer(pdfSession)
        val awaitStart = SystemClock.uptimeMillis()
        val loaded = runCatching { annotations.await() }.getOrNull()
        val annotationsMs = SystemClock.uptimeMillis() - awaitStart
        undoStack.clear()
        redoStack.clear()
        _state.value = _state.value.copy(
            loading = false,
            document = document,
            pageCount = pageCount,
            pageSize = initialSize,
            currentPage = initialPage,
            annotations = loaded?.annotations ?: emptyList(),
            corruptAnnotations = loaded?.corruptCount ?: 0,
            passwordRequired = false,
            passwordWrong = false,
            error = null,
            canUndo = false,
            canRedo = false,
            selectedId = null,
            outline = emptyList(),
            outlineLoaded = false,
            outlineLoading = false,
            panel = ReaderPanel.NONE,
            pageJumpOpen = false,
            rotationSteps = 0,
            sizeRevision = _state.value.sizeRevision + 1,
        )
        Log.i(
            "PulpOpen",
            "open_breakdown doc_query_ms=$docQueryMs session_ms=$sessionMs annotations_wait_ms=$annotationsMs prefetched=$prefetched",
        )
        store.touchOpened(documentId)
        persistProgress(initialPage)
    }

    fun cachedPageSize(page: Int): PageSizePt? = renderer?.cachedSize(page)

    /** Page size learned from a render; falls back to the current page size until rendered. */
    suspend fun pageSizeFor(page: Int): PageSizePt = renderer?.cachedSize(page) ?: _state.value.pageSize

    suspend fun renderPage(pageIndex: Int, widthPx: Int): Bitmap? {
        val started = openStartedAt
        val renderStart = SystemClock.uptimeMillis()
        val hadSize = renderer?.cachedSize(pageIndex) != null
        val bitmap = renderer?.render(pageIndex, widthPx)
        val learned = if (!hadSize) renderer?.cachedSize(pageIndex) else null
        if (learned != null) {
            val cur = _state.value
            _state.value = cur.copy(
                pageSize = if (cur.currentPage == pageIndex) learned else cur.pageSize,
                sizeRevision = cur.sizeRevision + 1,
            )
        }
        if (bitmap != null && !firstPageLogged && started > 0L) {
            firstPageLogged = true
            val now = SystemClock.uptimeMillis()
            Log.i("PulpOpen", "open_to_first_page_ms=${now - started}")
            val tapAt = lastOpenRequestAt
            if (tapAt > 0L) Log.i("PulpOpen", "open_tap_to_first_page_ms=${now - tapAt}")
            Log.i(
                "PulpOpen",
                "open_breakdown render_start_ms=${renderStart - started} render_ms=${now - renderStart} width_px=$widthPx",
            )
        }
        return bitmap
    }

    fun cachedPage(pageIndex: Int, widthPx: Int): Bitmap? = renderer?.cached(pageIndex, widthPx)

    /** Renders a small page preview for the thumbnail panel (cached by width bucket). */
    suspend fun renderThumbnail(pageIndex: Int, widthPx: Int): Bitmap? = renderer?.render(pageIndex, widthPx)

    /** Zoom transform remembered for this document across reader visits (process memory). */
    fun savedZoom(): ZoomState = zoomMemory[documentId] ?: ZoomState()

    fun rememberZoom(zoom: ZoomState) {
        zoomMemory[documentId] = zoom
    }

    fun openPanel(panel: ReaderPanel) {
        _state.value = _state.value.copy(panel = panel, pageJumpOpen = false)
        if (panel == ReaderPanel.OUTLINE && !_state.value.outlineLoaded && !_state.value.outlineLoading) {
            loadOutline()
        }
    }

    fun closePanel() {
        _state.value = _state.value.copy(panel = ReaderPanel.NONE)
    }

    private fun loadOutline() {
        _state.value = _state.value.copy(outlineLoading = true)
        viewModelScope.launch {
            val active = session
            val nodes = withContext(Dispatchers.IO) {
                if (active == null) emptyList() else runCatching { active.outline() }.getOrDefault(emptyList())
            }
            _state.value = _state.value.copy(outline = nodes, outlineLoading = false, outlineLoaded = true)
        }
    }

    fun openPageJump() {
        _state.value = _state.value.copy(pageJumpOpen = true, panel = ReaderPanel.NONE)
    }

    /** Opens the in-document text search panel. */
    fun openSearch() {
        _state.value = _state.value.copy(searchOpen = true, panel = ReaderPanel.NONE, pageJumpOpen = false)
    }

    /** Closes the in-document text search panel and cancels any running scan. */
    fun closeSearch() {
        searchJob?.cancel()
        _state.value = _state.value.copy(searchOpen = false, searchBusy = false)
    }

    /** Searches the document text in Rust-parsed PDFium text pages within a time budget. */
    fun setSearchQuery(query: String) {
        _state.value = _state.value.copy(searchQuery = query)
        searchJob?.cancel()
        val trimmed = query.trim()
        if (trimmed.length < 2) {
            _state.value = _state.value.copy(searchResults = emptyList(), searchBusy = false)
            return
        }
        _state.value = _state.value.copy(searchBusy = true)
        searchJob = viewModelScope.launch {
            delay(200)
            val active = session ?: return@launch
            val started = SystemClock.uptimeMillis()
            val results = ArrayList<PdfSearchHit>()
            val pages = _state.value.pageCount
            var scanned = 0
            for (page in 0 until pages) {
                if (SystemClock.uptimeMillis() - started > SEARCH_BUDGET_MS) break
                scanned++
                val hits = runCatching { active.searchPage(page, trimmed, 20) }.getOrDefault(emptyList())
                results.addAll(hits)
                if (results.size >= MAX_SEARCH_RESULTS) break
            }
            if (_state.value.searchQuery.trim() != trimmed) return@launch
            val elapsed = (SystemClock.uptimeMillis() - started).toInt()
            Log.i(
                "PulpSearch",
                "doc_search query_len=${trimmed.length} hits=${results.size} pages_scanned=$scanned total_pages=$pages search_ms=$elapsed",
            )
            _state.value = _state.value.copy(searchResults = results, searchBusy = false)
        }
    }

    /** Selects the word under a long-press point in page coordinates. */
    fun selectTextAt(page: Int, xPt: Float, yPt: Float) {
        val active = session ?: return
        viewModelScope.launch {
            val charIndex = runCatching { active.charIndexAt(page, xPt, yPt, 14f) }.getOrNull()
            if (charIndex == null) {
                _state.value = _state.value.copy(textSelection = null)
                return@launch
            }
            val text = runCatching { active.extractText(page) }.getOrDefault("")
            var start = charIndex.coerceAtLeast(0)
            var end = start
            if (text.isNotEmpty()) {
                start = start.coerceIn(0, text.length - 1)
                end = start
                while (start > 0 && !text[start - 1].isWhitespace()) start--
                while (end + 1 < text.length && !text[end + 1].isWhitespace()) end++
            }
            val selection = runCatching { active.textSelection(page, start, end) }.getOrNull()
            _state.value = _state.value.copy(textSelection = selection)
        }
    }

    /** Clears the current text selection. */
    fun clearTextSelection() {
        _state.value = _state.value.copy(textSelection = null)
    }

    /** Dismisses the external-link dialog. */
    fun closeLinkDialog() {
        _state.value = _state.value.copy(linkUri = null)
    }

    /**
     * Handles a tap on the page in page points: follows internal links, shows external links in a
     * confirmation dialog (never opens the network) and otherwise clears a text selection.
     */
    fun handlePageTap(page: Int, xPt: Float, yPt: Float) {
        val active = session ?: return
        viewModelScope.launch {
            val links = runCatching { active.links(page) }.getOrDefault(emptyList())
            val hit = links.firstOrNull { link ->
                xPt >= link.left && xPt <= link.right && yPt >= link.top && yPt <= link.bottom
            }
            val destination = hit?.destinationPage
            val uri = hit?.uri
            when {
                destination != null -> {
                    _state.value = _state.value.copy(textSelection = null, linkUri = null)
                    jumpToPage(destination)
                }
                !uri.isNullOrBlank() -> {
                    _state.value = _state.value.copy(linkUri = uri)
                }
                else -> {
                    if (_state.value.textSelection != null) {
                        _state.value = _state.value.copy(textSelection = null)
                    }
                }
            }
        }
    }

    /** Jumps to a search result page, closes the panel and highlights the hit bounds. */
    fun selectSearchResult(index: Int) {
        val hit = _state.value.searchResults.getOrNull(index) ?: return
        searchJob?.cancel()
        _state.value = _state.value.copy(searchOpen = false, searchBusy = false, searchHighlight = hit)
        jumpToPage(hit.pageIndex)
    }

    fun closePageJump() {
        _state.value = _state.value.copy(pageJumpOpen = false)
    }

    /** Jumps to a page from the contents, thumbnails, bookmarks or page-jump input. */
    fun jumpToPage(page: Int) {
        val count = _state.value.pageCount
        if (count <= 0) return
        val target = page.coerceIn(0, count - 1)
        _state.value = _state.value.copy(panel = ReaderPanel.NONE, pageJumpOpen = false)
        setPage(target)
    }

    fun toggleKeepAwake() {
        _state.value = _state.value.copy(keepAwake = !_state.value.keepAwake)
    }

    /** Toggles the in-reader dimming overlay (independent of system brightness). */
    fun toggleDim() {
        _state.value = _state.value.copy(dimLevel = if (_state.value.dimLevel > 0f) 0f else 0.32f)
    }

    fun toggleOrientationLock() {
        _state.value = _state.value.copy(orientationLocked = !_state.value.orientationLocked)
    }

    /** Rotates the displayed page by 90 degrees (0 → 90 → 180 → 270 → 0). */
    fun rotatePage() {
        _state.value = _state.value.copy(rotationSteps = (_state.value.rotationSteps + 1) % 4)
    }

    /** Copies the document into the share cache and returns it (original stays untouched). */
    suspend fun shareCopy(): File? = withContext(Dispatchers.IO) {
        val document = _state.value.document ?: return@withContext null
        val source = store.resolveSource(document)
        val dir = File(graph.appContext.cacheDir, "share").apply { mkdirs() }
        val safeName = (document.title.ifBlank { "document" }).replace(Regex("[\\/:*?\"<>|\\p{Cntrl}]"), "_").take(60)
        val target = File(dir, "$safeName.pdf")
        runCatching {
            when (source) {
                is dev.pumpkinlabs.pulp.core.pdf.engine.PdfSource.LocalFile -> source.file.inputStream().use { input ->
                    target.outputStream().use { out -> input.copyTo(out) }
                }
                is dev.pumpkinlabs.pulp.core.pdf.engine.PdfSource.ContentUri -> {
                    val input = graph.appContext.contentResolver.openInputStream(android.net.Uri.parse(source.uri))
                        ?: return@runCatching
                    input.use { stream -> target.outputStream().use { out -> stream.copyTo(out) } }
                }
                is dev.pumpkinlabs.pulp.core.pdf.engine.PdfSource.Bytes -> target.writeBytes(source.bytes)
            }
        }.getOrNull()
        target.takeIf { it.exists() && it.length() > 0 }
    }

    fun unlock(password: String) {
        viewModelScope.launch { openDocument(password) }
    }

    fun retry() {
        viewModelScope.launch { openDocument(null) }
    }

    fun setPage(pageIndex: Int) {
        val current = _state.value
        if (pageIndex == current.currentPage || pageIndex !in 0 until current.pageCount) return
        val cached = renderer?.cachedSize(pageIndex)
        _state.value = current.copy(currentPage = pageIndex, pageSize = cached ?: current.pageSize)
        persistProgress(pageIndex)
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

    fun setTool(tool: AnnotationTool) {
        _state.value = _state.value.copy(
            tool = tool,
            selectedId = if (tool == AnnotationTool.SELECT) _state.value.selectedId else null,
        )
    }

    fun setPenMode(enabled: Boolean) {
        setTool(if (enabled) AnnotationTool.PEN else AnnotationTool.SELECT)
    }

    fun setPenStyle(style: PenStyle) {
        _state.value = _state.value.copy(penStyle = style)
    }

    fun setShapeKind(kind: ShapeKind) {
        _state.value = _state.value.copy(shapeKind = kind)
    }

    fun setPenColor(argb: Long) {
        _state.value = _state.value.copy(penColorArgb = argb)
    }

    fun setPenWidth(widthPt: Float) {
        _state.value = _state.value.copy(penWidthPt = widthPt.coerceIn(0.5f, 24f))
    }

    fun select(id: String?) {
        if (_state.value.selectedId != id) {
            _state.value = _state.value.copy(selectedId = id)
        }
    }

    private fun nextZ(pageIndex: Int): Int =
        (_state.value.annotations.filter { it.pageIndex == pageIndex }.maxOfOrNull { it.zIndex } ?: 0) + 1

    private fun baseStyle(colorArgb: Long, widthPt: Float, alpha: Float, brushOrdinal: Int, textureOrdinal: Int, smoothing: Float, pressure: Boolean, taper: Boolean, fontSizePt: Float = 12f, fill: Long? = null, seed: Long = 0L) =
        AnnotationStyleRecord(
            colorArgb = colorArgb,
            alpha = alpha,
            widthPt = widthPt,
            brushOrdinal = brushOrdinal,
            textureOrdinal = textureOrdinal,
            smoothing = smoothing,
            pressureEnabled = pressure,
            taper = taper,
            fontSizePt = fontSizePt,
            fillColorArgb = fill,
            seed = seed,
        )

    /** Saves a finished freehand stroke (pen or highlighter) through the Rust codec. */
    fun addStroke(pageIndex: Int, points: List<StrokePointRecord>) {
        if (points.size < 2) return
        val current = _state.value
        val now = System.currentTimeMillis()
        val z = nextZ(pageIndex)
        val highlighter = current.tool == AnnotationTool.HIGHLIGHTER
        val pen = current.penStyle
        val style = if (highlighter) {
            baseStyle(
                colorArgb = current.penColorArgb,
                widthPt = current.penWidthPt * HighlighterProfile.WIDTH_FACTOR,
                alpha = HighlighterProfile.ALPHA,
                brushOrdinal = dev.pumpkinlabs.pulp.core.common.model.BrushKind.HIGHLIGHTER.ordinal,
                textureOrdinal = 0,
                smoothing = 0.5f,
                pressure = false,
                taper = false,
            )
        } else {
            baseStyle(
                colorArgb = current.penColorArgb,
                widthPt = current.penWidthPt * pen.widthFactor,
                alpha = pen.alpha,
                brushOrdinal = pen.brush.ordinal,
                textureOrdinal = pen.texture.ordinal,
                smoothing = pen.smoothing,
                pressure = pen.pressure,
                taper = pen.taper,
                seed = if (pen.texture != dev.pumpkinlabs.pulp.core.common.model.BrushTexture.SMOOTH) Random.nextLong() else 0L,
            )
        }
        viewModelScope.launch {
            val size = pageSizeFor(pageIndex)
            val record = AnnotationRecord(
                id = UUID.randomUUID().toString(),
                documentId = documentId,
                pageIndex = pageIndex,
                typeOrdinal = if (highlighter) AnnotationType.HIGHLIGHT_FREEFORM.ordinal else AnnotationType.INK.ordinal,
                style = style,
                points = points,
                rects = emptyList(),
                text = "",
                imageBytes = null,
                imageMime = "image/png",
                rotationDeg = 0f,
                zIndex = z,
                groupId = null,
                locked = false,
                pageWidthPt = size.width,
                pageHeightPt = size.height,
                createdAt = now,
                updatedAt = now,
            )
            performEdit(AnnotationEdit(before = emptyList(), after = listOf(record)))
        }
    }

    /** Saves a shape drawn by dragging from [start] to [end] (page points). */
    fun addShape(pageIndex: Int, start: StrokePointRecord, end: StrokePointRecord) {
        val current = _state.value
        val kind = current.shapeKind.type
        val now = System.currentTimeMillis()
        val z = nextZ(pageIndex)
        val box = AnnotationGeometry.isBoxShape(kind)
        val rects = if (box) {
            listOf(
                PageRectRecord(
                    left = min(start.x, end.x),
                    top = min(start.y, end.y),
                    right = max(start.x, end.x),
                    bottom = max(start.y, end.y),
                ),
            )
        } else {
            emptyList()
        }
        val points = if (box) emptyList() else listOf(start, end)
        viewModelScope.launch {
            val size = pageSizeFor(pageIndex)
            val record = AnnotationRecord(
                id = UUID.randomUUID().toString(),
                documentId = documentId,
                pageIndex = pageIndex,
                typeOrdinal = kind.ordinal,
                style = baseStyle(
                    colorArgb = current.penColorArgb,
                    widthPt = current.penWidthPt,
                    alpha = 1f,
                    brushOrdinal = dev.pumpkinlabs.pulp.core.common.model.BrushKind.SHAPE.ordinal,
                    textureOrdinal = 0,
                    smoothing = 0f,
                    pressure = false,
                    taper = false,
                ),
                points = points,
                rects = rects,
                text = "",
                imageBytes = null,
                imageMime = "image/png",
                rotationDeg = 0f,
                zIndex = z,
                groupId = null,
                locked = false,
                pageWidthPt = size.width,
                pageHeightPt = size.height,
                createdAt = now,
                updatedAt = now,
            )
            performEdit(AnnotationEdit(before = emptyList(), after = listOf(record)))
        }
    }

    /** Saves a sticky note placed at (x, y) in page points. */
    fun addNote(pageIndex: Int, x: Float, y: Float, text: String) {
        val trimmed = text.trim()
        if (trimmed.isEmpty()) return
        val current = _state.value
        val now = System.currentTimeMillis()
        val z = nextZ(pageIndex)
        viewModelScope.launch {
            val size = pageSizeFor(pageIndex)
            val width = min(170f, (size.width - x).coerceAtLeast(60f))
            val height = min(90f, (size.height - y).coerceAtLeast(40f))
            val record = AnnotationRecord(
                id = UUID.randomUUID().toString(),
                documentId = documentId,
                pageIndex = pageIndex,
                typeOrdinal = AnnotationType.STICKY_NOTE.ordinal,
                style = baseStyle(
                    colorArgb = current.penColorArgb,
                    widthPt = 1.4f,
                    alpha = 1f,
                    brushOrdinal = dev.pumpkinlabs.pulp.core.common.model.BrushKind.TEXT.ordinal,
                    textureOrdinal = 0,
                    smoothing = 0f,
                    pressure = false,
                    taper = false,
                    fontSizePt = 11f,
                    fill = 0x33F2A541L,
                ),
                points = emptyList(),
                rects = listOf(PageRectRecord(x, y, x + width, y + height)),
                text = trimmed.take(2000),
                imageBytes = null,
                imageMime = "image/png",
                rotationDeg = 0f,
                zIndex = z,
                groupId = null,
                locked = false,
                pageWidthPt = size.width,
                pageHeightPt = size.height,
                createdAt = now,
                updatedAt = now,
            )
            performEdit(AnnotationEdit(before = emptyList(), after = listOf(record)))
        }
    }

    /** Replaces the text of an existing note. */
    fun updateNoteText(id: String, text: String) {
        val trimmed = text.trim()
        if (trimmed.isEmpty()) return
        val before = _state.value.annotations.firstOrNull { it.id == id } ?: return
        val after = before.copy(text = trimmed.take(2000), updatedAt = System.currentTimeMillis())
        viewModelScope.launch { performEdit(AnnotationEdit(before = listOf(before), after = listOf(after))) }
    }

    /** Moves an annotation by (dx, dy) page points using the Rust geometry helper. */
    fun moveAnnotation(id: String, dx: Float, dy: Float) {
        if (dx == 0f && dy == 0f) return
        val before = _state.value.annotations.firstOrNull { it.id == id } ?: return
        val after = runCatching { PulpCore.translate(before, dx, dy) }.getOrNull() ?: return
        viewModelScope.launch { performEdit(AnnotationEdit(before = listOf(before), after = listOf(after))) }
    }

    /** Changes colour and/or width of an annotation. */
    fun restyleAnnotation(id: String, colorArgb: Long? = null, widthPt: Float? = null) {
        val before = _state.value.annotations.firstOrNull { it.id == id } ?: return
        val style = before.style.copy(
            colorArgb = colorArgb ?: before.style.colorArgb,
            widthPt = widthPt?.coerceIn(0.5f, 32f) ?: before.style.widthPt,
        )
        val after = before.copy(style = style, updatedAt = System.currentTimeMillis())
        viewModelScope.launch { performEdit(AnnotationEdit(before = listOf(before), after = listOf(after))) }
    }

    fun deleteAnnotation(id: String) {
        val before = _state.value.annotations.firstOrNull { it.id == id } ?: return
        viewModelScope.launch { performEdit(AnnotationEdit(before = listOf(before), after = emptyList())) }
    }

    /** Erases everything under the sampled eraser path on a page (stroke splitting in Rust). */
    fun eraseAlong(pageIndex: Int, path: List<StrokePointRecord>, radiusPt: Float) {
        if (path.isEmpty()) return
        val current = _state.value
        val targets = current.annotations.filter { it.pageIndex == pageIndex }
        if (targets.isEmpty()) return
        val radius = radiusPt.coerceIn(2f, 80f)
        viewModelScope.launch {
            val before = ArrayList<AnnotationRecord>()
            val after = ArrayList<AnnotationRecord>()
            for (annotation in targets) {
                var pieces = listOf(annotation)
                for (point in path) {
                    val next = ArrayList<AnnotationRecord>()
                    for (piece in pieces) {
                        val result = runCatching { PulpCore.erase(piece, point.x, point.y, radius) }.getOrDefault(listOf(piece))
                        next.addAll(result)
                    }
                    pieces = next
                    if (pieces.isEmpty()) break
                }
                val unchanged = pieces.size == 1 && pieces[0].id == annotation.id
                if (!unchanged) {
                    before.add(annotation)
                    after.addAll(pieces)
                }
            }
            if (before.isNotEmpty()) {
                performEdit(AnnotationEdit(before = before, after = after))
            }
        }
    }

    private suspend fun performEdit(edit: AnnotationEdit) {
        if (!applyEdit(edit, forward = true)) return
        undoStack.addLast(edit)
        while (undoStack.size > MAX_HISTORY) undoStack.removeFirst()
        redoStack.clear()
        _state.value = _state.value.copy(canUndo = undoStack.isNotEmpty(), canRedo = false)
    }

    private suspend fun applyEdit(edit: AnnotationEdit, forward: Boolean): Boolean {
        val remove = if (forward) edit.before else edit.after
        val add = if (forward) edit.after else edit.before
        val addIds = add.map { it.id }.toSet()
        val removeIds = remove.map { it.id }.toSet() - addIds
        _state.value = _state.value.copy(saving = true)
        var ok = true
        for (id in removeIds) {
            runCatching { annotationStore.delete(id) }.onFailure { ok = false }
        }
        for (record in add) {
            val saved = runCatching { annotationStore.save(record) }.getOrDefault(false)
            if (!saved) ok = false
        }
        if (!ok) {
            _state.value = _state.value.copy(saving = false)
            return false
        }
        val current = _state.value.annotations
        val merged = current.filterNot { it.id in removeIds || it.id in addIds } + add
        val sorted = merged.sortedWith(compareBy({ it.pageIndex }, { it.zIndex }, { it.createdAt }))
        val selected = _state.value.selectedId?.takeIf { id -> sorted.any { it.id == id } }
        _state.value = _state.value.copy(annotations = sorted, selectedId = selected, saving = false)
        return true
    }

    fun undo() {
        val edit = undoStack.removeLastOrNull() ?: return
        viewModelScope.launch {
            if (applyEdit(edit, forward = false)) {
                redoStack.addLast(edit)
            } else {
                undoStack.addLast(edit)
            }
            _state.value = _state.value.copy(canUndo = undoStack.isNotEmpty(), canRedo = redoStack.isNotEmpty())
        }
    }

    fun redo() {
        val edit = redoStack.removeLastOrNull() ?: return
        viewModelScope.launch {
            if (applyEdit(edit, forward = true)) {
                undoStack.addLast(edit)
            } else {
                redoStack.addLast(edit)
            }
            _state.value = _state.value.copy(canUndo = undoStack.isNotEmpty(), canRedo = redoStack.isNotEmpty())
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
        private const val MAX_HISTORY = 80
        private val zoomMemory = ConcurrentHashMap<String, ZoomState>()

        private const val SEARCH_BUDGET_MS = 2_500L
        private const val MAX_SEARCH_RESULTS = 200

        /** Uptime of the library tap that opened this reader (for tap-to-first-page evidence). */
        @Volatile
        private var lastOpenRequestAt = 0L

        fun markOpenRequested() {
            lastOpenRequestAt = SystemClock.uptimeMillis()
        }

        fun factory(documentId: String, initialPage: Int? = null) = viewModelFactory {
            initializer {
                val app = this[ViewModelProvider.AndroidViewModelFactory.APPLICATION_KEY] as Application
                ReaderViewModel(app, documentId, initialPage)
            }
        }
    }
}
