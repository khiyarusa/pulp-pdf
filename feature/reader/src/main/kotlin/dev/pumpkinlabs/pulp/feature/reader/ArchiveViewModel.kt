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
import dev.pumpkinlabs.pulp.core.data.ImportOutcome
import dev.pumpkinlabs.pulp.core.data.PulpGraph
import dev.pumpkinlabs.pulp.core.data.ReaderThemeName
import dev.pumpkinlabs.pulp.core.data.ReflowFormats
import dev.pumpkinlabs.pulp.core.rust.PulpCore
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** One archive entry as shown by the archive browser. */
data class ArchiveEntryUi(
    val index: Int,
    val name: String,
    val size: Long,
    val isDir: Boolean,
    val encrypted: Boolean,
)

/** One visible row of the archive browser: a folder or a file. */
sealed interface ArchiveRow {
    data class Folder(val name: String, val path: String) : ArchiveRow
    data class File(val entry: ArchiveEntryUi) : ArchiveRow
}

data class ArchiveUiState(
    val loading: Boolean = true,
    val document: DocumentSummary? = null,
    val format: String = "",
    val entries: List<ArchiveEntryUi> = emptyList(),
    val path: String = "",
    val rows: List<ArchiveRow> = emptyList(),
    val opening: Boolean = false,
    val openFailed: Boolean = false,
    val opened: DocumentSummary? = null,
    val readingTheme: ReaderThemeName = ReaderThemeName.PAPER,
    val language: AppLanguage = AppLanguage.FA,
    val error: ReflowError? = null,
) {
    val fileCount: Int get() = entries.count { !it.isDir }
}

/**
 * Drives the archive browser (ZIP, 7z, RAR, TAR, GZIP): lists entries safely in Rust, navigates
 * folders and opens a document inside the archive by importing it into the library.
 */
class ArchiveViewModel(application: Application, private val documentId: String) : ViewModel() {
    private val graph = PulpGraph.get(application)
    private val store = graph.store
    private val _state = MutableStateFlow(ArchiveUiState())
    val state: StateFlow<ArchiveUiState> = _state.asStateFlow()
    private var archiveBytes: ByteArray? = null
    private var formatId: String = "zip"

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
        formatId = ReflowFormats.formatIdFor(document.mimeType)
        val started = SystemClock.uptimeMillis()
        val listing = withContext(Dispatchers.Default) { PulpCore.listArchive(bytes, formatId) }
        val archive = listing.getOrNull()
        if (archive == null) {
            val message = listing.exceptionOrNull()?.message.orEmpty()
            val error = when {
                message.contains("password", ignoreCase = true) -> ReflowError.UNSUPPORTED
                message.contains("unsafe", ignoreCase = true) -> ReflowError.CORRUPT
                message.contains("safety limit", ignoreCase = true) -> ReflowError.TOO_LARGE
                else -> ReflowError.CORRUPT
            }
            _state.value = _state.value.copy(loading = false, document = document, error = error)
            return
        }
        val entries = archive.entries.map {
            ArchiveEntryUi(
                index = it.index.toInt(),
                name = it.name,
                size = it.size.toLong(),
                isDir = it.isDir,
                encrypted = it.encrypted,
            )
        }
        archiveBytes = bytes
        val elapsed = (SystemClock.uptimeMillis() - started).toInt()
        Log.i("PulpMedia", "archive_open format=$formatId entries=${entries.size} open_ms=$elapsed")
        _state.value = _state.value.copy(
            loading = false,
            document = document,
            format = archive.format,
            entries = entries,
            path = "",
            rows = rowsFor(entries, ""),
            error = null,
        )
        store.touchOpened(documentId)
    }

    fun openFolder(path: String) {
        _state.value = _state.value.copy(path = path, rows = rowsFor(_state.value.entries, path), openFailed = false)
    }

    fun goUp() {
        val current = _state.value.path
        if (current.isEmpty()) return
        val parent = current.substringBeforeLast('/', "")
        openFolder(parent)
    }

    fun openEntry(entry: ArchiveEntryUi) {
        val bytes = archiveBytes ?: return
        if (_state.value.opening) return
        viewModelScope.launch {
            _state.value = _state.value.copy(opening = true, openFailed = false)
            val data = withContext(Dispatchers.IO) {
                PulpCore.extractArchiveEntry(bytes, formatId, entry.index).getOrNull()
            }
            if (data == null) {
                _state.value = _state.value.copy(opening = false, openFailed = true)
                return@launch
            }
            val name = entry.name.substringAfterLast('/').ifBlank { entry.name }
            val outcome = store.importFromBytes(name, data)
            if (outcome is ImportOutcome.Imported) {
                _state.value = _state.value.copy(opening = false, openFailed = false, opened = outcome.document)
            } else {
                _state.value = _state.value.copy(opening = false, openFailed = true)
            }
        }
    }

    fun consumeOpened() {
        _state.value = _state.value.copy(opened = null)
    }

    fun retry() {
        viewModelScope.launch { load() }
    }

    private fun rowsFor(entries: List<ArchiveEntryUi>, path: String): List<ArchiveRow> {
        val prefix = if (path.isEmpty()) "" else "$path/"
        val folders = LinkedHashMap<String, String>()
        val files = ArrayList<ArchiveRow.File>()
        for (entry in entries) {
            if (!entry.name.startsWith(prefix)) continue
            val rest = entry.name.removePrefix(prefix)
            if (rest.isEmpty()) continue
            val slash = rest.indexOf('/')
            if (entry.isDir && slash < 0) {
                folders[rest] = prefix + rest
            } else if (slash >= 0) {
                val folder = rest.substring(0, slash)
                folders[folder] = prefix + folder
            } else {
                files.add(ArchiveRow.File(entry))
            }
        }
        val folderRows = folders.entries
            .sortedWith { a, b -> compareNatural(a.key, b.key) }
            .map { ArchiveRow.Folder(it.key, it.value) }
        val fileRows = files.sortedWith { a, b ->
            compareNatural(a.entry.name.substringAfterLast('/'), b.entry.name.substringAfterLast('/'))
        }
        return folderRows + fileRows
    }

    companion object {
        fun factory(documentId: String) = viewModelFactory {
            initializer {
                val app = this[ViewModelProvider.AndroidViewModelFactory.APPLICATION_KEY] as Application
                ArchiveViewModel(app, documentId)
            }
        }
    }
}
