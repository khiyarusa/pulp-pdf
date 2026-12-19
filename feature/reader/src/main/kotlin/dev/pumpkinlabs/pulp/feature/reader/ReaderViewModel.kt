package dev.pumpkinlabs.pulp.feature.reader

import android.app.Application
import android.graphics.BitmapFactory
import android.net.Uri
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import androidx.compose.runtime.Immutable
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import dev.pumpkinlabs.pulp.core.common.annotation.AnnotationDocument
import dev.pumpkinlabs.pulp.core.common.annotation.ColorPalette
import dev.pumpkinlabs.pulp.core.common.annotation.AnnotationDraft
import dev.pumpkinlabs.pulp.core.common.annotation.AnnotationGeometry
import dev.pumpkinlabs.pulp.core.common.annotation.AnnotationMutation
import dev.pumpkinlabs.pulp.core.common.model.Annotation
import dev.pumpkinlabs.pulp.core.common.model.AnnotationMode
import dev.pumpkinlabs.pulp.core.common.model.AnnotationPresets
import dev.pumpkinlabs.pulp.core.common.model.AnnotationStyle
import dev.pumpkinlabs.pulp.core.common.model.AnnotationSummary
import dev.pumpkinlabs.pulp.core.common.model.AnnotationType
import dev.pumpkinlabs.pulp.core.common.model.AppPreferences
import dev.pumpkinlabs.pulp.core.common.model.Bookmark
import dev.pumpkinlabs.pulp.core.common.model.BookmarkKind
import dev.pumpkinlabs.pulp.core.common.model.BrushKind
import dev.pumpkinlabs.pulp.core.common.model.DocumentSummary
import dev.pumpkinlabs.pulp.core.common.model.Flashcard
import dev.pumpkinlabs.pulp.core.common.model.OcrPageText
import dev.pumpkinlabs.pulp.core.common.model.OpenErrorKind
import dev.pumpkinlabs.pulp.core.common.model.OutlineNode
import dev.pumpkinlabs.pulp.core.common.model.PageBox
import dev.pumpkinlabs.pulp.core.common.model.PageSizePt
import dev.pumpkinlabs.pulp.core.common.model.PdfLinkInfo
import dev.pumpkinlabs.pulp.core.common.model.PdfSearchHit
import dev.pumpkinlabs.pulp.core.common.model.ReaderPreferences
import dev.pumpkinlabs.pulp.core.common.model.StudyNote
import dev.pumpkinlabs.pulp.core.common.model.TextSelection
import dev.pumpkinlabs.pulp.core.common.model.Tool
import dev.pumpkinlabs.pulp.core.data.PulpGraph
import dev.pumpkinlabs.pulp.core.pdf.editor.ExportOutcome
import dev.pumpkinlabs.pulp.core.pdf.editor.PdfEditException
import dev.pumpkinlabs.pulp.core.pdf.engine.PdfOpenException
import dev.pumpkinlabs.pulp.core.pdf.engine.PdfSession
import dev.pumpkinlabs.pulp.core.ui.components.PersistenceUiState
import dev.pumpkinlabs.pulp.feature.reader.view.AnnotationOverlayView
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.async
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.util.Locale
import java.util.UUID
import kotlin.math.hypot
import kotlin.math.roundToInt

enum class ReaderLoadState { LOADING, PASSWORD_REQUIRED, INVALID_PASSWORD, ERROR, READY }

@Immutable
data class SearchUiState(
    val query: String = "",
    val results: List<PdfSearchHit> = emptyList(),
    val searching: Boolean = false,
    val searched: Boolean = false,
    val progressPages: Int = 0,
    val totalPages: Int = 0,
)

sealed interface AnnotationDialogRequest {
    data class Sticky(val existing: Annotation?, val pageIndex: Int, val pageX: Float, val pageY: Float, val pageW: Float, val pageH: Float, val initialText: String) : AnnotationDialogRequest
    data class TextBox(val existing: Annotation?, val bounds: PageBox, val pageIndex: Int, val pageW: Float, val pageH: Float, val initialText: String) : AnnotationDialogRequest
    data class Stamp(val pageIndex: Int, val pageX: Float, val pageY: Float, val pageW: Float, val pageH: Float) : AnnotationDialogRequest
}

sealed interface ReaderEvent {
    data class Notify(val message: String) : ReaderEvent
    data class JumpToPage(val pageIndex: Int) : ReaderEvent
    data class ConfirmExternalLink(val uri: String) : ReaderEvent
    data class ExportFinished(val outcome: ExportOutcome) : ReaderEvent
    data class ExportFailed(val message: String) : ReaderEvent
}

@Immutable
data class ReaderUiState(
    val loadState: ReaderLoadState = ReaderLoadState.LOADING,
    val document: DocumentSummary? = null,
    val pageCount: Int = 0,
    val errorMessage: String? = null,
    val saveState: PersistenceUiState = PersistenceUiState.IDLE,
    val saveError: String? = null,
    val recoveredDraft: Boolean = false,
    val corruptAnnotationIds: List<String> = emptyList(),
    val currentPage: Int = 0,
    val currentFraction: Float = 0f,
    val progress: Float = 0f,
    val mode: AnnotationMode = AnnotationMode.READING,
    val activeTool: Tool? = null,
    val activeStyle: AnnotationStyle = AnnotationPresets.defaultStyle(Tool.BALLPOINT),
    val textSelectEnabled: Boolean = false,
    val selectedIds: Set<String> = emptySet(),
    val clipboardCount: Int = 0,
    val canUndo: Boolean = false,
    val canRedo: Boolean = false,
    val polygonActive: Boolean = false,
    val outline: List<OutlineNode> = emptyList(),
    val bookmarks: List<Bookmark> = emptyList(),
    val notes: List<StudyNote> = emptyList(),
    val highlights: List<AnnotationSummary> = emptyList(),
    val flashcards: List<Flashcard> = emptyList(),
    val ocrPages: List<OcrPageText> = emptyList(),
    val textSelection: TextSelection? = null,
    val search: SearchUiState = SearchUiState(),
    val linksByPage: Map<Int, List<PdfLinkInfo>> = emptyMap(),
    val preferences: AppPreferences = AppPreferences(),
    val recentColors: List<Long> = emptyList(),
    val favoriteColors: List<Long> = AnnotationPresets.favoriteColors,
    val dialogRequest: AnnotationDialogRequest? = null,
    val exporting: Boolean = false,
    val ttsSpeaking: Boolean = false,
    val ttsRate: Float = 1f,
)

class ReaderViewModel(
    application: Application,
    private val documentId: String,
    private val initialPage: Int? = null,
) : AndroidViewModel(application), AnnotationOverlayView.Listener {

    private val graph = PulpGraph.get(application)
    private val _state = MutableStateFlow(ReaderUiState())
    val state: StateFlow<ReaderUiState> = _state.asStateFlow()
    private val _zoomPercent = MutableStateFlow(100)
    /** Isolated so pinch/double-tap zoom updates only the tiny zoom pill, never the whole reader. */
    val zoomPercent: StateFlow<Int> = _zoomPercent.asStateFlow()

    private val _events = Channel<ReaderEvent>(Channel.BUFFERED)
    val events: Flow<ReaderEvent> = _events.receiveAsFlow()

    private val _annotationsVersion = MutableStateFlow(0L)
    val annotationsVersion: StateFlow<Long> = _annotationsVersion.asStateFlow()

    private val _annotations = MutableStateFlow<List<Annotation>>(emptyList())
    val annotations: StateFlow<List<Annotation>> = _annotations.asStateFlow()

    private val _session = MutableStateFlow<PdfSession?>(null)
    val sessionFlow: StateFlow<PdfSession?> = _session.asStateFlow()

    private var session: PdfSession? = null
    private var sessionPassword: String? = null
    private var document: AnnotationDocument? = null
    private var pageSizes: List<PageSizePt> = emptyList()
    private var corruptIds: List<String> = emptyList()

    @Volatile
    private var latestSnapshot: List<Annotation> = emptyList()

    @Volatile
    private var activePreview: Annotation? = null

    @Volatile
    private var draftDirty: Boolean = false
    private var prefsInitialized = false
    private var toolStyles: Map<String, AnnotationStyle> = emptyMap()
    private var recentColors: List<Long> = emptyList()
    private var favoriteColors: List<Long> = AnnotationPresets.favoriteColors
    private var lastDrawingTool: Tool = Tool.BALLPOINT
    private var styleDirty = false
    private var stylePersistVersion = 0L
    private var clipboard: List<Annotation> = emptyList()
    private var stylePersistJob: Job? = null
    private var loadJob: Job? = null
    private var searchJob: Job? = null
    private var progressSaveJob: Job? = null
    private var zoomReportJob: Job? = null
    private var linksJob: Job? = null
    @Volatile private var latestPage: Int = 0
    @Volatile private var latestFraction: Float = 0f
    @Volatile private var latestProgress: Float = 0f
    private var pendingZoomPercent: Int = 100
    private val loadedLinkPages = HashSet<Int>()
    private val linkJobs = HashMap<Int, Job>()

    // Durable persistence queue (owned by a scope that is not cancelled with viewModelScope).
    private val persistenceScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val queueLock = Any()
    private val pendingQueue = ArrayDeque<AnnotationMutation>()
    private var inFlight = false
    private var needsResync = false
    private var consumerStopped = false
    private var mutationSeq = 0L
    private val queueSignal = Channel<Unit>(Channel.CONFLATED)
    private val persistenceMutex = Mutex()
    private val draftMutex = Mutex()

    // Study session
    private var studySessionId: String? = null
    private var studyStartedAt: Long = 0L
    private var pagesVisited = HashSet<Int>()

    // Text to speech
    private var tts: TextToSpeech? = null
    private var ttsReady = false
    private var ttsConfigured = false
    private var ttsInitializing = false
    private var pendingSpeech: String? = null

    init {
        startPersistenceConsumer()
        observeStudyData()
        observeSettings()
        startDraftLoop()
        startStudyLoop()
        // Text-to-speech is initialized lazily on first use so opening a PDF never pays the cost
        // of binding the TTS service (this was a measurable part of the open screen latency).
        loadDocument(null)
    }

    // ---------------------------------------------------------------------------------------
    // Loading
    // ---------------------------------------------------------------------------------------

    fun loadDocument(password: String?) {
        loadJob?.cancel()
        _zoomPercent.value = 100
        loadJob = viewModelScope.launch {
            _state.update { it.copy(loadState = ReaderLoadState.LOADING, errorMessage = null) }
            try {
                val doc = graph.documents.getDocument(documentId) ?: error("Document not found")
                // Publish title/cover metadata immediately so the loading screen can render the real
                // document identity while PDFium opens on the IO thread.
                _state.update { it.copy(document = doc) }
                // Start committed-annotation and crash-draft IO immediately so they overlap with the
                // native PDFium open rather than running serially after it.
                val loadedDeferred = async(Dispatchers.IO) { graph.annotationStore.loadAll(documentId) }
                val draftDeferred = async(Dispatchers.IO) {
                    try {
                        Result.success(graph.draftStore.load(documentId))
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: Throwable) {
                        Result.failure(e)
                    }
                }
                val opened = try {
                    graph.documents.openSession(documentId, password)
                } catch (e: Throwable) {
                    loadedDeferred.cancel()
                    draftDeferred.cancel()
                    throw e
                }
                try {
                    val sizes = opened.pageSizesPt
                    val loaded = loadedDeferred.await()
                    val draftAttempt = draftDeferred.await()
                    var draftNotice: String? = null
                    var recovered = false
                    var mergeMutation: AnnotationMutation? = null
                    var initial = loaded.annotations
                    val draftFailure = draftAttempt.exceptionOrNull()
                    if (draftFailure is dev.pumpkinlabs.pulp.core.common.annotation.DraftCodecException) {
                        runCatching { graph.draftStore.quarantineCorrupt(documentId) }
                        draftNotice = "A damaged crash-recovery draft was set aside; saved annotations were kept."
                    } else if (draftFailure != null) {
                        // Transient read failure: keep the draft on disk for a future attempt.
                        draftNotice = "The crash-recovery draft could not be read and was kept for the next open."
                    } else {
                        val draft = draftAttempt.getOrNull()
                        if (draft != null) {
                            try {
                                val draftAnnotations = draft.annotations
                                    .filter { it.id != PREVIEW_ID && it.documentId == documentId }
                                if (draftAnnotations.isNotEmpty()) {
                                    val mergedList = dev.pumpkinlabs.pulp.core.common.annotation.AnnotationRecovery.merge(
                                        databaseAnnotations = loaded.annotations,
                                        draftAnnotations = draftAnnotations,
                                        documentId = documentId,
                                        previewId = PREVIEW_ID,
                                    )
                                    val diff = graph.annotationStore.mergeRecovery(documentId, mergedList)
                                    if (diff.upserted.isNotEmpty()) {
                                        initial = mergedList
                                        mergeMutation = diff
                                        recovered = true
                                        draftDirty = true
                                    } else {
                                        // Draft matches committed state; it is stale and safe to clear.
                                        runCatching { graph.draftStore.delete(documentId) }
                                    }
                                } else {
                                    runCatching { graph.draftStore.delete(documentId) }
                                }
                            } catch (e: CancellationException) {
                                throw e
                            } catch (e: Exception) {
                                draftNotice = "The crash-recovery draft could not be read and was kept for the next open."
                            }
                        }
                    }
                    val newDoc = AnnotationDocument(initial)
                    val old = session
                    session = opened
                    _session.value = opened
                    sessionPassword = password
                    document = newDoc
                    pageSizes = sizes
                    corruptIds = loaded.corruptIds
                    val startPage = initialPage
                        ?.coerceIn(0, (opened.pageCount - 1).coerceAtLeast(0))
                        ?: doc.lastPage.coerceIn(0, (opened.pageCount - 1).coerceAtLeast(0))
                    val startFraction = if (initialPage != null) 0f else doc.lastPageFraction.coerceIn(0f, 1f)
                    val startProgress = if (initialPage != null) {
                        ((startPage + startFraction) / opened.pageCount.coerceAtLeast(1)).coerceIn(0f, 1f)
                    } else {
                        doc.readingProgress.coerceIn(0f, 1f)
                    }
                    latestPage = startPage
                    latestFraction = startFraction
                    latestProgress = startProgress
                    activePreview = null
                    draftDirty = recovered
                    publishSnapshot(initial, queue = false)
                    _state.update {
                        it.copy(
                            loadState = ReaderLoadState.READY,
                            document = doc,
                            pageCount = opened.pageCount,
                            currentPage = startPage,
                            currentFraction = startFraction,
                            progress = startProgress,
                            saveState = when {
                                recovered -> PersistenceUiState.RECOVERED
                                else -> PersistenceUiState.IDLE
                            },
                            saveError = null,
                            recoveredDraft = recovered,
                            corruptAnnotationIds = loaded.corruptIds,
                            mode = AnnotationMode.READING,
                            activeTool = null,
                            polygonActive = false,
                            textSelectEnabled = false,
                            selectedIds = emptySet(),
                            textSelection = null,
                            outline = emptyList(),
                            search = SearchUiState(),
                            linksByPage = emptyMap(),
                        )
                    }
                    // Close the previous native session off the main thread; PdfiumSession.close()
                    // waits for in-flight native calls instead of racing them.
                    if (old != null && old !== opened) {
                        graph.appScope.launch { runCatching { old.close() } }
                    }
                    loadedLinkPages.clear()
                    linkJobs.values.forEach { it.cancel() }
                    linkJobs.clear()
                    if (mergeMutation != null) {
                        _events.trySend(ReaderEvent.Notify("Recovered unsaved edits from a previous session"))
                        enqueueMutation(mergeMutation)
                    }
                    if (draftNotice != null) _events.trySend(ReaderEvent.Notify(draftNotice))
                    if (loaded.corruptIds.isNotEmpty() && !recovered) {
                        _events.trySend(ReaderEvent.Notify("${loaded.corruptIds.size} annotation(s) could not be loaded and were left untouched"))
                    }
                    startStudySession()
                    ensureLinks(_state.value.currentPage)
                    launchOutlineLoad(opened)
                } catch (e: Exception) {
                    loadedDeferred.cancel()
                    draftDeferred.cancel()
                    withContext(Dispatchers.IO) { runCatching { opened.close() } }
                    throw e
                }
            } catch (e: PdfOpenException) {
                val st = when (e.kind) {
                    OpenErrorKind.PASSWORD_REQUIRED -> ReaderLoadState.PASSWORD_REQUIRED
                    OpenErrorKind.INVALID_PASSWORD -> ReaderLoadState.INVALID_PASSWORD
                    else -> ReaderLoadState.ERROR
                }
                _state.update { it.copy(loadState = st, errorMessage = e.message) }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _state.update { it.copy(loadState = ReaderLoadState.ERROR, errorMessage = e.message ?: "This document could not be opened") }
            }
        }
    }

    private fun launchOutlineLoad(opened: PdfSession) {
        viewModelScope.launch {
            val outline = runCatching { opened.outline() }.getOrDefault(emptyList())
            if (session === opened) _state.update { it.copy(outline = outline) }
        }
    }

    fun submitPassword(password: String) {
        loadDocument(password)
    }

    fun getPageSizes(): List<PageSizePt> = pageSizes

    fun deleteAnnotationId(id: String) {
        val doc = document ?: return
        val a = doc.get(id) ?: return
        if (a.locked) return
        val mutation = doc.remove(listOf(id)) ?: return
        _state.update { it.copy(selectedIds = it.selectedIds - id) }
        publishAndEnqueue(mutation)
    }

    fun deleteTextSelectionNote() = Unit

    fun closeDocument() {
        viewModelScope.launch {
            runCatching { flushPending(2000) }
            val closing = session
            session = null
            _session.value = null
            _state.update { it.copy(loadState = ReaderLoadState.LOADING) }
            withContext(Dispatchers.IO) { runCatching { closing?.close() } }
        }
    }

    // ---------------------------------------------------------------------------------------
    // Settings & tool styles
    // ---------------------------------------------------------------------------------------

    private fun observeSettings() {
        viewModelScope.launch {
            graph.settings.preferences.collect { prefs ->
                if (!prefsInitialized) {
                    prefsInitialized = true
                    toolStyles = prefs.toolStyles
                    recentColors = prefs.recentColors.map { ColorPalette.opaque(it) }.distinct().take(16)
                    favoriteColors = (prefs.favoriteColors.ifEmpty { AnnotationPresets.favoriteColors })
                        .map { ColorPalette.opaque(it) }.distinct()
                    lastDrawingTool = runCatching { Tool.valueOf(prefs.reader.lastDrawingTool) }.getOrDefault(Tool.BALLPOINT)
                        .takeIf { it != Tool.IMAGE && it != Tool.SIGNATURE } ?: Tool.BALLPOINT
                }
                _state.update { s ->
                    val current = s.activeTool ?: lastDrawingTool
                    s.copy(
                        preferences = prefs,
                        recentColors = recentColors,
                        favoriteColors = favoriteColors,
                        activeStyle = resolveStyle(current, prefs.reader),
                    )
                }
            }
        }
    }

    private fun resolveStyle(tool: Tool, reader: ReaderPreferences): AnnotationStyle =
        dev.pumpkinlabs.pulp.core.common.annotation.ToolStylePolicy.resolveStyle(tool, toolStyles, reader)

    private fun observeStudyData() {
        viewModelScope.launch {
            graph.study.observeBookmarks(documentId).collect { b -> _state.update { it.copy(bookmarks = b) } }
        }
        viewModelScope.launch {
            graph.study.observeNotes(documentId).collect { n -> _state.update { it.copy(notes = n) } }
        }
        viewModelScope.launch {
            graph.study.observeFlashcards(documentId).collect { c -> _state.update { it.copy(flashcards = c) } }
        }
        viewModelScope.launch {
            graph.study.observeOcrPages(documentId).collect { o -> _state.update { it.copy(ocrPages = o) } }
        }
        viewModelScope.launch {
            graph.annotationStore.observeSummaries(documentId).collect { list ->
                _state.update { it.copy(highlights = list.filter { s -> s.type == AnnotationType.HIGHLIGHT_TEXT || s.type == AnnotationType.HIGHLIGHT_FREEFORM }) }
            }
        }
    }

    fun updateReaderPreferences(transform: (ReaderPreferences) -> ReaderPreferences) {
        viewModelScope.launch {
            graph.settings.update { it.copy(reader = transform(it.reader)) }
        }
    }

    fun updateActiveStyle(transform: (AnnotationStyle) -> AnnotationStyle) {
        val tool = _state.value.activeTool ?: lastDrawingTool
        val current = _state.value.activeStyle
        val updated = dev.pumpkinlabs.pulp.core.common.annotation.ToolStylePolicy
            .clampForTool(tool, transform(current))
            .let { it.copy(colorArgb = ColorPalette.opaque(it.colorArgb)) }
        toolStyles = toolStyles + (tool.name to updated)
        _state.update { it.copy(activeStyle = updated, recentColors = recentColors) }
        markStyleDirty()
    }

    fun setActiveColor(colorArgb: Long) {
        val safeColor = ColorPalette.opaque(colorArgb)
        recentColors = (listOf(safeColor) + recentColors.filter { it != safeColor }).take(16)
        _state.update { it.copy(recentColors = recentColors) }
        updateActiveStyle { it.copy(colorArgb = safeColor) }
        persistStylesDebounced(immediateColors = true)
    }

    fun toggleFavoriteColor(colorArgb: Long) {
        val safeColor = ColorPalette.opaque(colorArgb)
        favoriteColors = if (safeColor in favoriteColors) {
            favoriteColors - safeColor
        } else {
            (favoriteColors + safeColor).take(24)
        }
        if (favoriteColors.isEmpty()) favoriteColors = AnnotationPresets.favoriteColors
        _state.update { it.copy(favoriteColors = favoriteColors) }
        persistStylesDebounced()
    }

    /**
     * Picks the first palette color not already used by the current selection/page. This keeps
     * multi-color note-taking one tap away without breaking the configured tool style.
     */
    fun pickAutoColor() {
        val s = _state.value
        if (s.mode != AnnotationMode.DRAWING && s.selectedIds.isNotEmpty()) {
            val targets = selectedAnnotations().filter { !it.locked }
            if (targets.isEmpty()) return
            val palette = ColorPalette.paletteForAnnotations(targets)
            val next = ColorPalette.nextAutoColor(palette, targets.map { it.style.colorArgb })
            applyStyleToSelection { it.copy(colorArgb = next) }
        } else {
            val tool = s.activeTool ?: lastDrawingTool
            val palette = ColorPalette.paletteFor(tool)
            val used = document?.page(s.currentPage)?.map { it.style.colorArgb }.orEmpty()
            val next = ColorPalette.nextAutoColor(palette, used)
            setActiveColor(next)
        }
    }

    /** Commits a size/opacity/smoothing drag as one preference update instead of one per frame. */
    fun setActiveStyleValue(transform: (AnnotationStyle) -> AnnotationStyle) {
        updateActiveStyle(transform)
    }

    private fun markStyleDirty() {
        styleDirty = true
        stylePersistVersion++
        persistStylesDebounced()
    }

    private fun persistStylesDebounced(immediateColors: Boolean = false) {
        styleDirty = true
        val version = ++stylePersistVersion
        stylePersistJob?.cancel()
        stylePersistJob = viewModelScope.launch {
            delay(if (immediateColors) 250 else 450)
            persistStylesIfCurrent(version)
        }
    }

    private suspend fun persistStylesIfCurrent(version: Long) {
        if (version != stylePersistVersion) return
        val styles = toolStyles
        val recent = recentColors
        val favorites = favoriteColors
        val tool = lastDrawingTool.name
        try {
            graph.settings.update { prefs ->
                prefs.copy(
                    toolStyles = styles,
                    recentColors = recent,
                    favoriteColors = favorites,
                    reader = prefs.reader.copy(lastDrawingTool = tool),
                )
            }
            if (version == stylePersistVersion) styleDirty = false
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            // Keep styleDirty=true so onStop/onCleared can retry once storage is available.
            styleDirty = true
        }
    }

    suspend fun flushStyles() {
        stylePersistJob?.cancel()
        if (styleDirty) persistStylesIfCurrent(stylePersistVersion)
    }

    // ---------------------------------------------------------------------------------------
    // Mode, tools and selection
    // ---------------------------------------------------------------------------------------

    fun setReadingMode() {
        val previousTool = _state.value.activeTool
        if (previousTool != null && previousTool != Tool.IMAGE && previousTool != Tool.SIGNATURE) {
            rememberDrawingTool(previousTool)
        }
        activePreview = null
        _state.update { it.copy(mode = AnnotationMode.READING, activeTool = null, textSelectEnabled = false, selectedIds = emptySet(), textSelection = null, polygonActive = false) }
    }

    private fun rememberDrawingTool(tool: Tool) {
        if (tool == Tool.IMAGE || tool == Tool.SIGNATURE) return
        if (lastDrawingTool != tool) {
            lastDrawingTool = tool
            markStyleDirty()
        }
    }

    fun selectTool(tool: Tool) {
        val reader = _state.value.preferences.reader
        val style = resolveStyle(tool, reader)
        rememberDrawingTool(tool)
        activePreview = null
        _state.update {
            it.copy(
                mode = AnnotationMode.DRAWING,
                activeTool = tool,
                activeStyle = style,
                textSelectEnabled = false,
                selectedIds = emptySet(),
                textSelection = null,
                polygonActive = if (tool == Tool.POLYGON) it.polygonActive else false,
            )
        }
    }

    fun enterDrawingMode() {
        val last = lastDrawingTool.takeIf { it != Tool.IMAGE && it != Tool.SIGNATURE } ?: Tool.BALLPOINT
        selectTool(last)
    }

    fun enterSelectionMode() {
        _state.value.activeTool?.let { rememberDrawingTool(it) }
        activePreview = null
        _state.update { it.copy(mode = AnnotationMode.SELECTION, activeTool = null, textSelectEnabled = false, textSelection = null, polygonActive = false) }
    }

    fun enterPresentationMode() {
        _state.value.activeTool?.let { rememberDrawingTool(it) }
        activePreview = null
        _state.update { it.copy(mode = AnnotationMode.PRESENTATION, activeTool = null, textSelectEnabled = false, selectedIds = emptySet(), textSelection = null, polygonActive = false) }
    }

    fun toggleTextSelection() {
        _state.value.activeTool?.let { rememberDrawingTool(it) }
        activePreview = null
        _state.update { s ->
            if (s.mode != AnnotationMode.READING) {
                s.copy(mode = AnnotationMode.READING, activeTool = null, textSelectEnabled = true, selectedIds = emptySet(), polygonActive = false)
            } else {
                s.copy(textSelectEnabled = !s.textSelectEnabled, textSelection = null, polygonActive = false)
            }
        }
    }

    override fun onSelectionChanged(ids: Set<String>) {
        val doc = document ?: return
        val existing = ids.filter { doc.get(it) != null }.toSet()
        _state.update { it.copy(selectedIds = existing) }
    }

    fun clearSelection() = _state.update { it.copy(selectedIds = emptySet()) }

    private fun selectedAnnotations(): List<Annotation> {
        val doc = document ?: return emptyList()
        return _state.value.selectedIds.mapNotNull { doc.get(it) }
    }

    // ---------------------------------------------------------------------------------------
    // AnnotationOverlayView.Listener callbacks
    // ---------------------------------------------------------------------------------------

    override fun onAnnotationAdded(annotation: Annotation) {
        val doc = document ?: return
        val now = System.currentTimeMillis()
        var added = annotation.copy(
            zIndex = doc.nextZIndex(),
            createdAt = if (annotation.createdAt > 0) annotation.createdAt else now,
            updatedAt = now,
        )
        val mutation = doc.add(listOf(added)) ?: return
        publishAndEnqueue(mutation)
        _state.update { it.copy(selectedIds = emptySet()) }
    }

    override fun onAnnotationsUpdated(annotations: List<Annotation>) {
        val doc = document ?: return
        val now = System.currentTimeMillis()
        val updated = annotations.map { it.copy(updatedAt = now) }
        val mutation = doc.replace(updated) ?: return
        publishAndEnqueue(mutation)
    }

    override fun onEraseAt(pageIndex: Int, pageX: Float, pageY: Float, radiusPt: Float, pixelEraser: Boolean) {
        val doc = document ?: return
        val pageAnns = doc.page(pageIndex)
        if (pageAnns.isEmpty()) return
        val now = System.currentTimeMillis()
        // Match the full eraser radius used by erasePixel; the old 0.35x tolerance made partial
        // erasures near the cursor edge silently miss thin strokes.
        val candidates = pageAnns.filter { !it.locked && AnnotationGeometry.hitTest(it, pageX, pageY, tolerance = radiusPt) }
        if (candidates.isEmpty()) return
        val removed = LinkedHashSet<String>()
        val upserted = ArrayList<Annotation>()
        if (!pixelEraser) {
            val top = candidates.maxByOrNull { it.zIndex } ?: return
            removed.add(top.id)
        } else {
            for (a in candidates) {
                val result = AnnotationGeometry.erasePixel(a, pageX, pageY, radiusPt)
                // Compare full geometry: a surviving single fragment keeps the original id, so
                // checking only the id incorrectly discarded endpoint erasures.
                if (result.size == 1 && result[0] == a) continue
                if (result.isEmpty()) {
                    removed.add(a.id)
                    continue
                }
                val sameIdFragment = result.firstOrNull { it.id == a.id && it.points != a.points }
                if (sameIdFragment != null) {
                    upserted.add(sameIdFragment.copy(updatedAt = now))
                } else {
                    removed.add(a.id)
                }
                for (fragment in result) {
                    if (fragment === sameIdFragment) continue
                    if (fragment.id == a.id && fragment.points == a.points) continue
                    val newId = if (fragment.id != a.id && fragment.id.startsWith("${a.id}#f")) {
                        fragment.id
                    } else {
                        UUID.randomUUID().toString()
                    }
                    upserted.add(fragment.copy(id = newId, updatedAt = now))
                }
            }
        }
        if (removed.isEmpty() && upserted.isEmpty()) return
        val mutation = doc.applyChange(removed, upserted) ?: return
        publishAndEnqueue(mutation)
        val aliveUpsertIds = upserted.map { it.id }.toSet()
        val ids = removed - aliveUpsertIds
        _state.update { if (it.selectedIds.any { id -> id in ids }) it.copy(selectedIds = it.selectedIds - ids) else it }
    }

    override fun onStickyNoteRequested(existing: Annotation?, pageIndex: Int, pageX: Float, pageY: Float, pageWidth: Float, pageHeight: Float) {
        _state.update {
            it.copy(
                dialogRequest = AnnotationDialogRequest.Sticky(
                    existing = existing, pageIndex = pageIndex, pageX = pageX, pageY = pageY,
                    pageW = pageWidth, pageH = pageHeight, initialText = existing?.text.orEmpty(),
                ),
            )
        }
    }

    override fun onTextBoxRequested(existing: Annotation?, bounds: PageBox, pageIndex: Int, pageWidth: Float, pageHeight: Float) {
        _state.update {
            it.copy(
                dialogRequest = AnnotationDialogRequest.TextBox(
                    existing = existing, bounds = bounds, pageIndex = pageIndex, pageW = pageWidth, pageH = pageHeight,
                    initialText = existing?.text.orEmpty(),
                ),
            )
        }
    }

    override fun onStampRequested(pageIndex: Int, pageX: Float, pageY: Float, pageWidth: Float, pageHeight: Float) {
        _state.update { it.copy(dialogRequest = AnnotationDialogRequest.Stamp(pageIndex, pageX, pageY, pageWidth, pageHeight)) }
    }

    override fun onTextRangeRequested(pageIndex: Int, startX: Float, startY: Float, endX: Float, endY: Float) {
        val currentSession = session ?: return
        viewModelScope.launch {
            val selection = computeTextSelection(currentSession, pageIndex, startX, startY, endX, endY)
            if (selection == null || selection.text.isBlank()) {
                _state.update { it.copy(textSelection = null) }
                return@launch
            }
            val s = _state.value
            if (s.mode == AnnotationMode.DRAWING && s.activeTool == Tool.HIGHLIGHTER_TEXT) {
                addTextHighlight(selection, s.activeStyle.copy(brush = BrushKind.HIGHLIGHTER, taper = false))
                _state.update { it.copy(textSelection = null) }
            } else {
                _state.update { it.copy(textSelection = selection) }
            }
        }
    }

    private suspend fun computeTextSelection(currentSession: PdfSession, pageIndex: Int, startX: Float, startY: Float, endX: Float, endY: Float): TextSelection? {
        val startChar = currentSession.charIndexAt(pageIndex, startX, startY, 9f) ?: return null
        val endCharRaw = currentSession.charIndexAt(pageIndex, endX, endY, 9f) ?: startChar
        val tapLike = hypot(startX - endX, startY - endY) < 2.5f && startChar == endCharRaw
        val start: Int
        val end: Int
        if (tapLike) {
            // Expand a single tap to the surrounding word using the embedded text.
            val fullText = currentSession.extractText(pageIndex)
            if (startChar !in fullText.indices) return null
            var s = startChar
            var e = startChar
            if (fullText[s].isWhitespace()) return null
            while (s > 0 && !fullText[s - 1].isWhitespace()) s--
            while (e + 1 < fullText.length && !fullText[e + 1].isWhitespace()) e++
            start = s
            end = e
        } else {
            start = minOf(startChar, endCharRaw)
            end = maxOf(startChar, endCharRaw)
        }
        return currentSession.textSelection(pageIndex, start, end)
    }

    override fun onActiveStrokeChanged(preview: Annotation?) {
        activePreview = preview
        draftDirty = true
    }

    override fun onPolygonActiveChanged(active: Boolean) {
        _state.update { it.copy(polygonActive = active) }
    }

    override fun onInteractionStarted() = Unit

    fun dismissDialogRequest() = _state.update { it.copy(dialogRequest = null) }

    fun confirmStickyDialog(text: String) {
        val request = _state.value.dialogRequest as? AnnotationDialogRequest.Sticky ?: return
        val clean = text.trim().take(4000)
        _state.update { it.copy(dialogRequest = null) }
        if (clean.isEmpty()) return
        val doc = document ?: return
        val existing = request.existing
        if (existing != null) {
            if (existing.locked) return
            val updated = existing.copy(text = clean, updatedAt = System.currentTimeMillis())
            doc.replace(listOf(updated))?.let { publishAndEnqueue(it) }
        } else {
            val w = minOf(130f, request.pageW - 4f)
            val h = minOf(104f, request.pageH - 4f)
            val left = request.pageX.coerceIn(0f, (request.pageW - w).coerceAtLeast(0f))
            val top = request.pageY.coerceIn(0f, (request.pageH - h).coerceAtLeast(0f))
            val style = (_state.value.activeStyle).copy(brush = BrushKind.TEXT, fontSizePt = 11f, alpha = 1f)
            val now = System.currentTimeMillis()
            val a = Annotation(
                id = UUID.randomUUID().toString(), documentId = documentId, pageIndex = request.pageIndex,
                type = AnnotationType.STICKY_NOTE, style = style,
                points = listOf(StrokePointFactory.of(left, top), StrokePointFactory.of(left + w, top + h)),
                text = clean, pageWidthPt = request.pageW, pageHeightPt = request.pageH,
                zIndex = doc.nextZIndex(), createdAt = now, updatedAt = now,
            )
            doc.add(listOf(a))?.let { publishAndEnqueue(it) }
        }
    }

    fun confirmTextBoxDialog(text: String) {
        val request = _state.value.dialogRequest as? AnnotationDialogRequest.TextBox ?: return
        val clean = text.trim().take(20_000)
        _state.update { it.copy(dialogRequest = null) }
        if (clean.isEmpty()) return
        val doc = document ?: return
        val existing = request.existing
        val now = System.currentTimeMillis()
        if (existing != null) {
            if (existing.locked) return
            doc.replace(listOf(existing.copy(text = clean, updatedAt = now)))?.let { publishAndEnqueue(it) }
        } else {
            val b = request.bounds.normalized()
            val style = _state.value.activeStyle.copy(colorArgb = if (_state.value.activeStyle.brush == BrushKind.SHAPE) AnnotationPresets.defaultStyle(Tool.TEXT_BOX).colorArgb else _state.value.activeStyle.colorArgb, brush = BrushKind.TEXT, fontSizePt = _state.value.activeStyle.fontSizePt.coerceAtLeast(11f), taper = false, alpha = 1f)
            // For inserted text boxes, use the text box preset colour unless a text tool is active.
            val a = Annotation(
                id = UUID.randomUUID().toString(), documentId = documentId, pageIndex = request.pageIndex,
                type = AnnotationType.TEXT_BOX, style = style,
                points = listOf(StrokePointFactory.of(b.left, b.top), StrokePointFactory.of(b.right, b.bottom)),
                text = clean, pageWidthPt = request.pageW, pageHeightPt = request.pageH,
                zIndex = doc.nextZIndex(), createdAt = now, updatedAt = now,
            )
            doc.add(listOf(a))?.let { publishAndEnqueue(it) }
        }
    }

    fun confirmStampDialog(text: String) {
        val request = _state.value.dialogRequest as? AnnotationDialogRequest.Stamp ?: return
        val clean = text.trim().take(80)
        _state.update { it.copy(dialogRequest = null) }
        if (clean.isEmpty()) return
        val doc = document ?: return
        val style = (toolStyles[Tool.STAMP.name] ?: AnnotationPresets.defaultStyle(Tool.STAMP))
            .copy(brush = BrushKind.SHAPE, alpha = 0.9f)
        val lines = maxOf(1, (clean.length + 15) / 16)
        val textW = clean.length.coerceAtMost(20) * style.fontSizePt * 0.68f
        val maxW = maxOf(80f, request.pageW * 0.85f)
        val w = minOf((textW + 36f).coerceAtLeast(90f), maxW)
        val maxH = maxOf(36f, request.pageH * 0.5f)
        val h = minOf((lines * style.fontSizePt * 1.45f + 24f).coerceAtLeast(46f), maxH)
        val left = (request.pageX - w / 2f).coerceIn(0f, (request.pageW - w).coerceAtLeast(0f))
        val top = (request.pageY - h / 2f).coerceIn(0f, (request.pageH - h).coerceAtLeast(0f))
        val now = System.currentTimeMillis()
        val a = Annotation(
            id = UUID.randomUUID().toString(), documentId = documentId, pageIndex = request.pageIndex,
            type = AnnotationType.STAMP, style = style,
            points = listOf(StrokePointFactory.of(left, top), StrokePointFactory.of(left + w, top + h)),
            text = clean, pageWidthPt = request.pageW, pageHeightPt = request.pageH,
            zIndex = doc.nextZIndex(), createdAt = now, updatedAt = now,
        )
        doc.add(listOf(a))?.let { publishAndEnqueue(it) }
    }

    // ---------------------------------------------------------------------------------------
    // Editing operations
    // ---------------------------------------------------------------------------------------

    fun undo() {
        val doc = document ?: return
        val mutation = doc.undo() ?: return
        publishAndEnqueue(mutation, pruneSelection = true)
    }

    fun redo() {
        val doc = document ?: return
        val mutation = doc.redo() ?: return
        publishAndEnqueue(mutation, pruneSelection = true)
    }

    private fun publishAndEnqueue(mutation: AnnotationMutation, pruneSelection: Boolean = false) {
        val doc = document ?: return
        latestSnapshot = doc.all()
        _annotations.value = latestSnapshot
        _annotationsVersion.value = _annotationsVersion.value + 1
        if (pruneSelection) {
            val alive = latestSnapshot.map { it.id }.toSet()
            _state.update { s ->
                val next = s.selectedIds.filter { it in alive }.toSet()
                s.copy(selectedIds = next, canUndo = doc.canUndo, canRedo = doc.canRedo)
            }
        } else {
            _state.update { it.copy(canUndo = doc.canUndo, canRedo = doc.canRedo) }
        }
        activePreview = null
        enqueueMutation(mutation)
    }

    private fun publishSnapshot(list: List<Annotation>, queue: Boolean) {
        latestSnapshot = list
        _annotations.value = list
        _annotationsVersion.value = _annotationsVersion.value + 1
        document?.let { d -> _state.update { it.copy(canUndo = d.canUndo, canRedo = d.canRedo) } }
    }

    fun deleteSelected() {
        val doc = document ?: return
        val targets = selectedAnnotations().filter { !it.locked }
        if (targets.isEmpty()) return
        val mutation = doc.remove(targets.map { it.id }) ?: return
        _state.update { it.copy(selectedIds = emptySet()) }
        publishAndEnqueue(mutation)
    }

    fun duplicateSelected() {
        val doc = document ?: return
        val targets = selectedAnnotations()
        if (targets.isEmpty()) return
        val now = System.currentTimeMillis()
        var z = doc.nextZIndex()
        val copies = targets.mapIndexed { index, a ->
            val offset = 10f * (index + 1).coerceAtMost(4)
            val base = AnnotationGeometry.translate(a, offset, offset)
            base.copy(id = UUID.randomUUID().toString(), zIndex = z++, locked = false, groupId = null, createdAt = now, updatedAt = now)
        }
        val mutation = doc.add(copies) ?: return
        _state.update { it.copy(selectedIds = copies.map { c -> c.id }.toSet(), mode = AnnotationMode.SELECTION) }
        publishAndEnqueue(mutation)
        _events.trySend(ReaderEvent.Notify("Duplicated"))
    }

    fun copySelected() {
        val targets = selectedAnnotations()
        if (targets.isEmpty()) return
        clipboard = targets.map { AnnotationDocument.cloneForClipboard(it) }
        _state.update { it.copy(clipboardCount = clipboard.size) }
        _events.trySend(ReaderEvent.Notify("Copied"))
    }

    fun pasteClipboard() {
        val doc = document ?: return
        if (clipboard.isEmpty()) return
        val targetPage = _state.value.currentPage.coerceIn(0, (pageSizes.size - 1).coerceAtLeast(0))
        val size = pageSizes.getOrNull(targetPage) ?: return
        val now = System.currentTimeMillis()
        var z = doc.nextZIndex()
        val pasted = clipboard.map { clip ->
            val pageFixed = clip.copy(id = UUID.randomUUID().toString(), pageIndex = targetPage, pageWidthPt = size.width, pageHeightPt = size.height, locked = false, groupId = null, zIndex = z++, createdAt = now, updatedAt = now)
            // Preserve relative position if the page is the same size, and clamp into the page.
            AnnotationGeometry.translate(pageFixed, 12f, 12f)
        }
        val mutation = doc.add(pasted) ?: return
        _state.update { it.copy(selectedIds = pasted.map { p -> p.id }.toSet(), mode = AnnotationMode.SELECTION) }
        publishAndEnqueue(mutation)
    }

    fun toggleLockSelected() {
        val doc = document ?: return
        val targets = selectedAnnotations()
        if (targets.isEmpty()) return
        val lock = targets.any { !it.locked }
        val updated = targets.map { it.copy(locked = lock, updatedAt = System.currentTimeMillis()) }
        doc.replace(updated)?.let { publishAndEnqueue(it) }
    }

    fun bringSelectionForward() {
        val doc = document ?: return
        val targets = selectedAnnotations()
        if (targets.isEmpty()) return
        var z = doc.nextZIndex()
        val updated = targets.sortedBy { it.zIndex }.map { it.copy(zIndex = z++, updatedAt = System.currentTimeMillis()) }
        doc.replace(updated)?.let { publishAndEnqueue(it) }
    }

    fun sendSelectionBackward() {
        val doc = document ?: return
        val targets = selectedAnnotations()
        if (targets.isEmpty()) return
        val pageMin = targets.groupBy { it.pageIndex }.mapValues { (_, list) -> doc.page(list[0].pageIndex).minOfOrNull { it.zIndex } ?: 0 }
        val updated = targets.sortedBy { it.zIndex }.mapIndexed { index, a ->
            a.copy(zIndex = (pageMin[a.pageIndex] ?: 0) - targets.size + index, updatedAt = System.currentTimeMillis())
        }
        doc.replace(updated)?.let { publishAndEnqueue(it) }
    }

    fun groupSelected() {
        val doc = document ?: return
        val targets = selectedAnnotations()
        if (targets.size < 2) return
        val groupId = UUID.randomUUID().toString()
        val updated = targets.map { it.copy(groupId = groupId, updatedAt = System.currentTimeMillis()) }
        doc.replace(updated)?.let { publishAndEnqueue(it) }
    }

    fun ungroupSelected() {
        val doc = document ?: return
        val targets = selectedAnnotations().filter { it.groupId != null }
        if (targets.isEmpty()) return
        val updated = targets.map { it.copy(groupId = null, updatedAt = System.currentTimeMillis()) }
        doc.replace(updated)?.let { publishAndEnqueue(it) }
    }

    fun rotateSelection90() {
        val doc = document ?: return
        val targets = selectedAnnotations().filter { !it.locked }
        if (targets.isEmpty()) return
        val updated = targets.map { AnnotationGeometry.rotate(it, 90f).copy(updatedAt = System.currentTimeMillis()) }
        doc.replace(updated)?.let { publishAndEnqueue(it) }
    }

    fun applyStyleToSelection(transform: (AnnotationStyle) -> AnnotationStyle) {
        val doc = document ?: return
        val targets = selectedAnnotations().filter { !it.locked }
        if (targets.isEmpty()) return
        val now = System.currentTimeMillis()
        val updated = targets.map {
            it.copy(
                style = dev.pumpkinlabs.pulp.core.common.annotation.ToolStylePolicy.clampForAnnotation(
                    it, transform(it.style).let { next -> next.copy(colorArgb = ColorPalette.opaque(next.colorArgb)) },
                ),
                updatedAt = now,
            )
        }
        doc.replace(updated)?.let { publishAndEnqueue(it) }
        val selectedStyle = updated.firstOrNull()?.style
        if (selectedStyle != null) {
            val safeColor = ColorPalette.opaque(selectedStyle.colorArgb)
            recentColors = (listOf(safeColor) + recentColors.filter { it != safeColor }).take(16)
            _state.update { it.copy(activeStyle = selectedStyle, recentColors = recentColors) }
            persistStylesDebounced(immediateColors = true)
        }
    }

    // ---------------------------------------------------------------------------------------
    // Text selection actions
    // ---------------------------------------------------------------------------------------

    private fun addTextHighlight(selection: TextSelection, style: AnnotationStyle) {
        val doc = document ?: return
        val size = pageSizes.getOrNull(selection.pageIndex) ?: return
        val rects = selection.rects.mapNotNull { r -> if (r.size == 4) PageBox(r[0], r[1], r[2], r[3]) else null }
        if (rects.isEmpty()) {
            _events.trySend(ReaderEvent.Notify("No selectable text bounds"))
            return
        }
        val now = System.currentTimeMillis()
        val annotation = Annotation(
            id = UUID.randomUUID().toString(), documentId = documentId, pageIndex = selection.pageIndex,
            type = AnnotationType.HIGHLIGHT_TEXT,
            style = style.copy(
                brush = BrushKind.HIGHLIGHTER,
                taper = false,
                colorArgb = ColorPalette.opaque(style.colorArgb),
            ).normalized(),
            rects = rects, text = selection.text, pageWidthPt = size.width, pageHeightPt = size.height,
            zIndex = doc.nextZIndex(), createdAt = now, updatedAt = now,
        )
        doc.add(listOf(annotation))?.let { publishAndEnqueue(it) }
        _events.trySend(ReaderEvent.Notify("Highlight saved"))
    }

    fun highlightTextSelection(colorArgb: Long? = null) {
        val selection = _state.value.textSelection ?: return
        val base = toolStyles[Tool.HIGHLIGHTER_TEXT.name] ?: AnnotationPresets.defaultStyle(Tool.HIGHLIGHTER_TEXT)
        val style = if (colorArgb != null) base.copy(colorArgb = ColorPalette.opaque(colorArgb)) else base
        if (colorArgb != null) {
            val safeColor = ColorPalette.opaque(colorArgb)
            recentColors = (listOf(safeColor) + recentColors.filter { it != safeColor }).take(16)
            _state.update { it.copy(recentColors = recentColors) }
            persistStylesDebounced(immediateColors = true)
        }
        addTextHighlight(selection, style)
        _state.update { it.copy(textSelection = null) }
    }

    fun clearTextSelection() = _state.update { it.copy(textSelection = null) }

    fun saveTextSelectionSnippet() {
        val selection = _state.value.textSelection ?: return
        val clean = selection.text.trim()
        if (clean.isEmpty()) return
        viewModelScope.launch {
            val saved = graph.study.addSnippet(documentId, selection.pageIndex, clean)
            _state.update { it.copy(textSelection = null) }
            _events.trySend(ReaderEvent.Notify(if (saved != null) "Snippet saved" else "Nothing to save"))
        }
    }

    fun saveNoteFromSelection(title: String, body: String, pageIndex: Int) {
        viewModelScope.launch {
            graph.study.saveNote(StudyNote(id = UUID.randomUUID().toString(), documentId = documentId, pageIndex = pageIndex, title = title, body = body))
            _state.update { it.copy(textSelection = null) }
            _events.trySend(ReaderEvent.Notify("Note saved"))
        }
    }

    fun saveFlashcard(front: String, back: String, pageIndex: Int? = null, tags: List<String> = emptyList()) {
        viewModelScope.launch {
            if (front.isBlank()) return@launch
            graph.study.saveFlashcard(Flashcard(id = UUID.randomUUID().toString(), documentId = documentId, pageIndex = pageIndex, front = front, back = back, tags = tags))
            _events.trySend(ReaderEvent.Notify("Flashcard created"))
        }
    }

    fun saveNote(note: StudyNote) {
        viewModelScope.launch { graph.study.saveNote(note) }
    }

    fun deleteNote(id: String) {
        viewModelScope.launch { graph.study.deleteNote(id) }
    }

    fun deleteFlashcard(id: String) {
        viewModelScope.launch { graph.study.deleteFlashcard(id) }
    }

    fun copyTextSelection() {
        val text = _state.value.textSelection?.text ?: return
        val clipboardManager = getApplication<Application>().getSystemService(android.content.ClipboardManager::class.java)
        clipboardManager?.setPrimaryClip(android.content.ClipData.newPlainText("Pulp selection", text))
        _events.trySend(ReaderEvent.Notify("Text copied"))
    }

    fun speakTextSelection() {
        val text = _state.value.textSelection?.text ?: return
        speak(text)
    }

    fun stopSpeaking() {
        pendingSpeech = null
        tts?.stop()
        _state.update { it.copy(ttsSpeaking = false) }
    }

    fun setTtsRate(rate: Float) {
        _state.update { it.copy(ttsRate = rate.coerceIn(0.5f, 2f)) }
    }

    private fun configureTtsLanguage(engine: TextToSpeech) {
        if (ttsConfigured) return
        val prefs = _state.value.preferences
        val locale = if (prefs.languageTag == "fa") Locale.forLanguageTag("fa-IR") else Locale.getDefault()
        val res = runCatching { engine.setLanguage(locale) }.getOrDefault(TextToSpeech.LANG_NOT_SUPPORTED)
        if (res == TextToSpeech.LANG_MISSING_DATA || res == TextToSpeech.LANG_NOT_SUPPORTED) {
            runCatching { engine.setLanguage(Locale.getDefault()) }
        }
        ttsConfigured = true
    }

    private fun ensureTts() {
        if (tts != null || ttsInitializing) return
        ttsInitializing = true
        try {
            val engine = TextToSpeech(getApplication()) { status ->
                ttsInitializing = false
                if (status == TextToSpeech.SUCCESS) {
                    ttsReady = true
                    val engineRef = tts
                    if (engineRef != null) {
                        configureTtsLanguage(engineRef)
                        val pending = pendingSpeech
                        pendingSpeech = null
                        if (pending != null) speak(pending)
                    }
                } else {
                    pendingSpeech = null
                    _events.trySend(ReaderEvent.Notify("Text-to-speech is not available on this device"))
                }
            }
            engine.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
                override fun onStart(utteranceId: String?) { _state.update { it.copy(ttsSpeaking = true) } }
                override fun onDone(utteranceId: String?) { _state.update { it.copy(ttsSpeaking = false) } }
                @Deprecated("Deprecated in Java")
                override fun onError(utteranceId: String?) { _state.update { it.copy(ttsSpeaking = false) } }
                override fun onError(utteranceId: String?, errorCode: Int) { _state.update { it.copy(ttsSpeaking = false) } }
            })
            tts = engine
        } catch (_: Exception) {
            tts = null
            ttsInitializing = false
        }
    }

    private fun speak(text: String) {
        if (tts == null) ensureTts()
        val engine = tts
        if (engine == null) {
            if (ttsInitializing) {
                pendingSpeech = text
            } else {
                _events.trySend(ReaderEvent.Notify("Text-to-speech is not available on this device"))
            }
            return
        }
        if (!ttsReady) {
            // TTS engine initialization is asynchronous; honor an early tap once it is ready.
            pendingSpeech = text
            return
        }
        configureTtsLanguage(engine)
        engine.setSpeechRate(_state.value.ttsRate)
        val queued = runCatching {
            engine.speak(text, TextToSpeech.QUEUE_FLUSH, null, "pulp-${System.currentTimeMillis()}")
        }.getOrDefault(TextToSpeech.ERROR)
        if (queued == TextToSpeech.ERROR) {
            _state.update { it.copy(ttsSpeaking = false) }
            _events.trySend(ReaderEvent.Notify("Text-to-speech could not read this text"))
        }
    }

    // ---------------------------------------------------------------------------------------
    // Images & signatures
    // ---------------------------------------------------------------------------------------

    fun addImageFromUri(uri: Uri) {
        viewModelScope.launch {
            val result = withContext(Dispatchers.IO) {
                try {
                    val resolver = getApplication<Application>().contentResolver
                    val bytes = resolver.openInputStream(uri)?.use { input ->
                        val out = java.io.ByteArrayOutputStream()
                        val buf = ByteArray(64 * 1024)
                        var total = 0
                        while (true) {
                            val n = input.read(buf)
                            if (n < 0) break
                            total += n
                            if (total > 32 * 1024 * 1024) return@use null
                            out.write(buf, 0, n)
                        }
                        out.toByteArray()
                    } ?: return@withContext null
                    val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                    BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
                    if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return@withContext null
                    var sample = 1
                    while (bounds.outWidth / sample > 1600 || bounds.outHeight / sample > 1600) sample *= 2
                    val bitmap = BitmapFactory.decodeByteArray(bytes, 0, bytes.size, BitmapFactory.Options().apply { inSampleSize = sample }) ?: return@withContext null
                    try {
                        val out = java.io.ByteArrayOutputStream()
                        val ok = if (bitmap.hasAlpha()) bitmap.compress(android.graphics.Bitmap.CompressFormat.PNG, 100, out) else bitmap.compress(android.graphics.Bitmap.CompressFormat.JPEG, 90, out)
                        if (!ok) return@withContext null
                        Triple(out.toByteArray(), bitmap.width, bitmap.height)
                    } finally {
                        bitmap.recycle()
                    }
                } catch (e: Exception) {
                    null
                } catch (e: OutOfMemoryError) {
                    null
                }
            }
            if (result == null) {
                _events.trySend(ReaderEvent.Notify("Image could not be read"))
                return@launch
            }
            val (bytes, pw, ph) = result
            val doc = document ?: return@launch
            val page = _state.value.currentPage.coerceIn(0, (pageSizes.size - 1).coerceAtLeast(0))
            val size = pageSizes.getOrNull(page) ?: return@launch
            val targetW = minOf(size.width * 0.45f, 220f)
            val targetH = targetW * ph / pw
            val clampedW = minOf(targetW, size.width - 8f)
            val clampedH = minOf(targetH, size.height - 8f)
            val left = (size.width - clampedW) / 2f
            val top = (size.height - clampedH) / 2f
            val now = System.currentTimeMillis()
            val annotation = Annotation(
                id = UUID.randomUUID().toString(), documentId = documentId, pageIndex = page,
                type = AnnotationType.IMAGE, imageBytes = bytes, imageMime = if (bytes.size >= 4 && bytes[0] == 0x89.toByte() && bytes[1] == 0x50.toByte()) "image/png" else "image/jpeg",
                points = listOf(StrokePointFactory.of(left, top), StrokePointFactory.of(left + clampedW, top + clampedH)),
                pageWidthPt = size.width, pageHeightPt = size.height, zIndex = doc.nextZIndex(), createdAt = now, updatedAt = now,
            )
            doc.add(listOf(annotation))?.let { publishAndEnqueue(it) }
            _state.update {
                it.copy(
                    mode = AnnotationMode.SELECTION, activeTool = null, selectedIds = setOf(annotation.id),
                    textSelection = null, textSelectEnabled = false, polygonActive = false,
                )
            }
            _events.trySend(ReaderEvent.Notify("Image added"))
        }
    }

    fun addSignature(bytes: ByteArray, widthPx: Int, heightPx: Int) {
        val doc = document ?: return
        if (widthPx <= 0 || heightPx <= 0) return
        val page = _state.value.currentPage.coerceIn(0, (pageSizes.size - 1).coerceAtLeast(0))
        val size = pageSizes.getOrNull(page) ?: return
        val targetW = minOf(size.width * 0.42f, 200f).coerceAtLeast(60f)
        val targetH = targetW * heightPx / widthPx
        val left = (size.width - targetW) / 2f
        val top = ((size.height - targetH) * 0.72f).coerceAtLeast(4f)
        val now = System.currentTimeMillis()
        val annotation = Annotation(
            id = UUID.randomUUID().toString(), documentId = documentId, pageIndex = page,
            type = AnnotationType.SIGNATURE, imageBytes = bytes, imageMime = "image/png",
            points = listOf(StrokePointFactory.of(left, top), StrokePointFactory.of(left + targetW, top + targetH)),
            pageWidthPt = size.width, pageHeightPt = size.height, zIndex = doc.nextZIndex(), createdAt = now, updatedAt = now,
        )
        doc.add(listOf(annotation))?.let { publishAndEnqueue(it) }
        _state.update {
            it.copy(
                mode = AnnotationMode.SELECTION, activeTool = null, selectedIds = setOf(annotation.id),
                textSelection = null, textSelectEnabled = false, polygonActive = false,
            )
        }
    }

    // ---------------------------------------------------------------------------------------
    // Navigation, search, links, outline, bookmarks
    // ---------------------------------------------------------------------------------------

    fun onViewportChanged(pageIndex: Int, fraction: Float, progress: Float) {
        val s = _state.value
        if (s.loadState != ReaderLoadState.READY) return
        latestPage = pageIndex
        latestFraction = fraction
        latestProgress = progress
        // Only page transitions need to invalidate Compose chrome. Sub-page fractions feed the
        // debounced progress save without recomposing the whole reader at 10+ fps while scrolling.
        if (s.currentPage != pageIndex) {
            _state.update { it.copy(currentPage = pageIndex, currentFraction = fraction, progress = progress) }
            ensureLinks(pageIndex)
        }
        pagesVisited.add(pageIndex)
        progressSaveJob?.cancel()
        progressSaveJob = viewModelScope.launch {
            delay(650)
            graph.documents.saveProgress(documentId, latestPage, latestFraction, latestProgress)
        }
    }

    fun onZoomChanged(zoom: Float) {
        pendingZoomPercent = (zoom * 100f).roundToInt()
        if (_zoomPercent.value == pendingZoomPercent) return
        if (zoomReportJob?.isActive == true) return
        zoomReportJob = viewModelScope.launch {
            // Coalesce pinch-zoom frames; only the isolated zoom pill collects this StateFlow.
            delay(40)
            val percent = pendingZoomPercent
            if (_zoomPercent.value != percent) _zoomPercent.value = percent
        }
    }

    fun onPageJumped(pageIndex: Int, fraction: Float = 0f) {
        val safePage = pageIndex.coerceIn(0, (pageSizes.size - 1).coerceAtLeast(0))
        latestPage = safePage
        latestFraction = fraction
        _state.update { it.copy(currentPage = safePage, currentFraction = fraction) }
    }

    private fun ensureLinks(pageIndex: Int) {
        val current = session ?: return
        if (pageIndex < 0 || pageIndex >= pageSizes.size) return
        for (p in listOf(pageIndex, pageIndex - 1, pageIndex + 1)) {
            if (p < 0 || p >= pageSizes.size) continue
            if (p in loadedLinkPages || linkJobs[p]?.isActive == true) continue
            linkJobs[p] = viewModelScope.launch {
                val links = runCatching { current.links(p) }.getOrDefault(emptyList())
                if (session === current) {
                    loadedLinkPages.add(p)
                    _state.update { st -> st.copy(linksByPage = st.linksByPage + (p to links)) }
                }
                linkJobs.remove(p)
            }
        }
    }

    fun onLinkActivated(link: PdfLinkInfo) {
        val dest = link.destinationPage
        if (dest != null && dest in 0 until _state.value.pageCount) {
            _events.trySend(ReaderEvent.JumpToPage(dest))
            return
        }
        val uri = link.uri?.trim().orEmpty()
        if (uri.isEmpty()) return
        val scheme = runCatching { Uri.parse(uri).scheme?.lowercase() }.getOrNull()
        if (scheme !in setOf("http", "https", "mailto", "tel")) {
            _events.trySend(ReaderEvent.Notify("Blocked unsupported link"))
            return
        }
        _events.trySend(ReaderEvent.ConfirmExternalLink(uri))
    }

    fun openExternalLinkConfirmed(uri: String) {
        val context = getApplication<Application>()
        val intent = android.content.Intent(android.content.Intent.ACTION_VIEW, Uri.parse(uri)).addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK)
        try {
            context.startActivity(intent)
        } catch (e: Exception) {
            _events.trySend(ReaderEvent.Notify("No app can open this link"))
        }
    }

    fun toggleBookmark(pageIndex: Int = _state.value.currentPage) {
        viewModelScope.launch {
            graph.study.toggleBookmark(documentId, pageIndex.coerceIn(0, (pageSizes.size - 1).coerceAtLeast(0)))
        }
    }

    fun toggleImportantPage(pageIndex: Int = _state.value.currentPage) {
        viewModelScope.launch {
            graph.study.toggleBookmark(documentId, pageIndex.coerceIn(0, (pageSizes.size - 1).coerceAtLeast(0)), kind = BookmarkKind.IMPORTANT_PAGE)
        }
    }

    fun removeBookmark(id: String) {
        viewModelScope.launch { graph.study.removeBookmark(id) }
    }

    fun onSearchQueryChanged(query: String) {
        searchJob?.cancel()
        val q = query.trim()
        if (q.isEmpty()) {
            _state.update { it.copy(search = SearchUiState()) }
            return
        }
        // Do not touch ReaderUiState here: doing so recomposed the entire reader screen on every
        // keystroke. The search sheet owns local text and only publishes state once scanning starts.
        searchJob = viewModelScope.launch {
            delay(260)
            runSearch(q)
        }
    }

    fun submitSearch(query: String? = null) {
        val q = (query ?: _state.value.search.query).trim()
        if (q.isEmpty()) return
        searchJob?.cancel()
        searchJob = viewModelScope.launch { runSearch(q) }
    }

    fun clearSearch() {
        searchJob?.cancel()
        _state.update { it.copy(search = SearchUiState()) }
    }

    private suspend fun runSearch(query: String) {
        val current = session ?: return
        val total = pageSizes.size
        _state.update { it.copy(search = it.search.copy(query = query, searching = true, searched = false, results = emptyList(), progressPages = 0, totalPages = total)) }
        val hits = ArrayList<PdfSearchHit>()
        var pagesDone = 0
        for (p in 0 until total) {
            currentCoroutineContext().ensureActive()
            if (session !== current) return
            val pageHits = runCatching { current.searchPage(p, query, limit = 40) }.getOrDefault(emptyList())
            if (pageHits.isNotEmpty()) {
                hits.addAll(pageHits)
                if (hits.size >= MAX_SEARCH_RESULTS) break
            }
            pagesDone = p + 1
            if (p % 8 == 0) _state.update { it.copy(search = it.search.copy(progressPages = pagesDone)) }
        }
        if (pagesDone >= total && hits.size < MAX_SEARCH_RESULTS) {
            val ocrHits = runCatching { graph.study.searchOcr(documentId, query, MAX_SEARCH_RESULTS - hits.size) }.getOrDefault(emptyList())
            hits.addAll(ocrHits)
        }
        if (session === current) {
            hits.sortWith(compareBy<PdfSearchHit> { it.pageIndex }.thenBy { it.startChar })
            _state.update { it.copy(search = SearchUiState(query = query, results = hits.take(MAX_SEARCH_RESULTS), searching = false, searched = true, progressPages = pagesDone, totalPages = total)) }
        }
    }

    // ---------------------------------------------------------------------------------------
    // Persistence queue, drafts and history durability
    // ---------------------------------------------------------------------------------------

    private fun enqueueMutation(mutation: AnnotationMutation) {
        draftDirty = true
        synchronized(queueLock) {
            mutationSeq++
            if (!needsResync) {
                if (pendingQueue.size >= MAX_PENDING_QUEUE) {
                    // Switch to a full-snapshot resync on the next consumer pass. The snapshot is
                    // captured inside the consumer under queueLock, after all queued changes were
                    // already published to latestSnapshot.
                    pendingQueue.clear()
                    needsResync = true
                } else {
                    pendingQueue.addLast(mutation)
                }
            }
            _state.update { it.copy(saveState = PersistenceUiState.SAVING, saveError = null) }
        }
        queueSignal.trySend(Unit)
    }

    private data class QueueOp(val mutation: AnnotationMutation?, val snapshot: List<Annotation>?)

    private fun startPersistenceConsumer() {
        persistenceScope.launch {
            for (signal in queueSignal) {
                while (true) {
                    val op: QueueOp? = synchronized(queueLock) {
                        val picked = if (needsResync) {
                            needsResync = false
                            pendingQueue.clear()
                            QueueOp(null, latestSnapshot)
                        } else {
                            pendingQueue.removeFirstOrNull()?.let { QueueOp(it, null) }
                        }
                        inFlight = picked != null
                        picked
                    }
                    if (op == null) break
                    val ok = saveOpWithRetry(op)
                    synchronized(queueLock) {
                        inFlight = false
                        if (ok) {
                            if (pendingQueue.isEmpty() && !needsResync) {
                                _state.update { it.copy(saveState = PersistenceUiState.SAVED, saveError = null) }
                            }
                        } else {
                            // Preserve order: requeue a failed mutation at the front. For a failed
                            // snapshot, retry with a fresh full snapshot next time.
                            if (op.mutation != null) {
                                pendingQueue.addFirst(op.mutation)
                            } else {
                                needsResync = true
                            }
                            _state.update {
                                it.copy(
                                    saveState = PersistenceUiState.ERROR,
                                    saveError = "Could not save annotations. Tap the indicator to retry.",
                                )
                            }
                        }
                    }
                    if (!ok) break
                }
            }
        }
    }

    private suspend fun saveOpWithRetry(op: QueueOp): Boolean {
        var lastError: Exception? = null
        repeat(2) { attempt ->
            try {
                persistenceMutex.withLock {
                    if (document == null) return false
                    if (op.mutation == null) {
                        val snapshot = op.snapshot ?: latestSnapshot
                        val diff = graph.annotationStore.diffSnapshot(documentId, snapshot)
                        if (diff.removedIds.isNotEmpty() || diff.upserted.isNotEmpty()) {
                            graph.annotationStore.saveMutation(documentId, diff)
                        }
                    } else {
                        graph.annotationStore.saveMutation(documentId, op.mutation)
                    }
                }
                return true
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                lastError = e
                if (attempt == 0) delay(350)
            }
        }
        _state.update { it.copy(saveError = lastError?.message ?: "Storage error") }
        return false
    }

    fun retrySave() {
        synchronized(queueLock) {
            needsResync = true
            pendingQueue.clear()
            _state.update { it.copy(saveState = PersistenceUiState.SAVING, saveError = null) }
        }
        queueSignal.trySend(Unit)
    }

    private fun startDraftLoop() {
        viewModelScope.launch {
            while (isActive) {
                delay(1200)
                // While a stroke is actively being written, keep recovery snapshots but avoid
                // encoding/fsyncing the whole document every second in the background.
                if (activePreview != null) delay(1800)
                draftMutex.withLock {
                    if (draftDirty && document != null && session != null) {
                        val doc = document ?: return@withLock
                        val snapshot = doc.all()
                        val preview = activePreview?.takeIf { it.id == PREVIEW_ID }
                        draftDirty = false
                        val draft = AnnotationDraft(
                            documentId,
                            System.currentTimeMillis(),
                            if (preview != null) snapshot + preview else snapshot,
                        )
                        val ok = graph.draftStore.save(draft)
                        if (!ok) draftDirty = true
                    }
                }
            }
        }
    }

    private fun isPersistenceIdle(): Boolean = synchronized(queueLock) {
        !inFlight && pendingQueue.isEmpty() && !needsResync && !consumerStopped
    }

    private suspend fun awaitPending(maxMs: Long = 4000): Boolean {
        val start = System.currentTimeMillis()
        while (System.currentTimeMillis() - start < maxMs) {
            if (isPersistenceIdle()) return true
            delay(25)
        }
        return isPersistenceIdle()
    }

    /** Flushes the pending annotation queue and writes/deletes the crash-recovery draft. Safe from onStop. */
    suspend fun flushPending(timeoutMs: Long = 4000): Boolean {
        flushStyles()
        val doc = document ?: return true
        runCatching { graph.documents.saveProgress(documentId, latestPage, latestFraction, latestProgress) }
        if (!isPersistenceIdle()) queueSignal.trySend(Unit)
        val ok = withContext(Dispatchers.IO) { awaitPending(timeoutMs) }
        draftMutex.withLock {
            val preview = activePreview
            val idleSeq = synchronized(queueLock) {
                if (!inFlight && pendingQueue.isEmpty() && !needsResync && !consumerStopped) mutationSeq else -1L
            }
            if (ok && idleSeq >= 0L && preview == null) {
                // Queue is fully committed; remove the crash-recovery draft only on a clean flush.
                runCatching { graph.draftStore.delete(documentId) }
                val changedDuringDelete = synchronized(queueLock) { mutationSeq != idleSeq }
                draftDirty = changedDuringDelete
            } else if (document === doc) {
                val snapshot = doc.all()
                draftDirty = false
                val saved = runCatching {
                    graph.draftStore.save(
                        AnnotationDraft(
                            documentId,
                            System.currentTimeMillis(),
                            if (preview != null) snapshot + preview else snapshot,
                        ),
                    )
                }.getOrDefault(false)
                if (!saved) draftDirty = true
            }
        }
        return ok
    }

    fun dropCorruptAnnotations() {
        val ids = corruptIds
        if (ids.isEmpty()) return
        viewModelScope.launch {
            graph.annotationStore.dropCorrupt(documentId, ids)
            corruptIds = emptyList()
            _state.update { it.copy(corruptAnnotationIds = emptyList()) }
        }
    }

    // ---------------------------------------------------------------------------------------
    // Study session tracking
    // ---------------------------------------------------------------------------------------

    private fun startStudySession() {
        studySessionId?.let { old -> viewModelScope.launch { checkpointSession(old, active = false) } }
        studyStartedAt = System.currentTimeMillis()
        pagesVisited = hashSetOf(_state.value.currentPage)
        viewModelScope.launch {
            val id = graph.study.startStudySession(documentId, studyStartedAt)
            studySessionId = id
        }
    }

    private fun startStudyLoop() {
        viewModelScope.launch {
            while (isActive) {
                delay(30_000)
                val id = studySessionId ?: continue
                checkpointSession(id, active = true)
            }
        }
    }

    private suspend fun checkpointSession(id: String, active: Boolean) {
        withContext(Dispatchers.IO) {
            runCatching { graph.study.checkpointStudySession(id, studyStartedAt, pagesVisited.size, active) }
        }
    }

    // ---------------------------------------------------------------------------------------
    // Exports
    // ---------------------------------------------------------------------------------------

    fun exportFlattened(uri: Uri) {
        runExport {
            val doc = _state.value.document ?: error("Document not loaded")
            val snapshot = latestSnapshot.groupBy { it.pageIndex }
            graph.exports.exportFlattened(doc, snapshot, uri, sessionPassword)
        }
    }

    fun exportText(uri: Uri) {
        runExport {
            val doc = _state.value.document ?: error("Document not loaded")
            graph.exports.exportText(doc, uri, sessionPassword)
        }
    }

    fun exportImagesZip(uri: Uri) {
        runExport {
            val doc = _state.value.document ?: error("Document not loaded")
            graph.exports.exportImagesZip(doc, uri, sessionPassword)
        }
    }

    fun exportSearchable(uri: Uri) {
        runExport {
            val doc = _state.value.document ?: error("Document not loaded")
            val ocr = _state.value.ocrPages.associateBy { it.pageIndex }
            if (ocr.isEmpty()) throw PdfEditException("OCR has not been run on this document yet")
            graph.exports.exportSearchable(doc, ocr, uri, sessionPassword, latestSnapshot.groupBy { it.pageIndex })
        }
    }

    fun exportProjectPackage(uri: Uri, includeDocuments: Boolean = false) {
        runExport {
            val history = graph.backup.writeManualBackupToUri(
                uri = uri,
                passphrase = null,
                includeDocuments = includeDocuments,
                note = if (includeDocuments) "Project package exported from reader (with managed PDFs)" else "Project package exported from reader",
            )
            ExportOutcome(dev.pumpkinlabs.pulp.core.common.export.ExportKind.PULP_PROJECT, _state.value.pageCount, warnings = emptyList(), byteCount = history.sizeBytes)
        }
    }

    private fun runExport(block: suspend () -> ExportOutcome) {
        if (_state.value.exporting) return
        viewModelScope.launch {
            _state.update { it.copy(exporting = true) }
            try {
                withContext(Dispatchers.IO) { awaitPending(4000) }
                val outcome = withContext(Dispatchers.IO) { block() }
                _state.update { it.copy(exporting = false) }
                _events.trySend(ReaderEvent.ExportFinished(outcome))
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _state.update { it.copy(exporting = false) }
                _events.trySend(ReaderEvent.ExportFailed(e.message ?: "Export failed"))
            }
        }
    }

    // ---------------------------------------------------------------------------------------
    // Lifecycle
    // ---------------------------------------------------------------------------------------

    override fun onCleared() {
        super.onCleared()
        searchJob?.cancel()
        progressSaveJob?.cancel()
        zoomReportJob?.cancel()
        stylePersistJob?.cancel()
        linkJobs.values.forEach { it.cancel() }
        pendingSpeech = null
        tts?.let { engine -> runCatching { engine.stop(); engine.shutdown() } }
        tts = null
        val docRef = document
        val sess = session
        val page = latestPage
        val fraction = latestFraction
        val progress = latestProgress
        val draftWasDirty = draftDirty
        val styleDirtyAtClear = styleDirty
        val styleVersion = stylePersistVersion
        val styles = toolStyles
        val recent = recentColors
        val favorites = favoriteColors
        val lastTool = lastDrawingTool.name
        val studyId = studySessionId
        val studyStart = studyStartedAt
        val visited = pagesVisited.size

        // Never block the main thread here. Cleanup runs on the process-wide IO scope: persist
        // preferences, write/recover the draft, drain the annotation queue, then close the native
        // session off the main thread. The draft remains the safety net if the drain times out.
        graph.appScope.launch {
            try {
                if (styleDirtyAtClear) {
                    runCatching {
                        graph.settings.update { prefs ->
                            prefs.copy(
                                toolStyles = styles,
                                recentColors = recent,
                                favoriteColors = favorites,
                                reader = prefs.reader.copy(lastDrawingTool = lastTool),
                            )
                        }
                    }
                    if (styleVersion == stylePersistVersion) styleDirty = false
                }
                withTimeoutOrNull(6000) {
                    if (docRef != null) {
                        draftMutex.withLock {
                            if (draftWasDirty) {
                                val snapshot = docRef.all()
                                val preview = activePreview
                                runCatching {
                                    graph.draftStore.save(
                                        AnnotationDraft(
                                            documentId,
                                            System.currentTimeMillis(),
                                            if (preview != null) snapshot + preview else snapshot,
                                        ),
                                    )
                                }
                            }
                        }
                        queueSignal.trySend(Unit)
                        val saved = withContext(Dispatchers.IO) { awaitPending(2500) }
                        draftMutex.withLock {
                            if (saved && activePreview == null) {
                                runCatching { graph.draftStore.delete(documentId) }
                            } else {
                                val snapshot = docRef.all()
                                val preview = activePreview
                                runCatching {
                                    graph.draftStore.save(
                                        AnnotationDraft(
                                            documentId,
                                            System.currentTimeMillis(),
                                            if (preview != null) snapshot + preview else snapshot,
                                        ),
                                    )
                                }
                            }
                        }
                        runCatching { graph.documents.saveProgress(documentId, page, fraction, progress) }
                        if (studyId != null) {
                            runCatching { graph.study.checkpointStudySession(studyId, studyStart, visited, active = false) }
                        }
                    }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (_: Throwable) {
                // Best-effort cleanup; the crash-recovery draft remains if anything failed.
            } finally {
                runCatching { sess?.close() }
                persistenceScope.cancel()
                session = null
                _session.value = null
                document = null
            }
        }
    }

    companion object {
        private const val PREVIEW_ID = "__pulp_preview__"
        private const val MAX_PENDING_QUEUE = 64
        private const val MAX_SEARCH_RESULTS = 300

        fun factory(application: Application, documentId: String, initialPage: Int? = null): ViewModelProvider.Factory =
            object : ViewModelProvider.Factory {
                @Suppress("UNCHECKED_CAST")
                override fun <T : ViewModel> create(modelClass: Class<T>): T = ReaderViewModel(application, documentId, initialPage) as T
            }
    }
}

/** Small factory helpers so the ViewModel does not need to repeat StrokePoint construction. */
private object StrokePointFactory {
    fun of(x: Float, y: Float) = dev.pumpkinlabs.pulp.core.common.model.StrokePoint(x, y)
}
