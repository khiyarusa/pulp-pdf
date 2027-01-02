package dev.pumpkinlabs.pulp.feature.reader

import android.app.Application
import android.media.AudioAttributes
import android.media.MediaPlayer
import android.os.SystemClock
import android.util.Log
import android.view.Surface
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
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

data class MediaUiState(
    val loading: Boolean = true,
    val document: DocumentSummary? = null,
    val isVideo: Boolean = false,
    val prepared: Boolean = false,
    val playing: Boolean = false,
    val positionMs: Int = 0,
    val durationMs: Int = 0,
    val cues: List<SubtitleCueRecord> = emptyList(),
    val subtitleName: String? = null,
    val showSubtitles: Boolean = true,
    val bookmarks: List<Int> = emptyList(),
    val readingTheme: ReaderThemeName = ReaderThemeName.PAPER,
    val language: AppLanguage = AppLanguage.FA,
    val error: ReflowError? = null,
) {
    /** Cue shown over the media at the current position, or null when subtitles are off. */
    val activeCue: SubtitleCueRecord?
        get() = if (!showSubtitles) {
            null
        } else {
            val position = positionMs.toLong()
            cues.firstOrNull { position >= it.startMs.toLong() && position < it.endMs.toLong() }
        }

    val bookmarkedNow: Boolean get() = bookmarks.contains(positionMs / 1000)
}

/**
 * Drives the media player for audio and video documents: prepares the platform player off the
 * main thread, restores the saved position, overlays sidecar subtitles parsed in Rust, keeps
 * timed bookmarks and stores progress back into the library.
 */
class MediaViewModel(application: Application, private val documentId: String) : ViewModel() {
    private val graph = PulpGraph.get(application)
    private val store = graph.store
    private val _state = MutableStateFlow(MediaUiState())
    val state: StateFlow<MediaUiState> = _state.asStateFlow()
    private var player: MediaPlayer? = null
    private var surface: Surface? = null
    private var hasSurface: Boolean = false
    private var formatId: String = "wav"
    private var startedAt: Long = 0L
    private var progressJob: Job? = null
    private var tickJob: Job? = null

    init {
        viewModelScope.launch {
            graph.settings.settings.collect { settings ->
                _state.value = _state.value.copy(
                    language = settings.language,
                    readingTheme = settings.readerTheme,
                )
            }
        }
        viewModelScope.launch {
            store.observeBookmarks(documentId).collect { list ->
                _state.value = _state.value.copy(bookmarks = list.map { it.pageIndex }.distinct().sorted())
            }
        }
        viewModelScope.launch { load() }
    }

    private suspend fun load() {
        releasePlayer()
        _state.value = _state.value.copy(loading = true, error = null, prepared = false, playing = false)
        val document = store.getDocument(documentId)
        if (document == null) {
            _state.value = _state.value.copy(loading = false, error = ReflowError.NOT_FOUND)
            return
        }
        val path = document.localPath
        if (path.isNullOrBlank()) {
            _state.value = _state.value.copy(loading = false, document = document, error = ReflowError.NOT_FOUND)
            return
        }
        formatId = ReflowFormats.formatIdFor(document.mimeType)
        val isVideo = formatId in ReflowFormats.videoIds
        startedAt = SystemClock.uptimeMillis()
        val (subtitleName, cues) = withContext(Dispatchers.Default) { loadSidecarCues(document) }
        _state.value = _state.value.copy(
            loading = false,
            document = document,
            isVideo = isVideo,
            cues = cues,
            subtitleName = subtitleName,
            error = null,
        )
        store.touchOpened(documentId)
        createPlayer(path, isVideo)
    }

    private suspend fun loadSidecarCues(document: DocumentSummary): Pair<String?, List<SubtitleCueRecord>> {
        val sidecar = store.findSidecarSubtitle(document) ?: return null to emptyList()
        val bytes = store.readBytes(sidecar) ?: return null to emptyList()
        val format = ReflowFormats.formatIdFor(sidecar.mimeType)
        val cues = withContext(Dispatchers.Default) {
            PulpCore.parseSubtitle(bytes, format).getOrNull()?.cues
        }.orEmpty()
        return sidecar.title to cues
    }

    private fun createPlayer(path: String, isVideo: Boolean) {
        val created = MediaPlayer()
        try {
            created.setAudioAttributes(
                AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_MEDIA)
                    .setContentType(
                        if (isVideo) AudioAttributes.CONTENT_TYPE_MOVIE else AudioAttributes.CONTENT_TYPE_MUSIC,
                    )
                    .build(),
            )
            created.setDataSource(path)
            created.setOnPreparedListener { ready ->
                if (player !== ready) return@setOnPreparedListener
                val duration = ready.duration.coerceAtLeast(0)
                val resumeSeconds = _state.value.document?.lastPage ?: 0
                if (resumeSeconds > 0 && resumeSeconds * 1000L < duration) {
                    runCatching { ready.seekTo(resumeSeconds * 1000) }
                }
                surface?.let { target -> runCatching { ready.setSurface(target) } }
                val position = runCatching { ready.currentPosition }.getOrDefault(0)
                _state.value = _state.value.copy(
                    prepared = true,
                    durationMs = duration,
                    positionMs = position.coerceAtLeast(0),
                )
                val elapsed = (SystemClock.uptimeMillis() - startedAt).toInt()
                Log.i(
                    "PulpMedia",
                    "media_open format=$formatId video=$isVideo duration_ms=$duration cues=${_state.value.cues.size} open_ms=$elapsed",
                )
            }
            created.setOnCompletionListener { done ->
                if (player !== done) return@setOnCompletionListener
                tickJob?.cancel()
                val duration = done.duration.coerceAtLeast(0)
                _state.value = _state.value.copy(playing = false, positionMs = duration)
                persistProgress(duration)
            }
            created.setOnErrorListener { failed, _, _ ->
                if (player === failed) {
                    tickJob?.cancel()
                    _state.value = _state.value.copy(playing = false, prepared = false, error = ReflowError.CORRUPT)
                }
                true
            }
            created.prepareAsync()
            player = created
        } catch (_: Exception) {
            runCatching { created.release() }
            _state.value = _state.value.copy(error = ReflowError.CORRUPT)
        }
    }

    /** Attaches the video output surface once the SurfaceView is ready. */
    fun attachSurface(target: Surface) {
        surface = target
        hasSurface = true
        val current = player ?: return
        if (_state.value.prepared) runCatching { current.setSurface(target) }
    }

    /** Detaches the surface when the SurfaceView is destroyed, pausing playback first. */
    fun detachSurface() {
        hasSurface = false
        surface = null
        val current = player ?: return
        pause()
        runCatching { current.setSurface(null) }
    }

    fun togglePlay() {
        val current = player ?: return
        if (!_state.value.prepared) return
        if (_state.value.playing) {
            pause()
            return
        }
        if (_state.value.isVideo && !hasSurface) return
        runCatching { current.start() }
        _state.value = _state.value.copy(playing = true)
        startTicker()
    }

    fun pause() {
        val current = player ?: return
        if (!_state.value.playing) return
        runCatching { if (current.isPlaying) current.pause() }
        tickJob?.cancel()
        val position = runCatching { current.currentPosition }.getOrDefault(_state.value.positionMs)
        _state.value = _state.value.copy(playing = false, positionMs = position.coerceAtLeast(0))
        persistProgress(position.coerceAtLeast(0))
    }

    fun seekTo(milliseconds: Int) {
        val current = player ?: return
        if (!_state.value.prepared) return
        val duration = _state.value.durationMs.coerceAtLeast(0)
        val clamped = milliseconds.coerceIn(0, duration)
        runCatching { current.seekTo(clamped) }
        _state.value = _state.value.copy(positionMs = clamped)
        persistProgress(clamped)
    }

    fun seekToSeconds(seconds: Int) {
        seekTo(seconds * 1000)
    }

    fun toggleSubtitles() {
        _state.value = _state.value.copy(showSubtitles = !_state.value.showSubtitles)
    }

    fun toggleBookmark() {
        val second = (_state.value.positionMs / 1000).coerceAtLeast(0)
        viewModelScope.launch { store.toggleMediaBookmark(documentId, second) }
    }

    fun retry() {
        viewModelScope.launch { load() }
    }

    private fun startTicker() {
        tickJob?.cancel()
        tickJob = viewModelScope.launch {
            while (_state.value.playing) {
                val current = player ?: break
                val position = runCatching { current.currentPosition }.getOrNull()
                if (position != null && position >= 0) {
                    _state.value = _state.value.copy(positionMs = position)
                }
                delay(200)
            }
        }
    }

    private fun persistProgress(positionMs: Int) {
        val duration = _state.value.durationMs
        progressJob?.cancel()
        progressJob = viewModelScope.launch {
            delay(250)
            val fraction = if (duration > 0) (positionMs.toFloat() / duration).coerceIn(0f, 1f) else 0f
            store.saveProgress(documentId, (positionMs / 1000).coerceAtLeast(0), 0f, fraction)
        }
    }

    private fun releasePlayer() {
        tickJob?.cancel()
        progressJob?.cancel()
        val current = player ?: return
        player = null
        runCatching { current.setSurface(null) }
        runCatching { if (current.isPlaying) current.stop() }
        runCatching { current.reset() }
        runCatching { current.release() }
    }

    override fun onCleared() {
        releasePlayer()
        super.onCleared()
    }

    companion object {
        fun factory(documentId: String) = viewModelFactory {
            initializer {
                val app = this[ViewModelProvider.AndroidViewModelFactory.APPLICATION_KEY] as Application
                MediaViewModel(app, documentId)
            }
        }
    }
}
