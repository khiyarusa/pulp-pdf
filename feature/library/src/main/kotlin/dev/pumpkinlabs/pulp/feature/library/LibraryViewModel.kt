package dev.pumpkinlabs.pulp.feature.library

import android.app.Application
import android.net.Uri
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import dev.pumpkinlabs.pulp.core.common.model.CollectionSummary
import dev.pumpkinlabs.pulp.core.common.model.DocumentMode
import dev.pumpkinlabs.pulp.core.common.model.DocumentSort
import dev.pumpkinlabs.pulp.core.common.model.DocumentSummary
import dev.pumpkinlabs.pulp.core.common.model.OpenErrorKind
import dev.pumpkinlabs.pulp.core.common.model.ReadingStatus
import androidx.compose.runtime.Immutable
import dev.pumpkinlabs.pulp.core.data.PulpGraph
import dev.pumpkinlabs.pulp.core.data.data.DocumentImportException
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

enum class LibraryTab { ALL, RECENT, COLLECTIONS }

data class PendingImport(
    val uri: Uri,
    val mode: DocumentMode,
    val displayName: String? = null,
    val wrongPassword: Boolean = false,
)

sealed interface LibraryEvent {
    data class OpenDocument(val documentId: String) : LibraryEvent
    data class Notify(val message: String) : LibraryEvent
}

@Immutable
data class LibraryUiState(
    val allDocuments: List<DocumentSummary> = emptyList(),
    val recent: List<DocumentSummary> = emptyList(),
    val collections: List<CollectionSummary> = emptyList(),
    val deleted: List<DocumentSummary> = emptyList(),
    val visible: List<DocumentSummary> = emptyList(),
    val query: String = "",
    val sort: DocumentSort = DocumentSort.RECENT,
    val tagFilter: String? = null,
    val favoriteOnly: Boolean = false,
    val statusFilter: ReadingStatus? = null,
    val collectionFilter: String? = null,
    val selectionMode: Boolean = false,
    val selectedIds: Set<String> = emptySet(),
    val loading: Boolean = true,
    val importing: Boolean = false,
    val pendingImport: PendingImport? = null,
    val allTags: List<String> = emptyList(),
    val viewMode: String = "grid",
) {
    val activeCollection: CollectionSummary? get() = collections.firstOrNull { it.id == collectionFilter }
}

class LibraryViewModel(application: Application) : AndroidViewModel(application) {
    private val graph = PulpGraph.get(application)
    private val _state = MutableStateFlow(LibraryUiState())
    val state: StateFlow<LibraryUiState> = _state.asStateFlow()

    private val _events = Channel<LibraryEvent>(Channel.BUFFERED)
    val events: Flow<LibraryEvent> = _events.receiveAsFlow()

    init {
        viewModelScope.launch {
            graph.documents.observeActive().collect { docs ->
                _state.update { s ->
                    val tag = s.tagFilter
                    val nextTag = if (tag != null && docs.none { tag in it.tags }) null else tag
                    recompute(s.copy(allDocuments = docs, loading = false, tagFilter = nextTag))
                }
            }
        }
        viewModelScope.launch {
            graph.documents.observeRecent().collect { recent ->
                _state.update { it.copy(recent = recent, loading = false) }
            }
        }
        viewModelScope.launch {
            graph.documents.observeCollections().collect { collections ->
                _state.update { s ->
                    val filter = s.collectionFilter?.takeIf { id -> collections.any { it.id == id } }
                    recompute(s.copy(collections = collections, collectionFilter = filter))
                }
            }
        }
        viewModelScope.launch {
            graph.documents.observeDeleted().collect { deleted ->
                _state.update { it.copy(deleted = deleted) }
            }
        }
        viewModelScope.launch {
            graph.settings.preferences.collect { prefs ->
                val sort = runCatching { DocumentSort.valueOf(prefs.librarySort) }.getOrDefault(DocumentSort.RECENT)
                val viewMode = if (prefs.libraryViewMode == "list") "list" else "grid"
                _state.update { s ->
                    if (s.sort == sort && s.viewMode == viewMode) s else recompute(s.copy(sort = sort, viewMode = viewMode))
                }
            }
        }
    }

    private fun recompute(s: LibraryUiState): LibraryUiState {
        val q = s.query.trim()
        val filtered = s.allDocuments.asSequence()
            .filter { d ->
                s.collectionFilter == null || d.collectionId == s.collectionFilter
            }
            .filter { d -> s.tagFilter == null || s.tagFilter in d.tags }
            .filter { d -> !s.favoriteOnly || d.favorite }
            .filter { d -> s.statusFilter == null || d.readingStatus == s.statusFilter }
            .filter { d ->
                q.isEmpty() || d.title.contains(q, ignoreCase = true) || d.author.contains(q, ignoreCase = true) ||
                    d.tags.any { it.contains(q, ignoreCase = true) }
            }
            .sortedWith(sortComparator(s.sort))
            .toList()
        val tags = s.allDocuments.flatMap { it.tags }.distinct().sorted()
        return s.copy(visible = filtered, allTags = tags)
    }

    private fun sortComparator(sort: DocumentSort): Comparator<DocumentSummary> = when (sort) {
        DocumentSort.RECENT -> compareByDescending<DocumentSummary> { it.lastOpenedAt ?: 0L }.thenByDescending { it.addedAt }
        DocumentSort.ADDED -> compareByDescending { it.addedAt }
        DocumentSort.TITLE -> compareBy(String.CASE_INSENSITIVE_ORDER) { it.title }
        DocumentSort.SIZE -> compareByDescending { it.sizeBytes }
        DocumentSort.PAGE_COUNT -> compareByDescending { it.pageCount }
    }

    fun setQuery(query: String) = _state.update { recompute(it.copy(query = query)) }
    fun setSort(sort: DocumentSort) {
        _state.update { recompute(it.copy(sort = sort)) }
        viewModelScope.launch { graph.settings.update { p -> p.copy(librarySort = sort.name) } }
    }

    fun setViewMode(mode: String) {
        val normalized = if (mode == "list") "list" else "grid"
        _state.update { it.copy(viewMode = normalized) }
        viewModelScope.launch { graph.settings.update { p -> p.copy(libraryViewMode = normalized) } }
    }
    fun setTagFilter(tag: String?) = _state.update { recompute(it.copy(tagFilter = tag)) }
    fun setFavoriteOnly(enabled: Boolean) = _state.update { recompute(it.copy(favoriteOnly = enabled)) }
    fun setStatusFilter(status: ReadingStatus?) = _state.update { recompute(it.copy(statusFilter = status)) }
    fun clearFilters() = _state.update { recompute(it.copy(tagFilter = null, favoriteOnly = false, statusFilter = null, query = "")) }
    fun openCollection(id: String) = _state.update { s ->
        recompute(
            s.copy(
                collectionFilter = id,
                selectionMode = false,
                selectedIds = emptySet(),
                query = "",
                tagFilter = null,
                favoriteOnly = false,
                statusFilter = null,
            ),
        )
    }
    fun closeCollection() = _state.update { s -> recompute(s.copy(collectionFilter = null)) }

    fun startSelection(documentId: String) = _state.update { it.copy(selectionMode = true, selectedIds = setOf(documentId)) }
    fun toggleSelection(documentId: String) = _state.update { s ->
        val next = if (documentId in s.selectedIds) s.selectedIds - documentId else s.selectedIds + documentId
        s.copy(selectedIds = next, selectionMode = next.isNotEmpty())
    }
    fun clearSelection() = _state.update { it.copy(selectionMode = false, selectedIds = emptySet()) }

    fun favoriteSelected(favorite: Boolean) {
        val ids = _state.value.selectedIds
        viewModelScope.launch { ids.forEach { graph.documents.setFavorite(it, favorite) } }
        clearSelection()
    }

    fun moveSelectedToCollection(collectionId: String?) {
        val ids = _state.value.selectedIds
        viewModelScope.launch {
            ids.forEach { graph.documents.moveToCollection(it, collectionId) }
            clearSelection()
            _events.send(LibraryEvent.Notify("Moved to collection"))
        }
    }

    fun deleteSelected() {
        val ids = _state.value.selectedIds
        viewModelScope.launch {
            ids.forEach { graph.documents.deleteDocument(it) }
            clearSelection()
            _events.send(LibraryEvent.Notify("Document removed"))
        }
    }

    /** Warms the native PDF session on click so opening feels immediate. */
    fun prefetchDocument(documentId: String) {
        val doc = _state.value.allDocuments.firstOrNull { it.id == documentId } ?: return
        if (!doc.isEncrypted && doc.deletedAt == null) {
            graph.documents.prefetchSession(documentId)
        }
    }

    fun toggleFavorite(doc: DocumentSummary) {
        viewModelScope.launch { graph.documents.setFavorite(doc.id, !doc.favorite) }
    }

    fun renameDocument(doc: DocumentSummary, title: String) {
        viewModelScope.launch {
            runCatching { graph.documents.renameDocument(doc.id, title) }
                .onFailure { _events.send(LibraryEvent.Notify(it.message ?: "Could not rename")) }
        }
    }

    fun addTag(doc: DocumentSummary, tag: String) {
        viewModelScope.launch { graph.documents.addTag(doc.id, tag) }
    }

    fun removeTag(doc: DocumentSummary, tag: String) {
        viewModelScope.launch { graph.documents.removeTag(doc.id, tag) }
    }

    fun moveToCollection(doc: DocumentSummary, collectionId: String?) {
        viewModelScope.launch { graph.documents.moveToCollection(doc.id, collectionId) }
    }

    fun deleteDocument(doc: DocumentSummary) {
        viewModelScope.launch {
            graph.documents.deleteDocument(doc.id)
            _events.send(LibraryEvent.Notify("Document removed"))
        }
    }

    fun restoreDocument(doc: DocumentSummary) {
        viewModelScope.launch {
            graph.documents.restoreDocument(doc.id)
            _events.send(LibraryEvent.Notify("Restored"))
        }
    }

    fun deleteForever(doc: DocumentSummary) {
        viewModelScope.launch {
            graph.documents.purgeDocument(doc.id)
            _events.send(LibraryEvent.Notify("Deleted permanently"))
        }
    }

    fun emptyTrash() {
        viewModelScope.launch {
            graph.documents.emptyTrash()
            _events.send(LibraryEvent.Notify("Trash emptied"))
        }
    }

    fun createCollection(name: String, colorArgb: Long) {
        viewModelScope.launch {
            runCatching { graph.documents.createCollection(name, colorArgb) }
                .onFailure { _events.send(LibraryEvent.Notify(it.message ?: "Could not create collection")) }
        }
    }

    fun updateCollection(id: String, name: String, colorArgb: Long) {
        viewModelScope.launch {
            runCatching { graph.documents.updateCollection(id, name, colorArgb) }
                .onFailure { _events.send(LibraryEvent.Notify(it.message ?: "Could not update collection")) }
        }
    }

    fun deleteCollection(id: String) {
        viewModelScope.launch {
            graph.documents.deleteCollection(id)
            _state.update { s -> recompute(s.copy(collectionFilter = null)) }
        }
    }

    // ---------------------------------------------------------------------------------------
    // Import
    // ---------------------------------------------------------------------------------------

    fun importUri(uri: Uri, mode: DocumentMode, displayName: String? = null) {
        viewModelScope.launch { performImport(uri, mode, displayName, null) }
    }

    private suspend fun performImport(uri: Uri, mode: DocumentMode, displayName: String?, password: String?) {
        _state.update { it.copy(importing = true, pendingImport = null) }
        try {
            val doc = graph.documents.importFromUri(uri, mode, password, displayName)
            _state.update { it.copy(importing = false) }
            _events.send(LibraryEvent.OpenDocument(doc.id))
        } catch (e: DocumentImportException) {
            if (e.openErrorKind == OpenErrorKind.PASSWORD_REQUIRED || e.openErrorKind == OpenErrorKind.INVALID_PASSWORD) {
                _state.update {
                    it.copy(
                        importing = false,
                        pendingImport = PendingImport(uri, mode, displayName, wrongPassword = e.openErrorKind == OpenErrorKind.INVALID_PASSWORD),
                    )
                }
            } else {
                _state.update { it.copy(importing = false) }
                _events.send(LibraryEvent.Notify(e.message ?: "Import failed"))
            }
        } catch (e: Exception) {
            _state.update { it.copy(importing = false) }
            _events.send(LibraryEvent.Notify(e.message ?: "Import failed"))
        }
    }

    fun submitPassword(password: String) {
        val pending = _state.value.pendingImport ?: return
        viewModelScope.launch { performImport(pending.uri, pending.mode, pending.displayName, password) }
    }

    fun cancelPassword() = _state.update { it.copy(pendingImport = null) }
}
