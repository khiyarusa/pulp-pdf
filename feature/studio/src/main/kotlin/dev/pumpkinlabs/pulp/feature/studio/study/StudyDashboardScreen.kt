package dev.pumpkinlabs.pulp.feature.studio.study

import android.content.ClipData
import android.content.Intent
import android.content.ClipboardManager
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Canvas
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
import androidx.compose.foundation.layout.fillMaxHeight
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
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.ContentCopy
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.History
import androidx.compose.material.icons.outlined.PictureAsPdf
import androidx.compose.material.icons.outlined.Notes
import androidx.compose.material.icons.outlined.OpenInNew
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material.icons.outlined.Share
import androidx.compose.material.icons.outlined.Style
import androidx.compose.material.icons.outlined.TextSnippet
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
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
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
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
import dev.pumpkinlabs.pulp.core.common.study.DayActivity
import dev.pumpkinlabs.pulp.core.common.study.FlashcardScheduler
import dev.pumpkinlabs.pulp.core.common.study.StudyCalculator
import dev.pumpkinlabs.pulp.core.common.study.FlashcardCsvExport
import dev.pumpkinlabs.pulp.core.common.study.StudyExport
import dev.pumpkinlabs.pulp.core.common.study.StudyFilters
import dev.pumpkinlabs.pulp.core.common.study.StudyStatistics
import dev.pumpkinlabs.pulp.core.ui.components.EmptyState
import dev.pumpkinlabs.pulp.core.ui.components.PulpSearchField
import dev.pumpkinlabs.pulp.core.ui.components.PulpSkeleton
import dev.pumpkinlabs.pulp.core.ui.components.rememberPulpPulseAlpha
import dev.pumpkinlabs.pulp.core.ui.components.PulpTopBar
import dev.pumpkinlabs.pulp.core.ui.components.pulpClickable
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
fun StudyDashboardScreen(
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
    onOpenDocument: (String, Int?) -> Unit = { _, _ -> },
) {
    val context = LocalContext.current
    val app = remember(context) { context.applicationContext as android.app.Application }
    val vm: StudyDashboardViewModel = viewModel(factory = StudyDashboardViewModel.factory(app))
    val state by vm.state.collectAsStateWithLifecycle()
    var tab by remember { mutableIntStateOf(TAB_OVERVIEW) }
    var query by remember { mutableStateOf("") }
    var documentFilter by remember { mutableStateOf<String?>(null) }
    var editingNote by remember { mutableStateOf<StudyNote?>(null) }
    var addingNote by remember { mutableStateOf(false) }
    var editingCard by remember { mutableStateOf<Flashcard?>(null) }
    var addingCard by remember { mutableStateOf(false) }
    var reviewing by remember { mutableStateOf(false) }
    var reviewQueue by remember { mutableStateOf<List<String>>(emptyList()) }
    var reviewIndex by remember { mutableIntStateOf(0) }
    var showBack by remember { mutableStateOf(false) }
    var reviewSummary by remember { mutableStateOf<Pair<Int, Int>?>(null) }
    var reviewReviewed by remember { mutableIntStateOf(0) }
    var reviewAgainCount by remember { mutableIntStateOf(0) }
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
    val scopedAllCards = remember(state.flashcards, documentFilter) {
        if (documentFilter == null) state.flashcards else state.flashcards.filter { it.documentId == documentFilter }
    }
    val scopedDueCards = remember(dueCards, documentFilter) {
        if (documentFilter == null) dueCards else dueCards.filter { it.documentId == documentFilter }
    }
    val studyDocumentOptions = remember(state.documents, state.notes, state.flashcards, state.highlights, state.snippets, state.bookmarks) {
        val ids = HashSet<String>()
        state.notes.forEach { n -> n.documentId?.let(ids::add) }
        state.flashcards.forEach { c -> c.documentId?.let(ids::add) }
        state.highlights.forEach { h -> ids.add(h.documentId) }
        state.snippets.forEach { sn -> ids.add(sn.documentId) }
        state.bookmarks.forEach { b -> ids.add(b.documentId) }
        state.documents.filter { it.id in ids }.map { it.id to it.title }
    }
    LaunchedEffect(state.documents) {
        val current = documentFilter
        if (current != null && state.documents.none { it.id == current }) documentFilter = null
    }
    val goalProgress = remember(stats.todaySeconds, state.dailyGoalMinutes) {
        StudyCalculator.dailyGoalProgress(stats, state.dailyGoalMinutes)
    }
    val goalRemaining = remember(stats.todaySeconds, state.dailyGoalMinutes) {
        StudyCalculator.remainingGoalMinutes(stats, state.dailyGoalMinutes)
    }
    val activity = remember(state.sessions) { StudyCalculator.recentActivity(state.sessions, days = 14) }
    var showGoalDialog by remember { mutableStateOf(false) }
    var exportMenuOpen by remember { mutableStateOf(false) }
    val contextForShare = LocalContext.current
    val csvShareTitle = str("Share flashcards CSV")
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

    fun shareFlashcardsCsv() {
        if (state.flashcards.isEmpty()) {
            android.widget.Toast.makeText(contextForShare, nothingToExportMsg, android.widget.Toast.LENGTH_SHORT).show()
            return
        }
        val csv = FlashcardCsvExport.build(state.flashcards) { state.documentTitle(it) }
        val send = Intent(Intent.ACTION_SEND).apply {
            type = "text/csv"
            putExtra(Intent.EXTRA_SUBJECT, "Pulp flashcards.csv")
            putExtra(Intent.EXTRA_TEXT, csv)
        }
        runCatching {
            contextForShare.startActivity(Intent.createChooser(send, csvShareTitle))
        }.onFailure {
            android.widget.Toast.makeText(contextForShare, noShareAppMsg, android.widget.Toast.LENGTH_SHORT).show()
        }
    }

    fun startReview(queue: List<String>) {
        if (queue.isEmpty()) return
        reviewQueue = queue
        reviewIndex = 0
        showBack = false
        reviewReviewed = 0
        reviewAgainCount = 0
        reviewSummary = null
        reviewing = true
        tab = TAB_FLASHCARDS
    }

    Column(modifier = modifier.fillMaxSize()) {
        PulpTopBar(
            title = str("Study"),
            onBack = onBack,
            actions = {
                Box {
                    IconButton(onClick = { exportMenuOpen = true }) {
                        Icon(Icons.Outlined.Share, contentDescription = str("Share study summary"))
                    }
                    DropdownMenu(expanded = exportMenuOpen, onDismissRequest = { exportMenuOpen = false }) {
                        DropdownMenuItem(
                            text = { Text(str("Share study summary")) },
                            leadingIcon = { Icon(Icons.Outlined.Share, contentDescription = null) },
                            onClick = { exportMenuOpen = false; shareStudy() },
                        )
                        DropdownMenuItem(
                            text = { Text(str("Share flashcards CSV")) },
                            leadingIcon = { Icon(Icons.Outlined.PictureAsPdf, contentDescription = null) },
                            onClick = { exportMenuOpen = false; shareFlashcardsCsv() },
                        )
                    }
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
            PulpSearchField(
                value = query,
                onValueChange = { query = it },
                placeholder = str("Search notes, flashcards, snippets and highlights"),
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 2.dp),
                debounceMs = 140L,
                maxLength = 120,
            )
            if (studyDocumentOptions.size > 1) {
                Row(
                    modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 16.dp, vertical = 2.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    FilterChip(
                        selected = documentFilter == null,
                        onClick = { documentFilter = null },
                        label = { Text(str("All documents")) },
                    )
                    studyDocumentOptions.forEach { (id, title) ->
                        FilterChip(
                            selected = documentFilter == id,
                            onClick = { documentFilter = id },
                            label = { Text(title.take(22), maxLines = 1, overflow = TextOverflow.Ellipsis) },
                        )
                    }
                }
            }
        }
        if (state.loading) {
            StudyLoadingSkeleton(modifier = Modifier.weight(1f))
        } else when (tab) {
            TAB_OVERVIEW -> StudyOverview(
                state = state,
                stats = stats,
                dueCards = dueCards,
                activity = activity,
                goalProgress = goalProgress,
                goalRemainingMinutes = goalRemaining,
                onReview = { startReview(dueCards.map { it.id }) },
                onAddNote = { addingNote = true },
                onAddCard = { addingCard = true },
                onEditGoal = { showGoalDialog = true },
                onOpenDocument = onOpenDocument,
            )
            TAB_NOTES -> NotesTab(
                state = state,
                query = query,
                documentFilter = documentFilter,
                onAdd = { addingNote = true },
                onEdit = { editingNote = it },
                onDelete = { vm.deleteNote(it.id) },
                onOpen = { note -> note.documentId?.let { onOpenDocument(it, note.pageIndex) } },
            )
            TAB_FLASHCARDS -> when {
                reviewing -> {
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
                                reviewReviewed++
                                var nextQueue = reviewQueue
                                if (rating == FlashcardRating.AGAIN) {
                                    reviewAgainCount++
                                    // Re-queue Again cards later in the same session (bounded to avoid loops).
                                    if (nextQueue.count { it == card.id } < 3) nextQueue = nextQueue + card.id
                                }
                                reviewQueue = nextQueue
                                showBack = false
                                if (reviewIndex + 1 >= nextQueue.size) {
                                    reviewing = false
                                    reviewSummary = reviewReviewed to reviewAgainCount
                                } else {
                                    reviewIndex++
                                }
                            },
                            onClose = {
                                reviewing = false
                                if (reviewReviewed > 0) reviewSummary = reviewReviewed to reviewAgainCount
                            },
                            progress = "${reviewIndex + 1} / ${reviewQueue.size}",
                            progressFraction = (reviewIndex + 1).toFloat() / reviewQueue.size.coerceAtLeast(1),
                        )
                    }
                }
                reviewSummary != null -> {
                    val summary = reviewSummary!!
                    ReviewSummaryCard(
                        reviewed = summary.first,
                        againCount = summary.second,
                        onPracticeAgain = {
                            val due = scopedDueCards
                            if (due.isNotEmpty()) startReview(due.map { it.id })
                            else startReview(scopedAllCards.sortedBy { it.dueAt }.map { it.id })
                        },
                        onDone = { reviewSummary = null },
                    )
                }
                else -> FlashcardsTab(
                    state = state,
                    query = query,
                    documentFilter = documentFilter,
                    dueCount = scopedDueCards.size,
                    onAdd = { addingCard = true },
                    onEdit = { editingCard = it },
                    onDelete = { vm.deleteFlashcard(it.id) },
                    onReview = {
                        if (scopedDueCards.isNotEmpty()) {
                            startReview(scopedDueCards.map { it.id })
                        } else {
                            startReview(scopedAllCards.sortedBy { it.dueAt }.map { it.id })
                        }
                    },
                    onOpen = { card -> card.documentId?.let { onOpenDocument(it, card.pageIndex) } },
                )
            }
            TAB_SNIPPETS -> SnippetsTab(
                state = state,
                query = query,
                documentFilter = documentFilter,
                onDelete = { vm.deleteSnippet(it.id) },
                onOpen = { snippet -> onOpenDocument(snippet.documentId, snippet.pageIndex) },
            )
            TAB_HIGHLIGHTS -> HighlightsTab(
                state = state,
                query = query,
                documentFilter = documentFilter,
                onDelete = { vm.deleteHighlight(it.id) },
                onOpen = { highlight -> onOpenDocument(highlight.documentId, highlight.pageIndex) },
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

@Composable
private fun StudyLoadingSkeleton(modifier: Modifier = Modifier) {
    val pulse = rememberPulpPulseAlpha()
    Column(
        modifier = modifier.fillMaxWidth().padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            repeat(2) { PulpSkeleton(Modifier.weight(1f).height(76.dp), pulse, RoundedCornerShape(16.dp)) }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            repeat(2) { PulpSkeleton(Modifier.weight(1f).height(76.dp), pulse, RoundedCornerShape(16.dp)) }
        }
        PulpSkeleton(Modifier.fillMaxWidth().height(118.dp), pulse, RoundedCornerShape(20.dp))
        PulpSkeleton(Modifier.fillMaxWidth().height(160.dp), pulse, RoundedCornerShape(20.dp))
        PulpSkeleton(Modifier.fillMaxWidth(0.62f).height(16.dp), pulse, RoundedCornerShape(6.dp))
        repeat(3) { PulpSkeleton(Modifier.fillMaxWidth().height(74.dp), pulse, RoundedCornerShape(16.dp)) }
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
    activity: List<DayActivity>,
    goalProgress: Float,
    goalRemainingMinutes: Int,
    onReview: () -> Unit,
    onAddNote: () -> Unit,
    onAddCard: () -> Unit,
    onEditGoal: () -> Unit,
    onOpenDocument: (String, Int?) -> Unit,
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
            Surface(shape = RoundedCornerShape(20.dp), color = MaterialTheme.colorScheme.secondaryContainer, modifier = Modifier.fillMaxWidth()) {
                Row(
                    modifier = Modifier.padding(16.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(14.dp),
                ) {
                    GoalRing(
                        progress = goalProgress,
                        todayMinutes = (stats.todaySeconds / 60).toInt(),
                        goalMinutes = state.dailyGoalMinutes,
                    )
                    Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(5.dp)) {
                        Text(str("Daily study goal"), style = MaterialTheme.typography.titleMedium)
                        Text(
                            str("%1\$d of %2\$d min today", (stats.todaySeconds / 60).toInt(), state.dailyGoalMinutes),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSecondaryContainer.copy(alpha = 0.85f),
                        )
                        Text(
                            if (goalProgress >= 1f) str("Goal reached — nice work today.")
                            else str("%1\$d min left to reach today's goal.", goalRemainingMinutes),
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSecondaryContainer.copy(alpha = 0.85f),
                        )
                        TextButton(
                            onClick = onEditGoal,
                            contentPadding = PaddingValues(horizontal = 0.dp, vertical = 2.dp),
                        ) { Text(str("Edit goal")) }
                    }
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
        item { ActivityCard(activity = activity, stats = stats) }
        if (opened.isNotEmpty()) {
            item {
                Text(
                    str("Reading progress"),
                    style = MaterialTheme.typography.titleMedium,
                    modifier = Modifier.padding(top = 4.dp),
                )
            }
            items(opened, key = { "doc-${it.id}" }) { doc ->
                val readingProgress by animateFloatAsState(
                    targetValue = doc.readingProgress.coerceIn(0f, 1f),
                    animationSpec = tween(460, easing = FastOutSlowInEasing),
                    label = "readingProgress",
                )
                Surface(
                    shape = RoundedCornerShape(16.dp),
                    tonalElevation = 1.dp,
                    modifier = Modifier.fillMaxWidth().pulpClickable { onOpenDocument(doc.id, doc.lastPage) },
                ) {
                    Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text(doc.title, style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        LinearProgressIndicator(
                            progress = { readingProgress },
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
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(12.dp))
                        .pulpClickable { onOpenDocument(b.documentId, b.pageIndex) }
                        .padding(vertical = 6.dp, horizontal = 4.dp),
                ) {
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
            AnimatedContent(
                targetState = value,
                transitionSpec = { (fadeIn(tween(220)) + expandVertically(tween(220))) togetherWith (fadeOut(tween(120)) + shrinkVertically(tween(140))) },
                label = "statValue",
            ) { shown ->
                Text(shown, style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.SemiBold)
            }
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
    documentFilter: String?,
    onAdd: () -> Unit,
    onEdit: (StudyNote) -> Unit,
    onDelete: (StudyNote) -> Unit,
    onOpen: (StudyNote) -> Unit,
) {
    val scoped = remember(state.notes, documentFilter) {
        if (documentFilter == null) state.notes else state.notes.filter { it.documentId == documentFilter }
    }
    val filtered = remember(scoped, query) { StudyFilters.notes(scoped, query) }
    Column(modifier = Modifier.fillMaxSize()) {
        ListHeader(
            title = str("Notes"),
            countText = if (query.isNotBlank()) "${filtered.size} / ${scoped.size}" else if (documentFilter != null) "${scoped.size}" else null,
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
            scoped.isEmpty() -> EmptyState(
                Icons.Outlined.Notes,
                str("No notes for this document"),
                str("Add a note for this document or switch back to All documents."),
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
                                if (note.documentId != null) {
                                    IconButton(onClick = { onOpen(note) }) {
                                        Icon(Icons.Outlined.OpenInNew, contentDescription = str("Open in document"), modifier = Modifier.size(19.dp))
                                    }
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
    documentFilter: String?,
    dueCount: Int,
    onAdd: () -> Unit,
    onEdit: (Flashcard) -> Unit,
    onDelete: (Flashcard) -> Unit,
    onReview: () -> Unit,
    onOpen: (Flashcard) -> Unit,
) {
    var dueOnly by remember { mutableStateOf(false) }
    val scoped = remember(state.flashcards, documentFilter) {
        if (documentFilter == null) state.flashcards else state.flashcards.filter { it.documentId == documentFilter }
    }
    val filtered = remember(scoped, query, dueOnly) {
        val base = StudyFilters.flashcards(scoped, query)
        if (dueOnly) base.filter { it.dueAt <= System.currentTimeMillis() } else base
    }
    Column(modifier = Modifier.fillMaxSize()) {
        ListHeader(
            title = if (dueCount > 0) str("%1\$d due", dueCount) else str("No cards due"),
            countText = if (query.isNotBlank()) "${filtered.size} / ${scoped.size}" else if (documentFilter != null) "${scoped.size}" else null,
        ) {
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                if (scoped.isNotEmpty()) {
                    OutlinedButton(onClick = onReview) { Text(if (dueCount > 0) str("Review now") else str("Practice")) }
                }
                OutlinedButton(onClick = onAdd) {
                    Icon(Icons.Outlined.Add, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(4.dp))
                    Text(str("Add"))
                }
            }
        }
        if (scoped.isNotEmpty()) {
            Row(
                modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 2.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                FilterChip(
                    selected = !dueOnly,
                    onClick = { dueOnly = false },
                    label = { Text(str("All cards") + " (${scoped.size})") },
                )
                FilterChip(
                    selected = dueOnly,
                    onClick = { dueOnly = true },
                    label = { Text(str("Due now") + " ($dueCount)") },
                )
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
            scoped.isEmpty() -> EmptyState(
                Icons.Outlined.Style,
                str("No flashcards for this document"),
                str("Create a flashcard for this document or switch back to All documents."),
                modifier = Modifier.weight(1f),
                actionLabel = str("Create flashcard"),
                onAction = onAdd,
            )
            dueOnly && filtered.isEmpty() -> EmptyState(
                Icons.Outlined.AutoStories,
                str("All caught up"),
                str("No cards are due right now. Switch to All cards to practice ahead."),
                modifier = Modifier.weight(1f),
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
                            if (card.documentId != null) {
                                IconButton(onClick = { onOpen(card) }) {
                                    Icon(Icons.Outlined.OpenInNew, contentDescription = str("Open in document"), modifier = Modifier.size(19.dp))
                                }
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
    progressFraction: Float,
) {
    val now = System.currentTimeMillis()
    val animatedProgress by animateFloatAsState(
        targetValue = progressFraction.coerceIn(0f, 1f),
        animationSpec = tween(320, easing = FastOutSlowInEasing),
        label = "reviewProgress",
    )
    Column(
        modifier = Modifier.fillMaxSize().padding(16.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text(progress, style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.weight(1f))
            TextButton(onClick = onClose) { Text(str("Close")) }
        }
        LinearProgressIndicator(
            progress = { animatedProgress },
            modifier = Modifier.fillMaxWidth().height(5.dp).clip(RoundedCornerShape(4.dp)),
        )
        Surface(shape = RoundedCornerShape(24.dp), tonalElevation = 2.dp, modifier = Modifier.fillMaxWidth().weight(1f)) {
            Column(
                modifier = Modifier.fillMaxSize().padding(24.dp).verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.Center,
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Text(str("Flashcard front"), style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.primary)
                Spacer(Modifier.height(12.dp))
                Text(card.front, style = MaterialTheme.typography.headlineSmall, textAlign = TextAlign.Center)
                AnimatedVisibility(
                    visible = showBack,
                    enter = fadeIn(tween(220)) + expandVertically(tween(220)),
                    exit = fadeOut(tween(120)) + shrinkVertically(tween(160)),
                ) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Spacer(Modifier.height(24.dp))
                        Text(str("Flashcard back"), style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.primary)
                        Spacer(Modifier.height(8.dp))
                        Text(
                            card.back.ifBlank { "—" },
                            style = MaterialTheme.typography.titleMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            textAlign = TextAlign.Center,
                        )
                    }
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
private fun GoalRing(progress: Float, todayMinutes: Int, goalMinutes: Int) {
    val animated by animateFloatAsState(
        targetValue = progress.coerceIn(0f, 1f),
        animationSpec = tween(520, easing = FastOutSlowInEasing),
        label = "goalRing",
    )
    val track = MaterialTheme.colorScheme.onSecondaryContainer.copy(alpha = 0.16f)
    val accent = MaterialTheme.colorScheme.primary
    Box(modifier = Modifier.size(82.dp), contentAlignment = Alignment.Center) {
        Canvas(modifier = Modifier.fillMaxSize()) {
            val stroke = 7.dp.toPx()
            drawArc(
                color = track,
                startAngle = -90f,
                sweepAngle = 360f,
                useCenter = false,
                style = Stroke(width = stroke, cap = androidx.compose.ui.graphics.StrokeCap.Round),
            )
            if (animated > 0.001f) {
                drawArc(
                    color = accent,
                    startAngle = -90f,
                    sweepAngle = 360f * animated,
                    useCenter = false,
                    style = Stroke(width = stroke, cap = androidx.compose.ui.graphics.StrokeCap.Round),
                )
            }
        }
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Text(
                todayMinutes.coerceAtLeast(0).toString(),
                style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.Bold,
            )
            Text(
                "/ $goalMinutes " + str("min"),
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSecondaryContainer.copy(alpha = 0.75f),
            )
        }
    }
}

@Composable
private fun ActivityCard(activity: List<DayActivity>, stats: StudyStatistics) {
    val maxSeconds = remember(activity) { maxOf(1L, activity.maxOfOrNull { it.seconds } ?: 0L) }
    var started by remember(activity) { mutableStateOf(false) }
    androidx.compose.runtime.LaunchedEffect(activity) { started = true }
    val formatter = remember { java.text.DateFormat.getDateInstance(java.text.DateFormat.SHORT) }
    Surface(shape = RoundedCornerShape(20.dp), tonalElevation = 1.dp, modifier = Modifier.fillMaxWidth()) {
        Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(str("Last 14 days"), style = MaterialTheme.typography.titleMedium)
                    Text(
                        str("Your daily study rhythm on this device"),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                Text(
                    Formats.duration(stats.todaySeconds),
                    style = MaterialTheme.typography.titleSmall,
                    color = MaterialTheme.colorScheme.primary,
                )
            }
            Row(
                modifier = Modifier.fillMaxWidth().height(74.dp),
                horizontalArrangement = Arrangement.spacedBy(3.dp),
                verticalAlignment = Alignment.Bottom,
            ) {
                activity.forEachIndexed { index, day ->
                    val target = if (!started || day.seconds <= 0L) {
                        if (day.seconds > 0L) 0f else 0.04f
                    } else {
                        (day.seconds.toFloat() / maxSeconds.toFloat()).coerceIn(0.10f, 1f)
                    }
                    val fraction by animateFloatAsState(
                        targetValue = target,
                        animationSpec = tween(460 + index * 18, easing = FastOutSlowInEasing),
                        label = "activityBar$index",
                    )
                    Box(
                        modifier = Modifier.weight(1f).fillMaxSize(),
                        contentAlignment = Alignment.BottomCenter,
                    ) {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .fillMaxHeight(fraction.coerceIn(0.02f, 1f))
                                .clip(RoundedCornerShape(5.dp))
                                .background(
                                    when {
                                        day.isToday -> MaterialTheme.colorScheme.primary
                                        day.seconds > 0L -> MaterialTheme.colorScheme.primary.copy(alpha = 0.42f)
                                        else -> MaterialTheme.colorScheme.surfaceVariant
                                    },
                                ),
                        )
                    }
                }
            }
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                Text(
                    activity.firstOrNull()?.let { formatter.format(java.util.Date(it.dayStartMs)) }.orEmpty(),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Text(
                    str("Today"),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.primary,
                )
            }
        }
    }
}

@Composable
private fun ReviewSummaryCard(
    reviewed: Int,
    againCount: Int,
    onPracticeAgain: () -> Unit,
    onDone: () -> Unit,
) {
    Column(
        modifier = Modifier.fillMaxSize().padding(24.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        Surface(
            shape = RoundedCornerShape(28.dp),
            color = MaterialTheme.colorScheme.primaryContainer,
            tonalElevation = 1.dp,
            modifier = Modifier.fillMaxWidth(),
        ) {
            Column(
                modifier = Modifier.padding(24.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Icon(
                    Icons.Outlined.CheckCircle,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(44.dp),
                )
                Text(str("Review complete"), style = MaterialTheme.typography.headlineSmall, textAlign = TextAlign.Center)
                Text(
                    str("You reviewed %1\$d cards", reviewed),
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.onPrimaryContainer,
                    textAlign = TextAlign.Center,
                )
                if (againCount > 0) {
                    Text(
                        str("%1\$d marked Again were re-queued for extra practice.", againCount),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.8f),
                        textAlign = TextAlign.Center,
                    )
                } else {
                    Text(
                        str("Every card answered cleanly. Keep the streak going!"),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.8f),
                        textAlign = TextAlign.Center,
                    )
                }
                Spacer(Modifier.height(6.dp))
                Button(onClick = onPracticeAgain, modifier = Modifier.fillMaxWidth()) { Text(str("Practice again")) }
                OutlinedButton(onClick = onDone, modifier = Modifier.fillMaxWidth()) { Text(str("Back to cards")) }
            }
        }
    }
}

@Composable
private fun SnippetsTab(
    state: StudyUiState,
    query: String,
    documentFilter: String?,
    onDelete: (TextSnippet) -> Unit,
    onOpen: (TextSnippet) -> Unit,
) {
    val context = LocalContext.current
    val copiedLabel = str("Copied")
    val scoped = remember(state.snippets, documentFilter) {
        if (documentFilter == null) state.snippets else state.snippets.filter { it.documentId == documentFilter }
    }
    val filtered = remember(scoped, query) { StudyFilters.snippets(scoped, query) }
    Column(modifier = Modifier.fillMaxSize()) {
        ListHeader(
            title = str("Snippets"),
            countText = if (query.isNotBlank()) "${filtered.size} / ${scoped.size}" else if (documentFilter != null) "${scoped.size}" else null,
        )
        when {
            state.snippets.isEmpty() -> EmptyState(
                Icons.Outlined.TextSnippet,
                str("No snippets yet"),
                str("Select text in a document and tap Save snippet to keep key passages for review."),
                modifier = Modifier.weight(1f),
            )
            scoped.isEmpty() -> EmptyState(
                Icons.Outlined.TextSnippet,
                str("No snippets for this document"),
                str("Select text in this document and tap Save snippet, or switch back to All documents."),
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
                            IconButton(onClick = { onOpen(snippet) }) {
                                Icon(Icons.Outlined.OpenInNew, contentDescription = str("Open in document"), modifier = Modifier.size(19.dp))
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
private fun HighlightsTab(
    state: StudyUiState,
    query: String,
    documentFilter: String?,
    onDelete: (AnnotationSummary) -> Unit,
    onOpen: (AnnotationSummary) -> Unit,
) {
    val scoped = remember(state.highlights, documentFilter) {
        if (documentFilter == null) state.highlights else state.highlights.filter { it.documentId == documentFilter }
    }
    val filtered = remember(scoped, query) { StudyFilters.highlights(scoped, query) }
    Column(modifier = Modifier.fillMaxSize()) {
        ListHeader(
            title = str("Highlights"),
            countText = if (query.isNotBlank()) "${filtered.size} / ${scoped.size}" else if (documentFilter != null) "${scoped.size}" else null,
        )
        when {
            state.highlights.isEmpty() -> EmptyState(
                Icons.Outlined.AutoStories,
                str("No highlights yet"),
                str("Select text or use a highlighter while reading, and highlights will appear here."),
                modifier = Modifier.weight(1f),
            )
            scoped.isEmpty() -> EmptyState(
                Icons.Outlined.AutoStories,
                str("No highlights for this document"),
                str("Highlight text in this document or switch back to All documents."),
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
                    Surface(shape = RoundedCornerShape(16.dp), tonalElevation = 1.dp, modifier = Modifier.fillMaxWidth().pulpClickable { onOpen(highlight) }) {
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
                            IconButton(onClick = { onOpen(highlight) }) {
                                Icon(Icons.Outlined.OpenInNew, contentDescription = str("Open in document"), modifier = Modifier.size(19.dp))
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
