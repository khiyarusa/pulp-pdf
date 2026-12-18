package dev.pumpkinlabs.pulp.feature.studio.study

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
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
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.AutoStories
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.History
import androidx.compose.material.icons.outlined.Notes
import androidx.compose.material.icons.outlined.Style
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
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
import dev.pumpkinlabs.pulp.core.common.model.BookmarkKind
import dev.pumpkinlabs.pulp.core.common.model.Flashcard
import dev.pumpkinlabs.pulp.core.common.model.FlashcardRating
import dev.pumpkinlabs.pulp.core.common.model.StudyNote
import dev.pumpkinlabs.pulp.core.common.study.FlashcardScheduler
import dev.pumpkinlabs.pulp.core.ui.components.EmptyState
import dev.pumpkinlabs.pulp.core.ui.components.PulpTopBar
import dev.pumpkinlabs.pulp.core.ui.i18n.str
import dev.pumpkinlabs.pulp.core.ui.util.Formats
import dev.pumpkinlabs.pulp.feature.studio.ui.FlashcardEditDialog
import dev.pumpkinlabs.pulp.feature.studio.ui.NoteEditDialog
import java.util.Calendar

@Composable
fun StudyDashboardScreen(onBack: () -> Unit, modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val app = remember(context) { context.applicationContext as android.app.Application }
    val vm: StudyDashboardViewModel = viewModel(factory = StudyDashboardViewModel.factory(app))
    val state by vm.state.collectAsStateWithLifecycle()
    var tab by remember { mutableIntStateOf(0) }
    var editingNote by remember { mutableStateOf<StudyNote?>(null) }
    var addingNote by remember { mutableStateOf(false) }
    var editingCard by remember { mutableStateOf<Flashcard?>(null) }
    var addingCard by remember { mutableStateOf(false) }
    var reviewing by remember { mutableStateOf(false) }
    var reviewQueue by remember { mutableStateOf<List<String>>(emptyList()) }
    var reviewIndex by remember { mutableIntStateOf(0) }
    var showBack by remember { mutableStateOf(false) }
    val tabs = listOf(str("Overview"), str("Notes"), str("Flashcards"), str("History"))

    Column(modifier = modifier.fillMaxSize()) {
        PulpTopBar(title = str("Study"), onBack = onBack)
        Row(
            modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 16.dp, vertical = 8.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            tabs.forEachIndexed { i, label -> FilterChip(selected = tab == i, onClick = { tab = i; reviewing = false }, label = { Text(label) }) }
        }
        when (tab) {
            0 -> StudyOverview(state, onReview = {
                val due = state.dueCards
                if (due.isNotEmpty()) {
                    reviewQueue = due.map { it.id }
                    reviewIndex = 0
                    showBack = false
                    reviewing = true
                    tab = 2
                }
            }, onAddNote = { addingNote = true }, onAddCard = { addingCard = true })
            1 -> NotesTab(state, onAdd = { addingNote = true }, onEdit = { editingNote = it }, onDelete = { vm.deleteNote(it.id) })
            2 -> if (reviewing) {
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
                FlashcardsTab(state, onAdd = { addingCard = true }, onEdit = { editingCard = it }, onDelete = { vm.deleteFlashcard(it.id) }, onReview = {
                    val due = state.dueCards
                    if (due.isNotEmpty()) {
                        reviewQueue = due.map { it.id }
                        reviewIndex = 0
                        showBack = false
                        reviewing = true
                    } else {
                        reviewQueue = state.flashcards.sortedBy { it.dueAt }.map { it.id }
                        reviewIndex = 0
                        showBack = false
                        reviewing = reviewQueue.isNotEmpty()
                    }
                })
            }
            else -> HistoryTab(state)
        }
    }

    if (addingNote) {
        NoteEditDialog(null, state.documents, initialDocumentId = null, initialPageIndex = null, onSave = { vm.saveNote(it); addingNote = false }, onDismiss = { addingNote = false })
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
}

@Composable
private fun StudyOverview(state: StudyUiState, onReview: () -> Unit, onAddNote: () -> Unit, onAddCard: () -> Unit) {
    LazyColumn(contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        item {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    StatCard(str("Notes"), state.notes.size.toString(), Modifier.weight(1f))
                    StatCard(str("Highlights"), state.highlights.size.toString(), Modifier.weight(1f))
                }
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    StatCard(str("Flashcards"), state.flashcards.size.toString(), Modifier.weight(1f))
                    StatCard(str("Due"), state.dueCards.size.toString(), Modifier.weight(1f))
                }
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    StatCard(str("Bookmarks"), state.bookmarks.size.toString(), Modifier.weight(1f))
                    StatCard(str("Study time"), Formats.duration(state.totalStudySeconds), Modifier.weight(1f))
                }
            }
        }
        item {
            Surface(shape = RoundedCornerShape(18.dp), color = MaterialTheme.colorScheme.primaryContainer, modifier = Modifier.fillMaxWidth()) {
                Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        if (state.dueCards.isEmpty()) str("All caught up") else str("%1\$d flashcards are due for review", state.dueCards.size),
                        style = MaterialTheme.typography.titleMedium,
                        color = MaterialTheme.colorScheme.onPrimaryContainer,
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        if (state.dueCards.isNotEmpty()) {
                            Button(onClick = onReview) { Text(str("Review now")) }
                        }
                        OutlinedButton(onClick = onAddNote) { Text(str("Add note")) }
                        OutlinedButton(onClick = onAddCard) { Text(str("Create flashcard")) }
                    }
                }
            }
        }
        if (state.documents.isNotEmpty()) {
            item { Text(str("Reading progress"), style = MaterialTheme.typography.titleMedium, modifier = Modifier.padding(top = 4.dp)) }
            items(state.documents.filter { it.readingProgress > 0f || it.lastOpenedAt != null }, key = { "doc-${it.id}" }) { doc ->
                Surface(shape = RoundedCornerShape(16.dp), tonalElevation = 1.dp, modifier = Modifier.fillMaxWidth()) {
                    Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text(doc.title, style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        LinearProgressIndicator(progress = { doc.readingProgress.coerceIn(0f, 1f) }, modifier = Modifier.fillMaxWidth().height(5.dp).clip(RoundedCornerShape(4.dp)))
                        Text(
                            "${str("Page %1\$d of %2\$d", doc.lastPage + 1, doc.pageCount.coerceAtLeast(1))} · ${(doc.readingProgress * 100).toInt()}%",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }
        }
        val important = state.bookmarks.filter { it.kind == BookmarkKind.IMPORTANT_PAGE }
        if (important.isNotEmpty()) {
            item { Text(str("Important pages"), style = MaterialTheme.typography.titleMedium, modifier = Modifier.padding(top = 4.dp)) }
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
        if (state.notes.isEmpty() && state.highlights.isEmpty() && state.flashcards.isEmpty() && state.bookmarks.isEmpty()) {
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
private fun StatCard(label: String, value: String, modifier: Modifier = Modifier) {
    Surface(shape = RoundedCornerShape(16.dp), tonalElevation = 1.dp, modifier = modifier) {
        Column(modifier = Modifier.padding(14.dp)) {
            Text(value, style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.SemiBold)
            Text(label, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

@Composable
private fun NotesTab(state: StudyUiState, onAdd: () -> Unit, onEdit: (StudyNote) -> Unit, onDelete: (StudyNote) -> Unit) {
    Column(modifier = Modifier.fillMaxSize()) {
        Row(modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(str("Notes"), style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
            OutlinedButton(onClick = onAdd) {
                Icon(Icons.Outlined.Add, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(6.dp))
                Text(str("Add note"))
            }
        }
        if (state.notes.isEmpty()) {
            EmptyState(Icons.Outlined.Notes, str("No notes yet"), str("Write notes from the reader, from selected text, or right here."), modifier = Modifier.weight(1f))
        } else {
            LazyColumn(contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                items(state.notes, key = { it.id }) { note ->
                    Surface(shape = RoundedCornerShape(16.dp), tonalElevation = 1.dp, modifier = Modifier.fillMaxWidth().clickable { onEdit(note) }) {
                        Column(modifier = Modifier.padding(14.dp)) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(note.title, style = MaterialTheme.typography.titleSmall, maxLines = 2, overflow = TextOverflow.Ellipsis)
                                    Text(
                                        state.documentTitle(note.documentId) + (note.pageIndex?.let { " · " + str("Page %1\$d", it + 1) } ?: "") + " · " + Formats.date(note.updatedAt),
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        maxLines = 1, overflow = TextOverflow.Ellipsis,
                                    )
                                }
                                IconButton(onClick = { onEdit(note) }) { Icon(Icons.Outlined.Edit, contentDescription = str("Edit"), modifier = Modifier.size(19.dp)) }
                                IconButton(onClick = { onDelete(note) }) { Icon(Icons.Outlined.DeleteOutline, contentDescription = str("Delete"), modifier = Modifier.size(19.dp)) }
                            }
                            if (note.body.isNotBlank()) {
                                Spacer(Modifier.height(6.dp))
                                Text(note.body, style = MaterialTheme.typography.bodySmall, maxLines = 4, overflow = TextOverflow.Ellipsis, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                            if (note.tags.isNotEmpty()) {
                                Spacer(Modifier.height(4.dp))
                                Text(note.tags.joinToString(" ") { "#$it" }, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.primary)
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun FlashcardsTab(state: StudyUiState, onAdd: () -> Unit, onEdit: (Flashcard) -> Unit, onDelete: (Flashcard) -> Unit, onReview: () -> Unit) {
    Column(modifier = Modifier.fillMaxSize()) {
        Row(modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(
                if (state.dueCards.isNotEmpty()) str("%1\$d due", state.dueCards.size) else str("No cards due"),
                style = MaterialTheme.typography.titleMedium,
                modifier = Modifier.weight(1f),
            )
            if (state.flashcards.isNotEmpty()) {
                OutlinedButton(onClick = onReview, modifier = Modifier.padding(end = 6.dp)) { Text(if (state.dueCards.isNotEmpty()) str("Review now") else str("Practice")) }
            }
            OutlinedButton(onClick = onAdd) {
                Icon(Icons.Outlined.Add, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(4.dp))
                Text(str("Add"))
            }
        }
        if (state.flashcards.isEmpty()) {
            EmptyState(Icons.Outlined.Style, str("No flashcards yet"), str("Turn key facts into flashcards and review them at a calm, spaced pace."), modifier = Modifier.weight(1f), actionLabel = str("Create flashcard"), onAction = onAdd)
        } else {
            LazyColumn(contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                items(state.flashcards, key = { it.id }) { card ->
                    Surface(shape = RoundedCornerShape(16.dp), tonalElevation = 1.dp, modifier = Modifier.fillMaxWidth().clickable { onEdit(card) }) {
                        Row(modifier = Modifier.padding(14.dp), verticalAlignment = Alignment.CenterVertically) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(card.front, style = MaterialTheme.typography.titleSmall, maxLines = 2, overflow = TextOverflow.Ellipsis)
                                if (card.back.isNotBlank()) Text(card.back, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                Text(
                                    state.documentTitle(card.documentId) + " · " + if (card.dueAt <= System.currentTimeMillis()) str("Due") else java.text.DateFormat.getDateInstance(java.text.DateFormat.MEDIUM).format(java.util.Date(card.dueAt)),
                                    style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                            IconButton(onClick = { onEdit(card) }) { Icon(Icons.Outlined.Edit, contentDescription = str("Edit"), modifier = Modifier.size(19.dp)) }
                            IconButton(onClick = { onDelete(card) }) { Icon(Icons.Outlined.DeleteOutline, contentDescription = str("Delete"), modifier = Modifier.size(19.dp)) }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun ReviewCard(card: Flashcard, showBack: Boolean, onShowBack: () -> Unit, onRate: (FlashcardRating) -> Unit, onClose: () -> Unit, progress: String) {
    val now = System.currentTimeMillis()
    Column(modifier = Modifier.fillMaxSize().padding(16.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text(progress, style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.weight(1f))
            TextButton(onClick = onClose) { Text(str("Close")) }
        }
        Surface(shape = RoundedCornerShape(22.dp), tonalElevation = 2.dp, modifier = Modifier.fillMaxWidth().weight(1f)) {
            Column(modifier = Modifier.fillMaxSize().padding(24.dp).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.Center, horizontalAlignment = Alignment.CenterHorizontally) {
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
                    OutlinedButton(onClick = { onRate(rating) }, modifier = Modifier.weight(1f), contentPadding = PaddingValues(horizontal = 4.dp, vertical = 10.dp)) {
                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            Text(label, style = MaterialTheme.typography.labelLarge)
                            Text(FlashcardScheduler.nextIntervalLabel(card, rating, now), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun HistoryTab(state: StudyUiState) {
    if (state.sessions.isEmpty()) {
        EmptyState(Icons.Outlined.History, str("No study sessions yet"), str("Reading sessions are tracked locally while you study. Nothing leaves this device."), modifier = Modifier.fillMaxSize())
        return
    }
    val formatter = remember { java.text.DateFormat.getDateTimeInstance(java.text.DateFormat.MEDIUM, java.text.DateFormat.SHORT) }
    LazyColumn(contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        item {
            Text(
                str("Total study time") + ": " + Formats.duration(state.totalStudySeconds),
                style = MaterialTheme.typography.titleMedium,
                modifier = Modifier.padding(bottom = 4.dp),
            )
        }
        items(state.sessions, key = { it.id }) { s ->
            Surface(shape = RoundedCornerShape(14.dp), tonalElevation = 1.dp, modifier = Modifier.fillMaxWidth()) {
                Row(modifier = Modifier.padding(14.dp), verticalAlignment = Alignment.CenterVertically) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(state.documentTitle(s.documentId), style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text(formatter.format(java.util.Date(s.startedAt)) + (if (s.endedAt == null) " · " + str("In progress") else ""), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    Column(horizontalAlignment = Alignment.End) {
                        Text(Formats.duration(s.durationSeconds), style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.primary)
                        Text(str("%1\$d pages", s.pagesVisited), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            }
        }
    }
}
