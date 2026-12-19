package dev.pumpkinlabs.pulp.feature.studio.study

import android.content.ClipData
import android.content.Intent
import android.content.ClipboardManager
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.AutoStories
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.ContentCopy
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.History
import androidx.compose.material.icons.outlined.Notes
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material.icons.outlined.Share
import androidx.compose.material.icons.outlined.Style
import androidx.compose.material.icons.outlined.TextSnippet
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import dev.pumpkinlabs.pulp.core.common.annotation.ColorPalette
import dev.pumpkinlabs.pulp.core.common.model.AnnotationSummary
import dev.pumpkinlabs.pulp.core.common.model.BookmarkKind
import dev.pumpkinlabs.pulp.core.common.model.Flashcard
import dev.pumpkinlabs.pulp.core.common.model.FlashcardRating
import dev.pumpkinlabs.pulp.core.common.model.StudyNote
import dev.pumpkinlabs.pulp.core.common.model.TextSnippet
import dev.pumpkinlabs.pulp.core.common.study.FlashcardScheduler
import dev.pumpkinlabs.pulp.core.common.study.StudyCalculator
import dev.pumpkinlabs.pulp.core.common.study.StudyExport
import dev.pumpkinlabs.pulp.core.common.study.StudyFilters
import dev.pumpkinlabs.pulp.core.common.study.StudyStatistics
import dev.pumpkinlabs.pulp.core.ui.components.EmptyState
import dev.pumpkinlabs.pulp.core.ui.components.PulpTopBar
import dev.pumpkinlabs.pulp.core.ui.i18n.str
import dev.pumpkinlabs.pulp.core.ui.util.Formats
import dev.pumpkinlabs.pulp.feature.studio.ui.FlashcardEditDialog
import dev.pumpkinlabs.pulp.feature.studio.ui.NoteEditDialog

private const val TAB_OVERVIEW = 0
private const val TAB_NOTES = 1
private const val TAB_FLASHCARDS = 2
private const val TAB_SNIPPETS = 3
private const val TAB_HIGHLIGHTS = 4
private const val TAB_HISTORY = 5

@Composable
fun StudyDashboardScreen(onBack: () -> Unit, modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val app = remember(context) { context.applicationContext as android.app.Application }
    val vm: StudyDashboardViewModel = viewModel(factory = StudyDashboardViewModel.factory(app))
    val state by vm.state.collectAsStateWithLifecycle()
    var tab by remember { mutableIntStateOf(TAB_OVERVIEW) }
    var query by remember { mutableStateOf("") }
    var editingNote by remember { mutableStateOf<StudyNote?>(null) }
    var addingNote by remember { mutableStateOf(false) }
    var editingCard by remember { mutableStateOf<Flashcard?>(null) }
    var addingCard by remember { mutableStateOf(false) }
    var reviewing by remember { mutableStateOf(false) }
    var reviewQueue by remember { mutableStateOf<List<String>>(emptyList()) }
    var reviewIndex by remember { mutableIntStateOf(0) }
    var showBack by remember { mutableStateOf(false) }
    val tabs = listOf(
        str("Overview"),
        str("Notes"),
        str("Flashcards"),
        str("Snippets"),
        str("Highlights"),
        str("History"),
    )
    val stats = remember(state.sessions) { StudyCalculator.compute(state.sessions) }
    val dueCards = remember(state.flashcards) {
        state.flashcards.filter { it.dueAt <= System.currentTimeMillis() }.sortedBy { it.dueAt }
    }
    val goalProgress = remember(stats.todaySeconds, state.dailyGoalMinutes) {
        StudyCalculator.dailyGoalProgress(stats, state.dailyGoalMinutes)
    }
    val goalRemaining = remember(stats.todaySeconds, state.dailyGoalMinutes) {
        StudyCalculator.remainingGoalMinutes(stats, state.dailyGoalMinutes)
    }
    var showGoalDialog by remember { mutableStateOf(false) }
    val contextForShare = LocalContext.current
    val shareTitle = str("Share study summary")
    val nothingToExportMsg = str("Nothing to export yet")
    val noShareAppMsg = str("No app can share text")

    fun shareStudy() {
        val total = state.notes.size + state.flashcards.size + state.snippets.size +
            state.highlights.size + state.bookmarks.size
        if (total == 0) {
            android.widget.Toast.makeText(contextForShare, nothingToExportMsg, android.widget.Toast.LENGTH_SHORT).show()
            return
        }
        val summary = StudyExport.buildMarkdown(
            notes = state.notes,
            flashcards = state.flashcards,
            snippets = state.snippets,
            highlights = state.highlights,
            bookmarks = state.bookmarks,
            titleFor = { state.documentTitle(it) },
        )
        val send = Intent(Intent.ACTION_SEND).apply {
            type = "text/plain"
            putExtra(Intent.EXTRA_SUBJECT, "Pulp study export")
            putExtra(Intent.EXTRA_TEXT, summary)
        }
        runCatching {
            contextForShare.startActivity(Intent.createChooser(send, shareTitle))
        }.onFailure {
            android.widget.Toast.makeText(contextForShare, noShareAppMsg, android.widget.Toast.LENGTH_SHORT).show()
        }
    }

    fun startReview(queue: List<String>) {
        if (queue.isEmpty()) return
        reviewQueue = queue
        reviewIndex = 0
        showBack = false
        reviewing = true
        tab = TAB_FLASHCARDS
    }

    Column(modifier = modifier.fillMaxSize()) {
        PulpTopBar(
            title = str("Study"),
            onBack = onBack,
            actions = {
                IconButton(onClick = { shareStudy() }) {
                    Icon(Icons.Outlined.Share, contentDescription = str("Share study summary"))
                }
            },
        )
        Row(
            modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 16.dp, vertical = 8.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            tabs.forEachIndexed { i, label ->
                val count = when (i) {
                    TAB_NOTES -> state.notes.size
                    TAB_FLASHCARDS -> state.flashcards.size
                    TAB_SNIPPETS -> state.snippets.size
                    TAB_HIGHLIGHTS -> state.highlights.size
                    else -> 0
                }
                FilterChip(
                    selected = tab == i,
                    onClick = {
                        tab = i
                        reviewing = false
                        if (i == TAB_OVERVIEW || i == TAB_HISTORY) query = ""
                    },
                    label = { Text(if (count > 0) "$label ($count)" else label) },
                )
            }
        }
        if (tab in TAB_NOTES..TAB_HIGHLIGHTS && !reviewing) {
            OutlinedTextField(
                value = query,
                onValueChange = { query = it.take(120) },
                singleLine = true,
                leadingIcon = { Icon(Icons.Outlined.Search, contentDescription = null) },
                trailingIcon = {
                    if (query.isNotEmpty()) {
                        IconButton(onClick = { query = "" }) {
                            Icon(Icons.Outlined.Close, contentDescription = str("Clear"))
                        }
                    }
                },
                placeholder = { Text(str("Search notes, flashcards, snippets and highlights")) },
                modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 2.dp),
                shape = RoundedCornerShape(14.dp),
            )
        }
        when (tab) {
            TAB_OVERVIEW -> StudyOverview(
                state = state,
                stats = stats,
                dueCards = dueCards,
                goalProgress = goalProgress,
                goalRemainingMinutes = goalRemaining,
                onReview = { startReview(dueCards.map { it.id }) },
                onAddNote = { addingNote = true },
                onAddCard = { addingCard = true },
                onEditGoal = { showGoalDialog = true },
            )
            TAB_NOTES -> NotesTab(
                state = state,
                query = query,
                onAdd = { addingNote = true },
                onEdit = { editingNote = it },
                onDelete = { vm.deleteNote(it.id) },
            )
            TAB_FLASHCARDS -> if (reviewing) {
                val card = state.flashcards.firstOrNull { it.id == reviewQueue.getOrNull(reviewIndex) }
                if (card == null) {
                    reviewing = false
                } else {
                    ReviewCard(
                        card = card,
                        showBack = showBack,
                        onShowBack = { showBack = true },
                        onRate = { rating ->
                            vm.reviewCard(card.id, rating)
                            showBack = false
                            if (reviewIndex + 1 >= reviewQueue.size) reviewing = false else reviewIndex++
                        },
                        onClose = { reviewing = false },
                        progress = "${reviewIndex + 1} / ${reviewQueue.size}",
                    )
                }
            } else {
                FlashcardsTab(
                    state = state,
                    query = query,
                    dueCount = dueCards.size,
                    onAdd = { addingCard = true },
                    onEdit = { editingCard = it },
                    onDelete = { vm.deleteFlashcard(it.id) },
                    onReview = {
                        if (dueCards.isNotEmpty()) {
                            startReview(dueCards.map { it.id })
                        } else {
                            startReview(state.flashcards.sortedBy { it.dueAt }.map { it.id })
                        }
                    },
                )
            }
            TAB_SNIPPETS -> SnippetsTab(
                state = state,
                query = query,
                onDelete = { vm.deleteSnippet(it.id) },
            )
            TAB_HIGHLIGHTS -> HighlightsTab(
                state = state,
                query = query,
                onDelete = { vm.deleteHighlight(it.id) },
            )
            else -> HistoryTab(state = state, stats = stats)
        }
    }

    if (addingNote) {
        NoteEditDialog(
            null,
            state.documents,
            initialDocumentId = null,
            initialPageIndex = null,
            onSave = { vm.saveNote(it); addingNote = false },
            onDismiss = { addingNote = false },
        )
    }
    editingNote?.let { note ->
        NoteEditDialog(note, state.documents, onSave = { vm.saveNote(it); editingNote = null }, onDismiss = { editingNote = null })
    }
    if (addingCard) {
        FlashcardEditDialog(null, state.documents, onSave = { vm.saveFlashcard(it); addingCard = false }, onDismiss = { addingCard = false })
    }
    editingCard?.let { card ->
        FlashcardEditDialog(card, state.documents, onSave = { vm.saveFlashcard(it); editingCard = null }, onDismiss = { editingCard = null })
    }
    if (showGoalDialog) {
        DailyGoalDialog(
            currentMinutes = state.dailyGoalMinutes,
            onSelect = { minutes -> vm.setDailyGoal(minutes); showGoalDialog = false },
            onDismiss = { showGoalDialog = false },
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun DailyGoalDialog(currentMinutes: Int, onSelect: (Int) -> Unit, onDismiss: () -> Unit) {
    val goals = listOf(10, 20, 30, 45, 60, 90)
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(str("Daily study goal")) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(
                    str("A gentle target for time spent reading and studying today. Tracked only on this device."),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    goals.forEach { minutes ->
                        FilterChip(
                            selected = currentMinutes == minutes,
                            onClick = { onSelect(minutes) },
                            label = { Text(str("%1\$d min", minutes)) },
                        )
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text(str("Close")) } },
    )
}

@Composable
private fun StudyOverview(
    state: StudyUiState,
    stats: StudyStatistics,
    dueCards: List<Flashcard>,
    goalProgress: Float,
    goalRemainingMinutes: Int,
    onReview: () -> Unit,
    onAddNote: () -> Unit,
    onAddCard: () -> Unit,
    onEditGoal: () -> Unit,
) {
    val opened = remember(state.documents) {
        state.documents.filter { it.readingProgress > 0f || it.lastOpenedAt != null }
    }
    val important = remember(state.bookmarks) {
        state.bookmarks.filter { it.kind == BookmarkKind.IMPORTANT_PAGE }
    }
    LazyColumn(contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        item {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    StatCard(str("Notes"), state.notes.size.toString(), Modifier.weight(1f), MaterialTheme.colorScheme.primaryContainer)
                    StatCard(str("Highlights"), state.highlights.size.toString(), Modifier.weight(1f), MaterialTheme.colorScheme.secondaryContainer)
                }
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    StatCard(str("Flashcards"), state.flashcards.size.toString(), Modifier.weight(1f), MaterialTheme.colorScheme.tertiaryContainer)
                    StatCard(str("Due"), dueCards.size.toString(), Modifier.weight(1f), MaterialTheme.colorScheme.surfaceContainerHigh)
                }
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    StatCard(str("Snippets"), state.snippets.size.toString(), Modifier.weight(1f), MaterialTheme.colorScheme.surfaceContainerHigh)
                    StatCard(str("Bookmarks"), state.bookmarks.size.toString(), Modifier.weight(1f), MaterialTheme.colorScheme.surfaceContainerHigh)
                }
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    StatCard(str("Today"), Formats.duration(stats.todaySeconds), Modifier.weight(1f), MaterialTheme.colorScheme.surfaceContainerHigh)
                    StatCard(
                        str("Streak"),
                        if (stats.streakDays > 0) str("%1\$d days", stats.streakDays) else "—",
                        Modifier.weight(1f),
                        MaterialTheme.colorScheme.surfaceContainerHigh,
                    )
                }
            }
        }
        item {
            Surface(shape = RoundedCornerShape(18.dp), color = MaterialTheme.colorScheme.secondaryContainer, modifier = Modifier.fillMaxWidth()) {
                Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(7.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text(
                            str("Daily study goal"),
                            style = MaterialTheme.typography.titleMedium,
                            modifier = Modifier.weight(1f),
                        )
                        TextButton(onClick = onEditGoal) { Text(str("Edit goal")) }
                    }
                    Text(
                        str("%1\$d of %2\$d min today", (stats.todaySeconds / 60).toInt(), state.dailyGoalMinutes),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSecondaryContainer.copy(alpha = 0.85f),
                    )
                    LinearProgressIndicator(
                        progress = { goalProgress },
                        modifier = Modifier.fillMaxWidth().height(7.dp).clip(RoundedCornerShape(6.dp)),
                    )
                    Text(
                        if (goalProgress >= 1f) str("Goal reached — nice work today.")
                        else str("%1\$d min left to reach today's goal.", goalRemainingMinutes),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSecondaryContainer.copy(alpha = 0.85f),
                    )
                }
            }
        }
        item {
            Surface(shape = RoundedCornerShape(18.dp), color = MaterialTheme.colorScheme.primaryContainer, modifier = Modifier.fillMaxWidth()) {
                Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        if (dueCards.isEmpty()) str("All caught up") else str("%1\$d flashcards are due for review", dueCards.size),
                        style = MaterialTheme.typography.titleMedium,
                        color = MaterialTheme.colorScheme.onPrimaryContainer,
                    )
                    Text(
                        str("Today: %1\$s · Streak: %2\$d days", Formats.duration(stats.todaySeconds), stats.streakDays) +
                            " · " + str("Total study time") + ": " + Formats.duration(stats.totalSeconds),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.85f),
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        if (dueCards.isNotEmpty()) {
                            Button(onClick = onReview) { Text(str("Review now")) }
                        }
                        OutlinedButton(onClick = onAddNote) { Text(str("Add note")) }
                        OutlinedButton(onClick = onAddCard) { Text(str("Create flashcard")) }
                    }
                }
            }
        }
        if (opened.isNotEmpty()) {
            item {
                Text(
                    str("Reading progress"),
                    style = MaterialTheme.typography.titleMedium,
                    modifier = Modifier.padding(top = 4.dp),
                )
            }
            items(opened, key = { "doc-${it.id}" }) { doc ->
                Surface(shape = RoundedCornerShape(16.dp), tonalElevation = 1.dp, modifier = Modifier.fillMaxWidth()) {
                    Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text(doc.title, style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        LinearProgressIndicator(
                            progress = { doc.readingProgress.coerceIn(0f, 1f) },
                            modifier = Modifier.fillMaxWidth().height(5.dp).clip(RoundedCornerShape(4.dp)),
                        )
                        Text(
                            "${str("Page %1\$d of %2\$d", doc.lastPage + 1, doc.pageCount.coerceAtLeast(1))} · ${(doc.readingProgress * 100).toInt()}%",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }
        }
        if (important.isNotEmpty()) {
            item {
                Text(
                    str("Important pages"),
                    style = MaterialTheme.typography.titleMedium,
                    modifier = Modifier.padding(top = 4.dp),
                )
            }
            items(important, key = { "bm-${it.id}" }) { b ->
                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp)) {
                    Icon(Icons.Outlined.AutoStories, contentDescription = null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(10.dp))
                    Column(modifier = Modifier.weight(1f)) {
                        Text(state.documentTitle(b.documentId), style = MaterialTheme.typography.bodyMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text(str("Page %1\$d", b.pageIndex + 1), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            }
        }
        if (state.notes.isEmpty() && state.highlights.isEmpty() && state.flashcards.isEmpty() &&
            state.bookmarks.isEmpty() && state.snippets.isEmpty()
        ) {
            item {
                EmptyState(
                    icon = Icons.Outlined.AutoStories,
                    title = str("Your study workspace is empty"),
                    body = str("Open a document, add notes, highlights and flashcards, and they will appear here."),
                )
            }
        }
        item { Spacer(Modifier.height(24.dp)) }
    }
}

@Composable
private fun StatCard(label: String, value: String, modifier: Modifier = Modifier, containerColor: Color? = null) {
    Surface(
        shape = RoundedCornerShape(16.dp),
        color = containerColor ?: MaterialTheme.colorScheme.surface,
        tonalElevation = if (containerColor == null) 1.dp else 0.dp,
        modifier = modifier,
    ) {
        Column(modifier = Modifier.padding(14.dp)) {
            Text(value, style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.SemiBold)
            Text(label, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

@Composable
private fun ListHeader(title: String, countText: String?, action: (@Composable () -> Unit)? = null) {
    Row(
        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.titleMedium)
            if (!countText.isNullOrBlank()) {
                Text(countText, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
        action?.invoke()
    }
}

@Composable
private fun NotesTab(
    state: StudyUiState,
    query: String,
    onAdd: () -> Unit,
    onEdit: (StudyNote) -> Unit,
    onDelete: (StudyNote) -> Unit,
) {
    val filtered = remember(state.notes, query) { StudyFilters.notes(state.notes, query) }
    Column(modifier = Modifier.fillMaxSize()) {
        ListHeader(
            title = str("Notes"),
            countText = if (query.isNotBlank()) "${filtered.size} / ${state.notes.size}" else null,
        ) {
            OutlinedButton(onClick = onAdd) {
                Icon(Icons.Outlined.Add, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(6.dp))
                Text(str("Add note"))
            }
        }
        when {
            state.notes.isEmpty() -> EmptyState(
                Icons.Outlined.Notes,
                str("No notes yet"),
                str("Write notes from the reader, from selected text, or right here."),
                modifier = Modifier.weight(1f),
            )
            filtered.isEmpty() -> EmptyState(
                Icons.Outlined.Search,
                str("No results"),
                str("Try a different search."),
                modifier = Modifier.weight(1f),
            )
            else -> LazyColumn(contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                items(filtered, key = { it.id }) { note ->
                    Surface(
                        shape = RoundedCornerShape(16.dp),
                        tonalElevation = 1.dp,
                        modifier = Modifier.fillMaxWidth().clickable { onEdit(note) },
                    ) {
                        Column(modifier = Modifier.padding(14.dp)) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(note.title, style = MaterialTheme.typography.titleSmall, maxLines = 2, overflow = TextOverflow.Ellipsis)
                                    Text(
                                        state.documentTitle(note.documentId) +
                                            (note.pageIndex?.let { " · " + str("Page %1\$d", it + 1) } ?: "") +
                                            " · " + Formats.date(note.updatedAt),
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                }
                                IconButton(onClick = { onEdit(note) }) {
                                    Icon(Icons.Outlined.Edit, contentDescription = str("Edit"), modifier = Modifier.size(19.dp))
                                }
                                IconButton(onClick = { onDelete(note) }) {
                                    Icon(Icons.Outlined.DeleteOutline, contentDescription = str("Delete"), modifier = Modifier.size(19.dp))
                                }
                            }
                            if (note.body.isNotBlank()) {
                                Spacer(Modifier.height(6.dp))
                                Text(
                                    note.body,
                                    style = MaterialTheme.typography.bodySmall,
                                    maxLines = 4,
                                    overflow = TextOverflow.Ellipsis,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                            if (note.tags.isNotEmpty()) {
                                Spacer(Modifier.height(4.dp))
                                Text(
                                    note.tags.joinToString(" ") { "#$it" },
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.primary,
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun FlashcardsTab(
    state: StudyUiState,
    query: String,
    dueCount: Int,
    onAdd: () -> Unit,
    onEdit: (Flashcard) -> Unit,
    onDelete: (Flashcard) -> Unit,
    onReview: () -> Unit,
) {
    val filtered = remember(state.flashcards, query) { StudyFilters.flashcards(state.flashcards, query) }
    Column(modifier = Modifier.fillMaxSize()) {
        ListHeader(
            title = if (dueCount > 0) str("%1\$d due", dueCount) else str("No cards due"),
            countText = if (query.isNotBlank()) "${filtered.size} / ${state.flashcards.size}" else null,
        ) {
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                if (state.flashcards.isNotEmpty()) {
                    OutlinedButton(onClick = onReview) { Text(if (dueCount > 0) str("Review now") else str("Practice")) }
                }
                OutlinedButton(onClick = onAdd) {
                    Icon(Icons.Outlined.Add, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(4.dp))
                    Text(str("Add"))
                }
            }
        }
        when {
            state.flashcards.isEmpty() -> EmptyState(
                Icons.Outlined.Style,
                str("No flashcards yet"),
                str("Turn key facts into flashcards and review them at a calm, spaced pace."),
                modifier = Modifier.weight(1f),
                actionLabel = str("Create flashcard"),
                onAction = onAdd,
            )
            filtered.isEmpty() -> EmptyState(
                Icons.Outlined.Search,
                str("No results"),
                str("Try a different search."),
                modifier = Modifier.weight(1f),
            )
            else -> LazyColumn(contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                items(filtered, key = { it.id }) { card ->
                    Surface(
                        shape = RoundedCornerShape(16.dp),
                        tonalElevation = 1.dp,
                        modifier = Modifier.fillMaxWidth().clickable { onEdit(card) },
                    ) {
                        Row(modifier = Modifier.padding(14.dp), verticalAlignment = Alignment.CenterVertically) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(card.front, style = MaterialTheme.typography.titleSmall, maxLines = 2, overflow = TextOverflow.Ellipsis)
                                if (card.back.isNotBlank()) {
                                    Text(
                                        card.back,
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                }
                                Text(
                                    state.documentTitle(card.documentId) + " · " + if (card.dueAt <= System.currentTimeMillis()) {
                                        str("Due")
                                    } else {
                                        java.text.DateFormat.getDateInstance(java.text.DateFormat.MEDIUM).format(java.util.Date(card.dueAt))
                                    },
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                            IconButton(onClick = { onEdit(card) }) {
                                Icon(Icons.Outlined.Edit, contentDescription = str("Edit"), modifier = Modifier.size(19.dp))
                            }
                            IconButton(onClick = { onDelete(card) }) {
                                Icon(Icons.Outlined.DeleteOutline, contentDescription = str("Delete"), modifier = Modifier.size(19.dp))
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun ReviewCard(
    card: Flashcard,
    showBack: Boolean,
    onShowBack: () -> Unit,
    onRate: (FlashcardRating) -> Unit,
    onClose: () -> Unit,
    progress: String,
) {
    val now = System.currentTimeMillis()
    Column(
        modifier = Modifier.fillMaxSize().padding(16.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text(progress, style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.weight(1f))
            TextButton(onClick = onClose) { Text(str("Close")) }
        }
        Surface(shape = RoundedCornerShape(22.dp), tonalElevation = 2.dp, modifier = Modifier.fillMaxWidth().weight(1f)) {
            Column(
                modifier = Modifier.fillMaxSize().padding(24.dp).verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.Center,
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Text(str("Flashcard front"), style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.primary)
                Spacer(Modifier.height(12.dp))
                Text(card.front, style = MaterialTheme.typography.headlineSmall)
                if (showBack) {
                    Spacer(Modifier.height(24.dp))
                    Text(str("Flashcard back"), style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.primary)
                    Spacer(Modifier.height(8.dp))
                    Text(card.back.ifBlank { "—" }, style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        }
        if (!showBack) {
            Button(onClick = onShowBack, modifier = Modifier.fillMaxWidth()) { Text(str("Show answer")) }
        } else {
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                FlashcardRating.values().forEach { rating ->
                    val label = when (rating) {
                        FlashcardRating.AGAIN -> str("Again")
                        FlashcardRating.HARD -> str("Hard")
                        FlashcardRating.GOOD -> str("Good")
                        FlashcardRating.EASY -> str("Easy")
                    }
                    OutlinedButton(
                        onClick = { onRate(rating) },
                        modifier = Modifier.weight(1f),
                        contentPadding = PaddingValues(horizontal = 4.dp, vertical = 10.dp),
                    ) {
                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            Text(label, style = MaterialTheme.typography.labelLarge)
                            Text(
                                FlashcardScheduler.nextIntervalLabel(card, rating, now),
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun SnippetsTab(state: StudyUiState, query: String, onDelete: (TextSnippet) -> Unit) {
    val context = LocalContext.current
    val copiedLabel = str("Copied")
    val filtered = remember(state.snippets, query) { StudyFilters.snippets(state.snippets, query) }
    Column(modifier = Modifier.fillMaxSize()) {
        ListHeader(
            title = str("Snippets"),
            countText = if (query.isNotBlank()) "${filtered.size} / ${state.snippets.size}" else null,
        )
        when {
            state.snippets.isEmpty() -> EmptyState(
                Icons.Outlined.TextSnippet,
                str("No snippets yet"),
                str("Select text in a document and tap Save snippet to keep key passages for review."),
                modifier = Modifier.weight(1f),
            )
            filtered.isEmpty() -> EmptyState(
                Icons.Outlined.Search,
                str("No results"),
                str("Try a different search."),
                modifier = Modifier.weight(1f),
            )
            else -> LazyColumn(contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                items(filtered, key = { it.id }) { snippet ->
                    Surface(shape = RoundedCornerShape(16.dp), tonalElevation = 1.dp, modifier = Modifier.fillMaxWidth()) {
                        Row(modifier = Modifier.padding(14.dp), verticalAlignment = Alignment.Top) {
                            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                Text(snippet.text, style = MaterialTheme.typography.bodyMedium, maxLines = 6, overflow = TextOverflow.Ellipsis)
                                Text(
                                    state.documentTitle(snippet.documentId) + " · " + str("Page %1\$d", snippet.pageIndex + 1) +
                                        " · " + Formats.date(snippet.createdAt),
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                            IconButton(onClick = {
                                val manager = context.getSystemService(ClipboardManager::class.java)
                                manager?.setPrimaryClip(ClipData.newPlainText("Pulp snippet", snippet.text))
                                android.widget.Toast.makeText(context, copiedLabel, android.widget.Toast.LENGTH_SHORT).show()
                            }) {
                                Icon(Icons.Outlined.ContentCopy, contentDescription = str("Copy"), modifier = Modifier.size(19.dp))
                            }
                            IconButton(onClick = { onDelete(snippet) }) {
                                Icon(Icons.Outlined.DeleteOutline, contentDescription = str("Delete"), modifier = Modifier.size(19.dp))
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun HighlightsTab(state: StudyUiState, query: String, onDelete: (AnnotationSummary) -> Unit) {
    val filtered = remember(state.highlights, query) { StudyFilters.highlights(state.highlights, query) }
    Column(modifier = Modifier.fillMaxSize()) {
        ListHeader(
            title = str("Highlights"),
            countText = if (query.isNotBlank()) "${filtered.size} / ${state.highlights.size}" else null,
        )
        when {
            state.highlights.isEmpty() -> EmptyState(
                Icons.Outlined.AutoStories,
                str("No highlights yet"),
                str("Select text or use a highlighter while reading, and highlights will appear here."),
                modifier = Modifier.weight(1f),
            )
            filtered.isEmpty() -> EmptyState(
                Icons.Outlined.Search,
                str("No results"),
                str("Try a different search."),
                modifier = Modifier.weight(1f),
            )
            else -> LazyColumn(contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                items(filtered, key = { it.id }) { highlight ->
                    Surface(shape = RoundedCornerShape(16.dp), tonalElevation = 1.dp, modifier = Modifier.fillMaxWidth()) {
                        Row(modifier = Modifier.padding(14.dp), verticalAlignment = Alignment.Top) {
                            Box(
                                modifier = Modifier
                                    .padding(top = 4.dp)
                                    .size(12.dp)
                                    .clip(CircleShape)
                                    .background(Color(ColorPalette.opaque(highlight.colorArgb).toInt())),
                            )
                            Spacer(Modifier.width(10.dp))
                            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                Text(
                                    highlight.text.ifBlank { str("Highlight") },
                                    style = MaterialTheme.typography.bodyMedium,
                                    maxLines = 4,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                Text(
                                    state.documentTitle(highlight.documentId) + " · " + str("Page %1\$d", highlight.pageIndex + 1),
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                            IconButton(onClick = { onDelete(highlight) }) {
                                Icon(Icons.Outlined.DeleteOutline, contentDescription = str("Delete"), modifier = Modifier.size(19.dp))
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun HistoryTab(state: StudyUiState, stats: StudyStatistics) {
    if (state.sessions.isEmpty()) {
        EmptyState(
            Icons.Outlined.History,
            str("No study sessions yet"),
            str("Reading sessions are tracked locally while you study. Nothing leaves this device."),
            modifier = Modifier.fillMaxSize(),
        )
        return
    }
    val formatter = remember { java.text.DateFormat.getDateTimeInstance(java.text.DateFormat.MEDIUM, java.text.DateFormat.SHORT) }
    LazyColumn(contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        item {
            Surface(
                shape = RoundedCornerShape(16.dp),
                color = MaterialTheme.colorScheme.surfaceContainerHigh,
                modifier = Modifier.fillMaxWidth().padding(bottom = 4.dp),
            ) {
                Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(
                        str("Total study time") + ": " + Formats.duration(stats.totalSeconds),
                        style = MaterialTheme.typography.titleMedium,
                    )
                    Text(
                        str("Today: %1\$s · Streak: %2\$d days", Formats.duration(stats.todaySeconds), stats.streakDays) +
                            " · " + str("%1\$d active days", stats.activeDays),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }
        items(state.sessions, key = { it.id }) { s ->
            Surface(shape = RoundedCornerShape(14.dp), tonalElevation = 1.dp, modifier = Modifier.fillMaxWidth()) {
                Row(modifier = Modifier.padding(14.dp), verticalAlignment = Alignment.CenterVertically) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            state.documentTitle(s.documentId),
                            style = MaterialTheme.typography.titleSmall,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        Text(
                            formatter.format(java.util.Date(s.startedAt)) + (if (s.endedAt == null) " · " + str("In progress") else ""),
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    Column(horizontalAlignment = Alignment.End) {
                        Text(Formats.duration(s.durationSeconds), style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.primary)
                        Text(
                            str("%1\$d pages", s.pagesVisited),
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }
        }
    }
}
