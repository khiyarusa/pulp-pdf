package dev.pumpkinlabs.pulp.feature.reader

import android.app.Application
import android.graphics.Bitmap
import android.graphics.drawable.Drawable
import android.os.Build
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
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

data class ImageUiState(
    val loading: Boolean = true,
    val document: DocumentSummary? = null,
    val bitmap: Bitmap? = null,
    val animated: Drawable? = null,
    val pixelWidth: Int = 0,
    val pixelHeight: Int = 0,
    val readingTheme: ReaderThemeName = ReaderThemeName.PAPER,
    val language: AppLanguage = AppLanguage.FA,
    val error: ReflowError? = null,
)

/** Loads one still or animated image from managed storage for the image viewer. */
class ImageViewModel(application: Application, private val documentId: String) : ViewModel() {
    private val graph = PulpGraph.get(application)
    private val store = graph.store
    private val _state = MutableStateFlow(ImageUiState())
    val state: StateFlow<ImageUiState> = _state.asStateFlow()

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
        val animated = if (
            (formatId == "gif" || formatId == "webp") &&
            Build.VERSION.SDK_INT >= Build.VERSION_CODES.P
        ) {
            withContext(Dispatchers.Default) { decodeAnimatedOrNull(bytes) }
        } else {
            null
        }
        if (animated != null) {
            val elapsed = (SystemClock.uptimeMillis() - started).toInt()
            val drawable: Drawable = animated
            val width = drawable.intrinsicWidth.coerceAtLeast(0)
            val height = drawable.intrinsicHeight.coerceAtLeast(0)
            Log.i(
                "PulpMedia",
                "image_open format=$formatId animated=true width=$width height=$height open_ms=$elapsed",
            )
            _state.value = _state.value.copy(
                loading = false,
                document = document,
                animated = animated,
                pixelWidth = width,
                pixelHeight = height,
                error = null,
            )
            store.touchOpened(documentId)
            return
        }
        val size = withContext(Dispatchers.Default) { imagePixelSize(bytes) }
        val bitmap = withContext(Dispatchers.Default) { decodeBitmapSampled(bytes, 1440, 1440) }
        if (bitmap == null || size == null) {
            _state.value = _state.value.copy(loading = false, document = document, error = ReflowError.CORRUPT)
            return
        }
        val elapsed = (SystemClock.uptimeMillis() - started).toInt()
        Log.i(
            "PulpMedia",
            "image_open format=$formatId animated=false width=${size.first} height=${size.second} open_ms=$elapsed",
        )
        _state.value = _state.value.copy(
            loading = false,
            document = document,
            bitmap = bitmap,
            pixelWidth = size.first,
            pixelHeight = size.second,
            error = null,
        )
        store.touchOpened(documentId)
    }

    fun retry() {
        viewModelScope.launch { load() }
    }

    override fun onCleared() {
        _state.value.bitmap?.let { if (!it.isRecycled) it.recycle() }
        super.onCleared()
    }

    companion object {
        fun factory(documentId: String) = viewModelFactory {
            initializer {
                val app = this[ViewModelProvider.AndroidViewModelFactory.APPLICATION_KEY] as Application
                ImageViewModel(app, documentId)
            }
        }
    }
}
