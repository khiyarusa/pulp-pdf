package dev.pumpkinlabs.pulp.feature.library

import android.graphics.BitmapFactory
import android.util.LruCache
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.animation.core.tween
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.List
import androidx.compose.material.icons.automirrored.outlined.Sort
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.Apps
import androidx.compose.material.icons.outlined.AddPhotoAlternate
import androidx.compose.material.icons.outlined.Bookmarks
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.CreateNewFolder
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.outlined.DeleteForever
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.Description
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.Folder
import androidx.compose.material.icons.outlined.FolderOpen
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.outlined.Label
import androidx.compose.material.icons.outlined.LibraryBooks
import androidx.compose.material.icons.outlined.MoreVert
import androidx.compose.material.icons.outlined.OpenInNew
import androidx.compose.material.icons.outlined.RadioButtonUnchecked
import androidx.compose.material.icons.outlined.RestoreFromTrash
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material.icons.outlined.Star
import androidx.compose.material.icons.outlined.StarBorder
import androidx.compose.material.icons.outlined.TextSnippet
import androidx.compose.material.icons.outlined.UploadFile
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.pumpkinlabs.pulp.core.common.model.CollectionSummary
import dev.pumpkinlabs.pulp.core.common.model.DocumentMode
import dev.pumpkinlabs.pulp.core.common.model.DocumentSort
import dev.pumpkinlabs.pulp.core.common.model.DocumentSummary
import dev.pumpkinlabs.pulp.core.common.model.ReadingStatus
import dev.pumpkinlabs.pulp.core.common.reader.DocumentFormats
import dev.pumpkinlabs.pulp.core.ui.components.ColorDot
import dev.pumpkinlabs.pulp.core.ui.components.ConfirmDialog
import dev.pumpkinlabs.pulp.core.ui.components.EmptyState
import dev.pumpkinlabs.pulp.core.ui.components.PasswordDialog
import dev.pumpkinlabs.pulp.core.ui.components.PulpBottomSheet
import dev.pumpkinlabs.pulp.core.ui.components.PulpChip
import dev.pumpkinlabs.pulp.core.ui.components.PulpMark
import dev.pumpkinlabs.pulp.core.ui.components.PulpSearchField
import dev.pumpkinlabs.pulp.core.ui.components.PulpSkeleton
import dev.pumpkinlabs.pulp.core.ui.components.pulpClickable
import dev.pumpkinlabs.pulp.core.ui.components.pulpCombinedClickable
import dev.pumpkinlabs.pulp.core.ui.components.rememberPulpPulseAlpha
import dev.pumpkinlabs.pulp.core.ui.components.PulpTopBar
import dev.pumpkinlabs.pulp.core.ui.components.TextInputDialog
import dev.pumpkinlabs.pulp.core.ui.i18n.LocalPulpStrings
import dev.pumpkinlabs.pulp.core.ui.i18n.str
import dev.pumpkinlabs.pulp.core.ui.theme.PulpTokens
import dev.pumpkinlabs.pulp.core.ui.util.Formats
import dev.pumpkinlabs.pulp.core.data.PulpGraph
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

private val COLLECTION_COLORS = listOf(0xFFD96B1F, 0xFF2E7D32, 0xFF1565C0, 0xFF6A1B9A, 0xFFC62828, 0xFF00838F, 0xFF6F5B4B, 0xFFAD1457)

@OptIn(ExperimentalFoundationApi::class, ExperimentalMaterial3Api::class)
@Composable
fun LibraryScreen(
    tab: LibraryTab,
    viewModel: LibraryViewModel,
    onOpenDocument: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val strings = LocalPulpStrings.current
    val context = LocalContext.current
    val graph = remember { PulpGraph.get(context) }
    val snackbar = remember { SnackbarHostState() }

    var showAddSheet by remember { mutableStateOf(false) }
    var pendingPickerMode by remember { mutableStateOf(DocumentMode.REFERENCE) }
    var showTrash by remember { mutableStateOf(false) }
    var detailDocId by remember { mutableStateOf<String?>(null) }
    var renameDocId by remember { mutableStateOf<String?>(null) }
    var tagDocId by remember { mutableStateOf<String?>(null) }
    var collectionEditor by remember { mutableStateOf<CollectionSummary?>(null) }
    var showNewCollection by remember { mutableStateOf(false) }
    var deleteCollection by remember { mutableStateOf<CollectionSummary?>(null) }
    var deleteDoc by remember { mutableStateOf<DocumentSummary?>(null) }
    var sortMenuOpen by remember { mutableStateOf(false) }
    var overflowOpen by remember { mutableStateOf(false) }
    var moveMenuOpen by remember { mutableStateOf(false) }
    var confirmEmptyTrash by remember { mutableStateOf(false) }

    val openPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri: Uri? ->
        if (uri != null) viewModel.importUri(uri, pendingPickerMode)
    }
    // Prefetch the native PDF session before navigating so opening overlaps with UI transition.
    val openDocument: (String) -> Unit = { id ->
        viewModel.prefetchDocument(id)
        onOpenDocument(id)
    }

    LaunchedEffect(Unit) {
        viewModel.events.collect { event ->
            when (event) {
                is LibraryEvent.OpenDocument -> onOpenDocument(event.documentId)
                is LibraryEvent.Notify -> snackbar.showSnackbar(strings.format(event.message))
            }
        }
    }

    // Selection is scoped to one library tab; leaving a tab must not leave a selection toolbar
    // showing over another tab's content.
    LaunchedEffect(tab) {
        if (viewModel.state.value.selectionMode) viewModel.clearSelection()
        // An open collection filter must never leak into the Library or Recent tabs, where its
        // back button and collection chrome are not visible.
        if (tab != LibraryTab.COLLECTIONS && viewModel.state.value.collectionFilter != null) {
            viewModel.closeCollection()
        }
    }

    // Close detail/edit dialogs if their document disappears (deleted, restored, etc.) without
    // mutating state during composition.
    LaunchedEffect(detailDocId, state.allDocuments) {
        val id = detailDocId
        if (id != null && state.allDocuments.none { it.id == id }) detailDocId = null
    }
    LaunchedEffect(renameDocId, state.allDocuments) {
        val id = renameDocId
        if (id != null && state.allDocuments.none { it.id == id }) renameDocId = null
    }
    LaunchedEffect(tagDocId, state.allDocuments) {
        val id = tagDocId
        if (id != null && state.allDocuments.none { it.id == id }) tagDocId = null
    }

    Box(modifier = modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)) {
        Column(modifier = Modifier.fillMaxSize()) {
            if (state.selectionMode) {
                val selectedDocs = state.allDocuments.filter { it.id in state.selectedIds }
                PulpTopBar(
                    title = str("%1\$d selected", state.selectedIds.size),
                    onBack = { viewModel.clearSelection() },
                    actions = {
                        IconButton(onClick = { viewModel.favoriteSelected(true) }) {
                            Icon(Icons.Outlined.Star, contentDescription = str("Add to favorites"))
                        }
                        Box {
                            IconButton(onClick = { moveMenuOpen = true }) {
                                Icon(Icons.Outlined.FolderOpen, contentDescription = str("Move to collection"))
                            }
                            DropdownMenu(expanded = moveMenuOpen, onDismissRequest = { moveMenuOpen = false }) {
                                DropdownMenuItem(text = { Text(str("No collection")) }, onClick = {
                                    moveMenuOpen = false; viewModel.moveSelectedToCollection(null)
                                })
                                state.collections.forEach { c ->
                                    DropdownMenuItem(text = { Text(c.name) }, onClick = {
                                        moveMenuOpen = false; viewModel.moveSelectedToCollection(c.id)
                                    })
                                }
                            }
                        }
                        IconButton(onClick = {
                            val docs = selectedDocs
                            if (docs.isNotEmpty()) viewModel.deleteSelected()
                        }) {
                            Icon(Icons.Outlined.DeleteOutline, contentDescription = str("Delete"), tint = MaterialTheme.colorScheme.error)
                        }
                    },
                )
            } else {
                val showingCollection = tab == LibraryTab.COLLECTIONS && state.activeCollection != null
                val title = when {
                    showingCollection -> state.activeCollection?.name ?: str("Collections")
                    tab == LibraryTab.ALL -> str("Library")
                    tab == LibraryTab.RECENT -> str("Recent")
                    else -> str("Collections")
                }
                PulpTopBar(
                    title = title,
                    onBack = if (showingCollection) ({ viewModel.closeCollection() }) else null,
                    titleContent = if (tab == LibraryTab.ALL) {
                        {
                            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                PulpMark(size = 34.dp)
                                Column {
                                    Text(str("Pulp"), style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
                                    Text(str("Library"), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                }
                            }
                        }
                    } else null,
                    actions = {
                        if (showingCollection) {
                            ViewModeButton(state.viewMode, viewModel::setViewMode)
                            Box {
                                IconButton(onClick = { sortMenuOpen = true }) { Icon(Icons.AutoMirrored.Outlined.Sort, contentDescription = str("Sort")) }
                                SortMenu(expanded = sortMenuOpen, current = state.sort, onDismiss = { sortMenuOpen = false }, onSelect = { viewModel.setSort(it); sortMenuOpen = false })
                            }
                            state.activeCollection?.let { c ->
                                IconButton(onClick = { collectionEditor = c }) { Icon(Icons.Outlined.Edit, contentDescription = str("Edit")) }
                                IconButton(onClick = { deleteCollection = c }) { Icon(Icons.Outlined.DeleteOutline, contentDescription = str("Delete")) }
                            }
                        } else if (tab == LibraryTab.ALL || tab == LibraryTab.RECENT) {
                            if (tab == LibraryTab.ALL) {
                                ViewModeButton(state.viewMode, viewModel::setViewMode)
                                Box {
                                    IconButton(onClick = { sortMenuOpen = true }) { Icon(Icons.AutoMirrored.Outlined.Sort, contentDescription = str("Sort")) }
                                    SortMenu(expanded = sortMenuOpen, current = state.sort, onDismiss = { sortMenuOpen = false }, onSelect = { viewModel.setSort(it); sortMenuOpen = false })
                                }
                            }
                            Box {
                                IconButton(onClick = { overflowOpen = true }) { Icon(Icons.Outlined.MoreVert, contentDescription = str("More")) }
                                DropdownMenu(expanded = overflowOpen, onDismissRequest = { overflowOpen = false }) {
                                    DropdownMenuItem(
                                        text = { Text(str("Recently deleted") + if (state.deleted.isNotEmpty()) " (${state.deleted.size})" else "") },
                                        leadingIcon = { Icon(Icons.Outlined.DeleteOutline, contentDescription = null) },
                                        onClick = { overflowOpen = false; showTrash = true },
                                    )
                                    if (state.allDocuments.isNotEmpty()) {
                                        DropdownMenuItem(
                                            text = { Text(str("Select")) },
                                            leadingIcon = { Icon(Icons.Outlined.CheckCircle, contentDescription = null) },
                                            onClick = { overflowOpen = false; viewModel.startSelection(state.visible.firstOrNull()?.id ?: state.allDocuments.first().id) },
                                        )
                                    }
                                }
                            }
                        }
                    },
                )
            }

            if (state.importing) {
                LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
            }

            if (state.loading) {
                LibraryLoadingSkeleton(modifier = Modifier.weight(1f))
            } else when {
                tab == LibraryTab.COLLECTIONS && state.activeCollection == null -> {
                    CollectionsContent(
                        collections = state.collections,
                        onOpen = { viewModel.openCollection(it) },
                        onNew = { showNewCollection = true },
                        modifier = Modifier.weight(1f),
                    )
                }
                tab == LibraryTab.RECENT -> {
                    val allowed = remember(state.visible) { state.visible.mapTo(HashSet()) { it.id } }
                    val filteredRecent = remember(state.recent, allowed) { state.recent.filter { it.id in allowed } }
                    Column(modifier = Modifier.weight(1f).fillMaxWidth()) {
                        LibraryFilterBar(state = state, onFavoriteOnly = viewModel::setFavoriteOnly, onStatus = viewModel::setStatusFilter, onClear = viewModel::clearFilters)
                        RecentContent(
                            recent = filteredRecent,
                            query = state.query,
                            selectionMode = state.selectionMode,
                            selectedIds = state.selectedIds,
                            onQuery = viewModel::setQuery,
                            onOpen = openDocument,
                            onToggleSelection = { viewModel.toggleSelection(it) },
                            onDetails = { detailDocId = it },
                            onLongPress = { viewModel.startSelection(it) },
                            modifier = Modifier.weight(1f),
                        )
                    }
                }
                else -> {
                    if (tab == LibraryTab.ALL || state.collectionFilter != null) {
                        SearchField(query = state.query, onQuery = viewModel::setQuery)
                        LibraryFilterBar(state = state, onFavoriteOnly = viewModel::setFavoriteOnly, onStatus = viewModel::setStatusFilter, onClear = viewModel::clearFilters)
                    }
                    if (tab == LibraryTab.ALL && state.allTags.isNotEmpty()) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .horizontalScroll(rememberScrollState())
                                .padding(horizontal = 16.dp, vertical = 4.dp),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            state.allTags.forEach { tag ->
                                PulpChip(text = "#$tag", selected = state.tagFilter == tag, onClick = {
                                    viewModel.setTagFilter(if (state.tagFilter == tag) null else tag)
                                })
                            }
                        }
                    }
                    val filtering = state.query.isNotBlank() || state.tagFilter != null || state.favoriteOnly || state.statusFilter != null
                    val resumeDoc = remember(state.allDocuments) {
                        state.allDocuments
                            .filter { it.lastOpenedAt != null && it.readingProgress > 0.01f && it.readingProgress < 0.995f }
                            .maxByOrNull { it.lastOpenedAt ?: 0L }
                    }
                    val resumeHeaderDoc = resumeDoc?.takeIf {
                        tab == LibraryTab.ALL && state.collectionFilter == null && !filtering && !state.selectionMode
                    }
                    val showHomeHeader = tab == LibraryTab.ALL && state.collectionFilter == null && !filtering && !state.selectionMode
                    DocumentGrid(
                        docs = state.visible,
                        viewMode = state.viewMode,
                        coverFile = { graph.documents.coverFile(it.coverFile) },
                        header = if (showHomeHeader) {
                            {
                                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                                    LibraryOverviewStrip(
                                        state = state,
                                        onClearFilters = viewModel::clearFilters,
                                        onFavoriteOnly = viewModel::setFavoriteOnly,
                                        onStatus = viewModel::setStatusFilter,
                                    )
                                    if (resumeHeaderDoc != null) {
                                        ContinueReadingCard(
                                            doc = resumeHeaderDoc,
                                            coverFile = graph.documents.coverFile(resumeHeaderDoc.coverFile),
                                            onClick = { openDocument(resumeHeaderDoc.id) },
                                        )
                                    }
                                }
                            }
                        } else null,
                        selectionMode = state.selectionMode,
                        selectedIds = state.selectedIds,
                        emptyTitle = if (filtering) str("No results") else str("No documents yet"),
                        emptyBody = if (filtering) str("Try a different filter, title, author or tag.") else str("Add PDFs, text, Markdown, HTML, EPUB, DOCX, images or CBZ comics from your device — everything stays on this device."),
                        emptyAction = if (!filtering && state.collectionFilter == null) str("Add document") else null,
                        onEmptyAction = { showAddSheet = true },
                        onClick = { doc ->
                            if (state.selectionMode) viewModel.toggleSelection(doc.id) else openDocument(doc.id)
                        },
                        onLongClick = { doc ->
                            if (state.selectionMode) viewModel.toggleSelection(doc.id) else viewModel.startSelection(doc.id)
                        },
                        onDetails = { detailDocId = it },
                        modifier = Modifier.weight(1f),
                    )
                }
            }
        }

        if ((tab == LibraryTab.ALL || tab == LibraryTab.RECENT) && !state.selectionMode) {
            ExtendedFloatingActionButton(
                onClick = { showAddSheet = true },
                icon = { Icon(Icons.Outlined.Add, contentDescription = null) },
                text = { Text(str("Add document")) },
                containerColor = MaterialTheme.colorScheme.primaryContainer,
                contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
                modifier = Modifier.align(Alignment.BottomEnd).padding(16.dp),
            )
        }

        SnackbarHost(
            hostState = snackbar,
            modifier = Modifier.align(Alignment.BottomCenter).padding(horizontal = 16.dp, vertical = 8.dp),
        )
    }

    if (showAddSheet) {
        AddDocumentSheet(
            onDismiss = { showAddSheet = false },
            onPick = { mode ->
                pendingPickerMode = mode
                showAddSheet = false
                openPicker.launch(DocumentFormats.pickerMimeTypes)
            },
        )
    }

    state.pendingImport?.let { pending ->
        PasswordDialog(
            title = str("This PDF is password protected"),
            message = if (pending.wrongPassword) str("The password is incorrect") else str("Enter password"),
            onUnlock = { viewModel.submitPassword(it) },
            onDismiss = { viewModel.cancelPassword() },
        )
    }

    if (showTrash) {
        TrashSheet(
            deleted = state.deleted,
            onDismiss = { showTrash = false },
            onRestore = { viewModel.restoreDocument(it) },
            onDeleteForever = { deleteDoc = it },
            onEmpty = {
                if (state.deleted.isNotEmpty()) confirmEmptyTrash = true
            },
        )
    }

    if (confirmEmptyTrash) {
        ConfirmDialog(
            title = str("Empty trash"),
            text = str("This permanently removes the document and Pulp's notes and annotations for it. Reference PDF files on your device are never modified."),
            confirmLabel = str("Empty trash"),
            destructive = true,
            onConfirm = {
                confirmEmptyTrash = false
                showTrash = false
                viewModel.emptyTrash()
            },
            onDismiss = { confirmEmptyTrash = false },
        )
    }

    detailDocId?.let { id ->
        val current = state.allDocuments.firstOrNull { it.id == id }
        if (current != null) {
            DocumentDetailsSheet(
                doc = current,
                collections = state.collections,
                onDismiss = { detailDocId = null },
                onOpen = { detailDocId = null; openDocument(current.id) },
                onFavorite = { viewModel.toggleFavorite(current) },
                onRename = { renameDocId = current.id },
                onMove = { viewModel.moveToCollection(current, it) },
                onAddTag = { tagDocId = current.id },
                onRemoveTag = { viewModel.removeTag(current, it) },
                onDelete = { detailDocId = null; viewModel.deleteDocument(current) },
            )
        }
    }

    renameDocId?.let { id ->
        val doc = state.allDocuments.firstOrNull { it.id == id }
        if (doc != null) {
            TextInputDialog(
                title = str("Rename"),
                label = str("Title"),
                initial = doc.title,
                confirmLabel = str("Save"),
                onConfirm = { renameDocId = null; viewModel.renameDocument(doc, it) },
                onDismiss = { renameDocId = null },
            )
        }
    }

    tagDocId?.let { id ->
        if (state.allDocuments.any { it.id == id }) {
            TextInputDialog(
                title = str("Add tag"),
                label = str("Tags"),
                initial = "",
                confirmLabel = str("Add"),
                onConfirm = { tag ->
                    tagDocId = null
                    state.allDocuments.firstOrNull { it.id == id }?.let { viewModel.addTag(it, tag) }
                },
                onDismiss = { tagDocId = null },
            )
        }
    }

    if (showNewCollection) {
        CollectionEditorDialog(
            existing = null,
            onDismiss = { showNewCollection = false },
            onSave = { name, color -> showNewCollection = false; viewModel.createCollection(name, color) },
        )
    }
    collectionEditor?.let { existing ->
        CollectionEditorDialog(
            existing = existing,
            onDismiss = { collectionEditor = null },
            onSave = { name, color -> collectionEditor = null; viewModel.updateCollection(existing.id, name, color) },
        )
    }
    deleteCollection?.let { c ->
        ConfirmDialog(
            title = str("Delete collection?"),
            text = str("Documents in this collection will stay in your library."),
            confirmLabel = str("Delete"),
            destructive = true,
            onConfirm = { viewModel.deleteCollection(c.id); deleteCollection = null },
            onDismiss = { deleteCollection = null },
        )
    }
    deleteDoc?.let { doc ->
        ConfirmDialog(
            title = str("Delete forever?"),
            text = str("This permanently removes the document and Pulp's notes and annotations for it. Reference PDF files on your device are never modified."),
            confirmLabel = str("Delete forever"),
            destructive = true,
            onConfirm = { viewModel.deleteForever(doc); deleteDoc = null },
            onDismiss = { deleteDoc = null },
        )
    }
}

@Composable
private fun LibraryFilterBar(
    state: LibraryUiState,
    onFavoriteOnly: (Boolean) -> Unit,
    onStatus: (ReadingStatus?) -> Unit,
    onClear: () -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .horizontalScroll(rememberScrollState())
            .padding(horizontal = 16.dp, vertical = 2.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        PulpChip(
            text = str("Favorites"),
            selected = state.favoriteOnly,
            onClick = { onFavoriteOnly(!state.favoriteOnly) },
            leadingIcon = Icons.Outlined.Star,
        )
        PulpChip(
            text = str("Reading"),
            selected = state.statusFilter == ReadingStatus.IN_PROGRESS,
            onClick = { onStatus(if (state.statusFilter == ReadingStatus.IN_PROGRESS) null else ReadingStatus.IN_PROGRESS) },
        )
        PulpChip(
            text = str("Unread"),
            selected = state.statusFilter == ReadingStatus.UNREAD,
            onClick = { onStatus(if (state.statusFilter == ReadingStatus.UNREAD) null else ReadingStatus.UNREAD) },
        )
        PulpChip(
            text = str("Finished"),
            selected = state.statusFilter == ReadingStatus.FINISHED,
            onClick = { onStatus(if (state.statusFilter == ReadingStatus.FINISHED) null else ReadingStatus.FINISHED) },
        )
        if (state.favoriteOnly || state.statusFilter != null || state.tagFilter != null || state.query.isNotBlank()) {
            TextButton(onClick = onClear) { Text(str("Clear filters")) }
        }
    }
}

@Composable
private fun SortMenu(expanded: Boolean, current: DocumentSort, onDismiss: () -> Unit, onSelect: (DocumentSort) -> Unit) {
    DropdownMenu(expanded = expanded, onDismissRequest = onDismiss) {
        val items = listOf(
            DocumentSort.RECENT to str("Recently opened"),
            DocumentSort.ADDED to str("Date added"),
            DocumentSort.TITLE to str("Title"),
            DocumentSort.SIZE to str("File size"),
            DocumentSort.PAGE_COUNT to str("Page count"),
        )
        items.forEach { (sort, label) ->
            DropdownMenuItem(
                text = { Text(label, fontWeight = if (sort == current) FontWeight.SemiBold else FontWeight.Normal) },
                trailingIcon = if (sort == current) ({ Icon(Icons.Outlined.Check, contentDescription = null) }) else null,
                onClick = { onSelect(sort) },
            )
        }
    }
}

@Composable
private fun SearchField(query: String, onQuery: (String) -> Unit) {
    PulpSearchField(
        value = query,
        onValueChange = onQuery,
        placeholder = str("Search your library"),
        modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp),
        debounceMs = 110L,
    )
}

@Composable
private fun RecentContent(
    recent: List<DocumentSummary>,
    query: String,
    selectionMode: Boolean,
    selectedIds: Set<String>,
    onQuery: (String) -> Unit,
    onOpen: (String) -> Unit,
    onToggleSelection: (String) -> Unit,
    onDetails: (String) -> Unit,
    onLongPress: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(modifier = modifier.fillMaxWidth()) {
        SearchField(query = query, onQuery = onQuery)
        if (recent.isEmpty()) {
            EmptyState(
                icon = Icons.Outlined.LibraryBooks,
                title = if (query.isNotBlank()) str("No results") else str("No recent documents"),
                body = if (query.isNotBlank()) str("Try a different filter, title, author or tag.") else str("Documents you open will appear here."),
                modifier = Modifier.weight(1f),
            )
        } else {
            LazyColumn(
                contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 96.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                items(recent, key = { it.id }) { doc ->
                    RecentRow(
                        doc = doc,
                        selectionMode = selectionMode,
                        selected = doc.id in selectedIds,
                        onClick = { if (selectionMode) onToggleSelection(doc.id) else onOpen(doc.id) },
                        onLongPress = { if (selectionMode) onToggleSelection(doc.id) else onLongPress(doc.id) },
                        onDetails = { onDetails(doc.id) },
                    )
                }
            }
        }
    }
}

@Composable
private fun RecentRow(doc: DocumentSummary, selectionMode: Boolean, selected: Boolean, onClick: () -> Unit, onLongPress: () -> Unit, onDetails: () -> Unit) {
    val context = LocalContext.current
    val graph = remember { PulpGraph.get(context) }
    Surface(
        shape = RoundedCornerShape(18.dp),
        color = if (selected) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surface,
        tonalElevation = 1.dp,
        modifier = Modifier
            .fillMaxWidth()
            .then(if (selected) Modifier.border(1.5.dp, MaterialTheme.colorScheme.primary, RoundedCornerShape(18.dp)) else Modifier)
            .pulpCombinedClickable(onClick = onClick, onLongClick = onLongPress),
    ) {
        Row(modifier = Modifier.padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
            Box(modifier = Modifier.width(56.dp).height(76.dp).clip(RoundedCornerShape(10.dp))) {
                DocumentCover(doc = doc, coverFile = graph.documents.coverFile(doc.coverFile), compact = true, modifier = Modifier.fillMaxSize())
                DocumentFormats.badgeLabel(doc.mimeType)?.let { badge ->
                    Surface(
                        shape = RoundedCornerShape(6.dp),
                        color = Color(0xCC1F1B16),
                        contentColor = Color.White,
                        modifier = Modifier.align(Alignment.BottomStart).padding(3.dp),
                    ) {
                        Text(badge, style = MaterialTheme.typography.labelSmall, modifier = Modifier.padding(horizontal = 4.dp))
                    }
                }
            }
            Spacer(Modifier.width(14.dp))
            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(doc.title, style = MaterialTheme.typography.titleMedium, maxLines = 2, overflow = TextOverflow.Ellipsis)
                if (doc.author.isNotBlank()) {
                    Text(doc.author, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(
                        str("Page %1\$d of %2\$d", doc.lastPage + 1, doc.pageCount.coerceAtLeast(1)),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    if (doc.lastOpenedAt != null) {
                        Text("·", color = MaterialTheme.colorScheme.onSurfaceVariant)
                        Text(Formats.date(doc.lastOpenedAt), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
                if (doc.readingProgress > 0.005f) {
                    LinearProgressIndicator(
                        progress = { doc.readingProgress.coerceIn(0f, 1f) },
                        modifier = Modifier.fillMaxWidth().height(4.dp).clip(RoundedCornerShape(4.dp)),
                    )
                }
            }
            if (selectionMode) {
                Icon(
                    if (selected) Icons.Outlined.CheckCircle else Icons.Outlined.Check,
                    contentDescription = if (selected) str("Selected") else str("Select"),
                    tint = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                )
            } else {
                IconButton(onClick = onDetails) { Icon(Icons.Outlined.MoreVert, contentDescription = str("More")) }
            }
        }
    }
}

@Composable
private fun CollectionsContent(
    collections: List<CollectionSummary>,
    onOpen: (String) -> Unit,
    onNew: () -> Unit,
    modifier: Modifier = Modifier,
) {
    if (collections.isEmpty()) {
        Column(modifier = modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
            EmptyState(
                icon = Icons.Outlined.FolderOpen,
                title = str("No collections yet"),
                body = str("Group related documents into collections."),
                actionLabel = str("New collection"),
                onAction = onNew,
                modifier = Modifier.weight(1f),
            )
        }
    } else {
        LazyColumn(
            modifier = modifier.fillMaxWidth(),
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            items(collections, key = { it.id }) { collection ->
                Surface(
                    shape = RoundedCornerShape(18.dp),
                    tonalElevation = 1.dp,
                    modifier = Modifier.fillMaxWidth().pulpClickable { onOpen(collection.id) },
                ) {
                    Row(modifier = Modifier.padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
                        Box(
                            modifier = Modifier.size(44.dp).clip(RoundedCornerShape(12.dp)).background(Color(collection.colorArgb.toInt()).copy(alpha = 0.16f)),
                            contentAlignment = Alignment.Center,
                        ) {
                            Icon(Icons.Outlined.Folder, contentDescription = null, tint = Color(collection.colorArgb.toInt()))
                        }
                        Spacer(Modifier.width(14.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text(collection.name, style = MaterialTheme.typography.titleMedium)
                            Text(
                                str("%1\$d documents", collection.documentCount),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        Icon(Icons.Outlined.OpenInNew, contentDescription = null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            }
            item {
                TextButton(onClick = onNew, modifier = Modifier.fillMaxWidth()) {
                    Icon(Icons.Outlined.CreateNewFolder, contentDescription = null)
                    Spacer(Modifier.width(8.dp))
                    Text(str("New collection"))
                }
            }
        }
    }
}

@Composable
private fun ViewModeButton(viewMode: String, onSetViewMode: (String) -> Unit) {
    val listMode = viewMode == "list"
    IconButton(onClick = { onSetViewMode(if (listMode) "grid" else "list") }) {
        AnimatedContent(
            targetState = listMode,
            transitionSpec = { fadeIn(tween(160)) togetherWith fadeOut(tween(110)) },
            label = "viewModeIcon",
        ) { isList ->
            Icon(
                if (isList) Icons.Outlined.Apps else Icons.AutoMirrored.Outlined.List,
                contentDescription = if (isList) str("Grid view") else str("List view"),
            )
        }
    }
}

@Composable
private fun LibraryLoadingSkeleton(modifier: Modifier = Modifier) {
    val pulse = rememberPulpPulseAlpha()
    Column(modifier = modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp)) {
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            repeat(3) { index ->
                PulpSkeleton(Modifier.height(34.dp).weight(if (index == 0) 1.4f else 1f), pulse, RoundedCornerShape(50))
            }
        }
        Spacer(Modifier.height(12.dp))
        PulpSkeleton(Modifier.fillMaxWidth().height(92.dp), pulse, RoundedCornerShape(20.dp))
        Spacer(Modifier.height(14.dp))
        LazyVerticalGrid(
            columns = GridCells.Adaptive(minSize = 152.dp),
            modifier = Modifier.fillMaxWidth().weight(1f),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
            userScrollEnabled = false,
        ) {
            items(6) {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    PulpSkeleton(Modifier.fillMaxWidth().aspectRatio(0.76f), pulse, RoundedCornerShape(16.dp))
                    PulpSkeleton(Modifier.fillMaxWidth(0.82f).height(13.dp), pulse, RoundedCornerShape(6.dp))
                    PulpSkeleton(Modifier.fillMaxWidth(0.52f).height(10.dp), pulse, RoundedCornerShape(6.dp))
                }
            }
        }
    }
}

@Composable
private fun LibraryOverviewStrip(
    state: LibraryUiState,
    onClearFilters: () -> Unit,
    onFavoriteOnly: (Boolean) -> Unit,
    onStatus: (ReadingStatus?) -> Unit,
) {
    val docs = state.allDocuments
    val readingCount = remember(docs) { docs.count { it.readingStatus == ReadingStatus.IN_PROGRESS } }
    val finishedCount = remember(docs) { docs.count { it.readingStatus == ReadingStatus.FINISHED } }
    val favoriteCount = remember(docs) { docs.count { it.favorite } }
    val allSelected = !state.favoriteOnly && state.statusFilter == null
    Row(
        modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        OverviewStatPill(
            label = str("All"),
            count = docs.size,
            selected = allSelected,
            accent = MaterialTheme.colorScheme.primary,
            onClick = onClearFilters,
        )
        OverviewStatPill(
            label = str("Reading"),
            count = readingCount,
            selected = state.statusFilter == ReadingStatus.IN_PROGRESS,
            accent = MaterialTheme.colorScheme.tertiary,
            onClick = { onStatus(if (state.statusFilter == ReadingStatus.IN_PROGRESS) null else ReadingStatus.IN_PROGRESS) },
        )
        OverviewStatPill(
            label = str("Finished"),
            count = finishedCount,
            selected = state.statusFilter == ReadingStatus.FINISHED,
            accent = MaterialTheme.colorScheme.secondary,
            onClick = { onStatus(if (state.statusFilter == ReadingStatus.FINISHED) null else ReadingStatus.FINISHED) },
        )
        OverviewStatPill(
            label = str("Favorites"),
            count = favoriteCount,
            selected = state.favoriteOnly,
            accent = Color(0xFFD99000),
            onClick = { onFavoriteOnly(!state.favoriteOnly) },
        )
    }
}

@Composable
private fun OverviewStatPill(
    label: String,
    count: Int,
    selected: Boolean,
    accent: Color,
    onClick: () -> Unit,
) {
    val container by androidx.compose.animation.animateColorAsState(
        targetValue = if (selected) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surface,
        animationSpec = tween(220),
        label = "overviewPill",
    )
    Surface(
        shape = RoundedCornerShape(18.dp),
        color = container,
        tonalElevation = if (selected) 0.dp else 1.dp,
        modifier = Modifier
            .heightIn(min = 62.dp)
            .then(if (selected) Modifier.border(1.dp, MaterialTheme.colorScheme.primary, RoundedCornerShape(18.dp)) else Modifier)
            .pulpClickable(onClick = onClick),
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            Text(
                count.toString(),
                style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.Bold,
                color = if (selected) MaterialTheme.colorScheme.onPrimaryContainer else accent,
            )
            Text(
                label,
                style = MaterialTheme.typography.labelMedium,
                color = if (selected) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
            )
        }
    }
}

@Composable
private fun ContinueReadingCard(doc: DocumentSummary, coverFile: File?, onClick: () -> Unit) {
    val animatedProgress by androidx.compose.animation.core.animateFloatAsState(
        targetValue = doc.readingProgress.coerceIn(0f, 1f),
        animationSpec = tween(480),
        label = "resumeProgress",
    )
    Surface(
        shape = RoundedCornerShape(22.dp),
        color = MaterialTheme.colorScheme.primaryContainer,
        contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
        modifier = Modifier.fillMaxWidth().pulpClickable(onClick = onClick),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(14.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(modifier = Modifier.width(58.dp).height(78.dp).clip(RoundedCornerShape(12.dp))) {
                DocumentCover(doc = doc, coverFile = coverFile, compact = true, modifier = Modifier.fillMaxSize())
            }
            Spacer(Modifier.width(14.dp))
            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(5.dp)) {
                Text(str("Continue reading"), style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.primary)
                Text(doc.title, style = MaterialTheme.typography.titleMedium, maxLines = 2, overflow = TextOverflow.Ellipsis)
                Text(
                    str("Page %1\$d of %2\$d", doc.lastPage + 1, doc.pageCount.coerceAtLeast(1)) + " · ${(doc.readingProgress * 100).toInt()}%",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.78f),
                )
                LinearProgressIndicator(
                    progress = { animatedProgress },
                    modifier = Modifier.fillMaxWidth().height(5.dp).clip(RoundedCornerShape(4.dp)),
                )
            }
            Spacer(Modifier.width(8.dp))
            Icon(Icons.Outlined.OpenInNew, contentDescription = str("Resume"), tint = MaterialTheme.colorScheme.primary)
        }
    }
}

@Composable
private fun DocumentGrid(
    docs: List<DocumentSummary>,
    viewMode: String,
    coverFile: (DocumentSummary) -> File?,
    header: (@Composable () -> Unit)?,
    selectionMode: Boolean,
    selectedIds: Set<String>,
    emptyTitle: String,
    emptyBody: String,
    emptyAction: String?,
    onEmptyAction: () -> Unit,
    onClick: (DocumentSummary) -> Unit,
    onLongClick: (DocumentSummary) -> Unit,
    onDetails: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    if (docs.isEmpty()) {
        Box(modifier = modifier.fillMaxWidth(), contentAlignment = Alignment.TopCenter) {
            EmptyState(
                icon = Icons.Outlined.LibraryBooks,
                title = emptyTitle,
                body = emptyBody,
                actionLabel = emptyAction,
                onAction = if (emptyAction != null) onEmptyAction else null,
            )
        }
        return
    }
    if (viewMode == "list") {
        LazyColumn(
            modifier = modifier.fillMaxWidth(),
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 104.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            if (header != null) {
                item(key = "library-header") { header() }
                item(key = "library-header-gap") { Spacer(Modifier.height(2.dp)) }
            }
            items(docs, key = { it.id }) { doc ->
                DocumentListRow(
                    doc = doc,
                    coverFile = coverFile(doc),
                    selectionMode = selectionMode,
                    selected = doc.id in selectedIds,
                    onClick = { onClick(doc) },
                    onLongClick = { onLongClick(doc) },
                    onDetails = { onDetails(doc.id) },
                )
            }
        }
        return
    }
    LazyVerticalGrid(
        columns = GridCells.Adaptive(minSize = 152.dp),
        modifier = modifier.fillMaxWidth(),
        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 104.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        if (header != null) {
            item(key = "library-header", span = { GridItemSpan(maxLineSpan) }) { header() }
        }
        items(docs, key = { it.id }) { doc ->
            DocumentCard(
                doc = doc,
                coverFile = coverFile(doc),
                selectionMode = selectionMode,
                selected = doc.id in selectedIds,
                onClick = { onClick(doc) },
                onLongClick = { onLongClick(doc) },
                onDetails = { onDetails(doc.id) },
            )
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun DocumentListRow(
    doc: DocumentSummary,
    coverFile: File?,
    selectionMode: Boolean,
    selected: Boolean,
    onClick: () -> Unit,
    onLongClick: () -> Unit,
    onDetails: () -> Unit,
) {
    Surface(
        shape = RoundedCornerShape(18.dp),
        color = if (selected) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surface,
        tonalElevation = if (selected) 0.dp else 1.dp,
        modifier = Modifier
            .fillMaxWidth()
            .then(if (selected) Modifier.border(1.5.dp, MaterialTheme.colorScheme.primary, RoundedCornerShape(18.dp)) else Modifier)
            .pulpCombinedClickable(onClick = onClick, onLongClick = onLongClick),
    ) {
        Row(modifier = Modifier.padding(10.dp), verticalAlignment = Alignment.CenterVertically) {
            Box(modifier = Modifier.width(48.dp).height(64.dp).clip(RoundedCornerShape(10.dp))) {
                DocumentCover(doc = doc, coverFile = coverFile, compact = true, modifier = Modifier.fillMaxSize())
                DocumentFormats.badgeLabel(doc.mimeType)?.let { badge ->
                    Surface(
                        shape = RoundedCornerShape(5.dp),
                        color = Color(0xCC1F1B16),
                        contentColor = Color.White,
                        modifier = Modifier.align(Alignment.BottomStart).padding(2.dp),
                    ) {
                        Text(badge, style = MaterialTheme.typography.labelSmall, modifier = Modifier.padding(horizontal = 3.dp))
                    }
                }
            }
            Spacer(Modifier.width(12.dp))
            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(doc.title, style = MaterialTheme.typography.titleSmall, maxLines = 2, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                    if (doc.favorite) Icon(Icons.Outlined.Star, contentDescription = str("Favorite"), tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(15.dp))
                }
                val meta = buildString {
                    append(str("%1\$d pages", doc.pageCount))
                    if (doc.author.isNotBlank()) append(" · ").append(doc.author)
                }
                Text(meta, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
                if (doc.readingProgress > 0.005f) {
                    LinearProgressIndicator(
                        progress = { doc.readingProgress.coerceIn(0f, 1f) },
                        modifier = Modifier.fillMaxWidth().padding(top = 2.dp).height(4.dp).clip(RoundedCornerShape(4.dp)),
                    )
                } else if (doc.tags.isNotEmpty()) {
                    Text(doc.tags.take(3).joinToString(" ") { "#$it" }, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.primary, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
            if (selectionMode) {
                Icon(
                    if (selected) Icons.Outlined.CheckCircle else Icons.Outlined.RadioButtonUnchecked,
                    contentDescription = str("Select"),
                    tint = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant,
                    modifier = Modifier.padding(start = 6.dp).size(22.dp),
                )
            } else {
                IconButton(onClick = onDetails) {
                    Icon(Icons.Outlined.MoreVert, contentDescription = str("More"), modifier = Modifier.size(20.dp))
                }
            }
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun DocumentCard(
    doc: DocumentSummary,
    coverFile: File?,
    selectionMode: Boolean,
    selected: Boolean,
    onClick: () -> Unit,
    onLongClick: () -> Unit,
    onDetails: () -> Unit,
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .pulpCombinedClickable(onClick = onClick, onLongClick = onLongClick),
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .aspectRatio(0.76f)
                .clip(RoundedCornerShape(14.dp))
                .background(MaterialTheme.colorScheme.surfaceVariant)
                .then(if (selected) Modifier.border(2.dp, MaterialTheme.colorScheme.primary, RoundedCornerShape(14.dp)) else Modifier),
        ) {
            DocumentCover(doc = doc, coverFile = coverFile, modifier = Modifier.fillMaxSize())
            if (doc.readingProgress > 0.005f) {
                LinearProgressIndicator(
                    progress = { doc.readingProgress.coerceIn(0f, 1f) },
                    modifier = Modifier.align(Alignment.BottomCenter).fillMaxWidth().height(4.dp),
                )
            }
            if (doc.favorite) {
                Box(
                    modifier = Modifier.align(Alignment.TopEnd).padding(8.dp).size(26.dp).clip(CircleShape).background(Color(0xCC1F1B16)),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(Icons.Outlined.Star, contentDescription = str("Favorite"), tint = Color(0xFFFFC857), modifier = Modifier.size(16.dp))
                }
            }
            DocumentFormats.badgeLabel(doc.mimeType)?.let { badge ->
                Surface(
                    shape = RoundedCornerShape(8.dp),
                    color = Color(0xCC1F1B16),
                    contentColor = Color.White,
                    modifier = Modifier.align(Alignment.BottomStart).padding(8.dp),
                ) {
                    Text(badge, style = MaterialTheme.typography.labelSmall, modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp))
                }
            }
            if (selectionMode) {
                Box(
                    modifier = Modifier
                        .align(Alignment.TopStart)
                        .padding(8.dp)
                        .size(26.dp)
                        .clip(CircleShape)
                        .background(if (selected) MaterialTheme.colorScheme.primary else Color(0xAAFFFFFF))
                        .border(1.5.dp, if (selected) MaterialTheme.colorScheme.primary else Color(0x881F1B16), CircleShape),
                    contentAlignment = Alignment.Center,
                ) {
                    if (selected) Icon(Icons.Outlined.Check, contentDescription = str("Select"), tint = MaterialTheme.colorScheme.onPrimary, modifier = Modifier.size(17.dp))
                }
            } else {
                Box(modifier = Modifier.align(Alignment.BottomEnd).padding(6.dp)) {
                    Surface(shape = CircleShape, color = Color(0x991F1B16)) {
                        IconButton(onClick = onDetails, modifier = Modifier.size(34.dp)) {
                            Icon(Icons.Outlined.MoreVert, contentDescription = str("More"), tint = Color.White, modifier = Modifier.size(18.dp))
                        }
                    }
                }
            }
        }
        Spacer(Modifier.height(7.dp))
        Text(
            doc.title,
            style = MaterialTheme.typography.titleSmall,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(horizontal = 2.dp),
        )
        Spacer(Modifier.height(2.dp))
        val subtitle = buildString {
            append(str("%1\$d pages", doc.pageCount))
            if (doc.sizeBytes > 0) {
                append(" · ")
                append(Formats.bytes(doc.sizeBytes))
            }
        }
        Text(
            subtitle,
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(horizontal = 2.dp),
        )
    }
}

private object CoverCache {
    private val cache = object : LruCache<String, ImageBitmap>(8 * 1024 * 1024) {
        override fun sizeOf(key: String, value: ImageBitmap): Int =
            (value.width * value.height * 4).coerceAtLeast(1)
    }

    fun key(file: File, compact: Boolean): String =
        "${file.path}:${file.lastModified()}:${if (compact) "compact" else "full"}"

    fun get(key: String): ImageBitmap? = cache.get(key)
    fun put(key: String, value: ImageBitmap) { cache.put(key, value) }
}

@Composable
private fun DocumentCover(doc: DocumentSummary, coverFile: File?, modifier: Modifier = Modifier, compact: Boolean = false) {
    val coverKey = remember(coverFile?.path, coverFile?.lastModified(), compact) {
        coverFile?.let { CoverCache.key(it, compact) }
    }
    val bitmap by produceState<ImageBitmap?>(
        initialValue = coverKey?.let { CoverCache.get(it) },
        key1 = coverKey,
    ) {
        if (value != null) return@produceState
        val file = coverFile ?: return@produceState
        val loaded = withContext(Dispatchers.IO) {
            runCatching {
                val options = BitmapFactory.Options().apply {
                    if (compact) inSampleSize = 2
                }
                BitmapFactory.decodeFile(file.path, options)?.asImageBitmap()
            }.getOrNull()
        }
        if (loaded != null && coverKey != null) CoverCache.put(coverKey, loaded)
        value = loaded
    }
    val image = bitmap
    if (image != null) {
        Image(bitmap = image, contentDescription = doc.title, contentScale = ContentScale.Crop, modifier = modifier)
    } else {
        val colors = if (compact) {
            listOf(MaterialTheme.colorScheme.primaryContainer, MaterialTheme.colorScheme.secondaryContainer)
        } else {
            listOf(Color(0xFFF6DFCB), Color(0xFFEAD7C6))
        }
        Box(
            modifier = modifier.background(Brush.linearGradient(colors)),
            contentAlignment = Alignment.Center,
        ) {
            Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.padding(10.dp)) {
                PulpMark(size = if (compact) 22.dp else 34.dp)
                if (!compact) {
                    Spacer(Modifier.height(8.dp))
                    Text(
                        doc.title,
                        style = MaterialTheme.typography.labelMedium,
                        color = Color(0xFF3E2A1B),
                        textAlign = TextAlign.Center,
                        maxLines = 3,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }
    }
}

@Composable
private fun AddDocumentSheet(onDismiss: () -> Unit, onPick: (DocumentMode) -> Unit) {
    PulpBottomSheet(onDismiss = onDismiss) {
        Text(
            str("Add a document"),
            style = MaterialTheme.typography.titleLarge,
            modifier = Modifier.padding(horizontal = 20.dp, vertical = 4.dp),
        )
        Text(
            str("Supported: PDF, TXT, Markdown, HTML, EPUB, DOCX, images and CBZ comics. Text and documents are converted into a private managed PDF copy; original files are never modified."),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(horizontal = 20.dp, vertical = 2.dp),
        )
        Spacer(Modifier.height(8.dp))
        AddOption(
            icon = Icons.Outlined.Description,
            title = str("Reference PDF in place"),
            body = str("Read an original PDF through Android's document picker without copying it into Pulp."),
            onClick = { onPick(DocumentMode.REFERENCE) },
        )
        AddOption(
            icon = Icons.Outlined.UploadFile,
            title = str("Import a managed copy"),
            body = str("Copy a PDF into Pulp's private library, or convert TXT, Markdown, HTML, EPUB, DOCX, images and CBZ comics into a managed PDF."),
            onClick = { onPick(DocumentMode.MANAGED) },
        )
        Spacer(Modifier.height(8.dp))
    }
}

@Composable
private fun AddOption(icon: androidx.compose.ui.graphics.vector.ImageVector, title: String, body: String, onClick: () -> Unit) {
    Row(
        modifier = Modifier.fillMaxWidth().clickable(onClick = onClick).padding(horizontal = 20.dp, vertical = 14.dp),
        verticalAlignment = Alignment.Top,
    ) {
        Box(
            modifier = Modifier.size(42.dp).clip(RoundedCornerShape(12.dp)).background(MaterialTheme.colorScheme.primaryContainer),
            contentAlignment = Alignment.Center,
        ) {
            Icon(icon, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
        }
        Spacer(Modifier.width(14.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.titleMedium)
            Spacer(Modifier.height(2.dp))
            Text(body, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

@Composable
private fun TrashSheet(
    deleted: List<DocumentSummary>,
    onDismiss: () -> Unit,
    onRestore: (DocumentSummary) -> Unit,
    onDeleteForever: (DocumentSummary) -> Unit,
    onEmpty: () -> Unit,
) {
    PulpBottomSheet(onDismiss = onDismiss) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(str("Recently deleted"), style = MaterialTheme.typography.titleLarge, modifier = Modifier.weight(1f))
            if (deleted.isNotEmpty()) {
                TextButton(onClick = onEmpty) { Text(str("Empty trash"), color = MaterialTheme.colorScheme.error) }
            }
        }
        if (deleted.isEmpty()) {
            Text(
                str("Trash is empty"),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(20.dp),
            )
        } else {
            LazyColumn(modifier = Modifier.height(360.dp), contentPadding = PaddingValues(horizontal = 12.dp)) {
                items(deleted, key = { it.id }) { doc ->
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column(modifier = Modifier.weight(1f).padding(horizontal = 8.dp)) {
                            Text(doc.title, style = MaterialTheme.typography.titleSmall, maxLines = 2, overflow = TextOverflow.Ellipsis)
                            Text(
                                str("%1\$d pages", doc.pageCount),
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        TextButton(onClick = { onRestore(doc) }) { Text(str("Restore")) }
                        IconButton(onClick = { onDeleteForever(doc) }) {
                            Icon(Icons.Outlined.DeleteForever, contentDescription = str("Delete forever"), tint = MaterialTheme.colorScheme.error)
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun DocumentDetailsSheet(
    doc: DocumentSummary,
    collections: List<CollectionSummary>,
    onDismiss: () -> Unit,
    onOpen: () -> Unit,
    onFavorite: () -> Unit,
    onRename: () -> Unit,
    onMove: (String?) -> Unit,
    onAddTag: () -> Unit,
    onRemoveTag: (String) -> Unit,
    onDelete: () -> Unit,
) {
    PulpBottomSheet(onDismiss = onDismiss) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                PulpMark(size = 34.dp)
                Column(modifier = Modifier.weight(1f)) {
                    Text(str("Document details"), style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Text(doc.title, style = MaterialTheme.typography.titleLarge, maxLines = 3, overflow = TextOverflow.Ellipsis)
                }
                IconButton(onClick = onFavorite) {
                    Icon(
                        if (doc.favorite) Icons.Outlined.Star else Icons.Outlined.StarBorder,
                        contentDescription = if (doc.favorite) str("Remove from favorites") else str("Add to favorites"),
                        tint = if (doc.favorite) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
            Spacer(Modifier.height(12.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxWidth()) {
                androidx.compose.material3.Button(onClick = onOpen, modifier = Modifier.weight(1f)) {
                    Icon(Icons.Outlined.OpenInNew, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(8.dp))
                    Text(str("Open"))
                }
                androidx.compose.material3.OutlinedButton(onClick = onRename) {
                    Icon(Icons.Outlined.Edit, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text(str("Rename"))
                }
            }
            Spacer(Modifier.height(16.dp))
            InfoRow(str("Pages"), doc.pageCount.toString())
            InfoRow(str("Size"), Formats.bytes(doc.sizeBytes))
            if (doc.author.isNotBlank()) InfoRow(str("Author"), doc.author)
            InfoRow(str("Reading progress"), "${(doc.readingProgress * 100).toInt()}% · " + when (doc.readingStatus) {
                ReadingStatus.UNREAD -> str("Unread")
                ReadingStatus.IN_PROGRESS -> str("In progress")
                ReadingStatus.FINISHED -> str("Finished")
            })
            InfoRow(str("Added"), Formats.dateTime(doc.addedAt))
            InfoRow(str("Opened"), doc.lastOpenedAt?.let { Formats.dateTime(it) } ?: str("Not opened yet"))
            InfoRow(
                if (doc.mode == DocumentMode.MANAGED) str("Managed copy") else str("Reference file"),
                if (doc.mode == DocumentMode.MANAGED) str("Stored in Pulp's private library") else str("Stored as a link to the original file"),
            )
            Spacer(Modifier.height(14.dp))
            Text(str("Collection"), style = MaterialTheme.typography.titleSmall)
            Spacer(Modifier.height(6.dp))
            Row(modifier = Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                PulpChip(text = str("No collection"), selected = doc.collectionId == null, onClick = { onMove(null) })
                collections.forEach { c ->
                    PulpChip(text = c.name, selected = doc.collectionId == c.id, onClick = { onMove(c.id) })
                }
            }
            Spacer(Modifier.height(14.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(str("Tags"), style = MaterialTheme.typography.titleSmall, modifier = Modifier.weight(1f))
                TextButton(onClick = onAddTag) {
                    Icon(Icons.Outlined.Label, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(4.dp))
                    Text(str("Add tag"))
                }
            }
            if (doc.tags.isEmpty()) {
                Text(str("No tags yet"), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            } else {
                Row(modifier = Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    doc.tags.forEach { tag ->
                        Surface(shape = RoundedCornerShape(50), color = MaterialTheme.colorScheme.secondaryContainer) {
                            Row(
                                modifier = Modifier.padding(start = 12.dp, end = 4.dp, top = 4.dp, bottom = 4.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Text("#$tag", style = MaterialTheme.typography.labelMedium)
                                IconButton(onClick = { onRemoveTag(tag) }, modifier = Modifier.size(28.dp)) {
                                    Icon(Icons.Outlined.Close, contentDescription = str("Remove"), modifier = Modifier.size(15.dp))
                                }
                            }
                        }
                    }
                }
            }
            Spacer(Modifier.height(20.dp))
            HorizontalDivider()
            TextButton(onClick = onDelete, modifier = Modifier.fillMaxWidth()) {
                Icon(Icons.Outlined.DeleteOutline, contentDescription = null, tint = MaterialTheme.colorScheme.error)
                Spacer(Modifier.width(8.dp))
                Text(str("Delete"), color = MaterialTheme.colorScheme.error)
            }
            Spacer(Modifier.height(8.dp))
        }
    }
}

@Composable
private fun InfoRow(label: String, value: String) {
    Row(modifier = Modifier.fillMaxWidth().padding(vertical = 5.dp), verticalAlignment = Alignment.Top) {
        Text(label, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.width(112.dp))
        Text(value, style = MaterialTheme.typography.bodySmall, modifier = Modifier.weight(1f))
    }
}

@Composable
private fun CollectionEditorDialog(existing: CollectionSummary?, onDismiss: () -> Unit, onSave: (String, Long) -> Unit) {
    var name by remember { mutableStateOf(existing?.name ?: "") }
    var color by remember { mutableStateOf(existing?.colorArgb ?: COLLECTION_COLORS.first()) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(if (existing == null) str("New collection") else str("Edit")) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it },
                    label = { Text(str("Collection name")) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                Row(
                    modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    COLLECTION_COLORS.forEach { argb ->
                        ColorDot(Color(argb.toInt()), selected = color == argb, onClick = { color = argb }, size = 28.dp)
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = { onSave(name, color) }, enabled = name.trim().isNotEmpty()) { Text(str("Save")) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(str("Cancel")) } },
    )
}
