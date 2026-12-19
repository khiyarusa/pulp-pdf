package dev.pumpkinlabs.pulp.feature.studio.study

import android.app.Application
import androidx.compose.runtime.Immutable
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import dev.pumpkinlabs.pulp.core.common.model.AnnotationSummary
import dev.pumpkinlabs.pulp.core.common.model.Bookmark
import dev.pumpkinlabs.pulp.core.common.model.DocumentSummary
import dev.pumpkinlabs.pulp.core.common.model.Flashcard
import dev.pumpkinlabs.pulp.core.common.model.FlashcardRating
import dev.pumpkinlabs.pulp.core.common.model.AppPreferences
import dev.pumpkinlabs.pulp.core.common.model.StudyNote
import dev.pumpkinlabs.pulp.core.common.model.StudySessionRecord
import dev.pumpkinlabs.pulp.core.common.model.TextSnippet
import dev.pumpkinlabs.pulp.core.data.PulpGraph
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

@Immutable
data class StudyUiState(
    val notes: List<StudyNote> = emptyList(),
    val flashcards: List<Flashcard> = emptyList(),
    val bookmarks: List<Bookmark> = emptyList(),
    val highlights: List<AnnotationSummary> = emptyList(),
    val sessions: List<StudySessionRecord> = emptyList(),
    val documents: List<DocumentSummary> = emptyList(),
    val snippets: List<TextSnippet> = emptyList(),
    val dailyGoalMinutes: Int = AppPreferences().dailyGoalMinutes,
    val loading: Boolean = true,
) {
    val dueCards: List<Flashcard> get() = flashcards.filter { it.dueAt <= System.currentTimeMillis() }.sortedBy { it.dueAt }
    val totalStudySeconds: Long get() = sessions.sumOf { it.durationSeconds }
    fun documentTitle(id: String?): String = documents.firstOrNull { it.id == id }?.title ?: "General"
}

class StudyDashboardViewModel(application: Application) : AndroidViewModel(application) {
    private val graph = PulpGraph.get(application)

    private val base = combine(
        graph.study.observeAllNotes(),
        graph.study.observeAllFlashcards(),
        graph.study.observeAllBookmarks(),
        graph.annotationStore.observeAllHighlights(),
        graph.study.observeRecentSessions(),
    ) { notes, cards, bookmarks, highlights, sessions ->
        StudyUiState(notes = notes, flashcards = cards, bookmarks = bookmarks, highlights = highlights, sessions = sessions)
    }

    val state: StateFlow<StudyUiState> = combine(
        base,
        graph.documents.observeActive(),
        graph.study.observeAllSnippets(),
        graph.settings.preferences,
    ) { s, docs, snippets, prefs ->
        s.copy(
            documents = docs,
            snippets = snippets,
            dailyGoalMinutes = prefs.dailyGoalMinutes.coerceIn(5, 240),
            loading = false,
        )
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), StudyUiState())

    fun saveNote(note: StudyNote) {
        viewModelScope.launch { graph.study.saveNote(note) }
    }

    fun deleteNote(id: String) {
        viewModelScope.launch { graph.study.deleteNote(id) }
    }

    fun saveFlashcard(card: Flashcard) {
        viewModelScope.launch { graph.study.saveFlashcard(card) }
    }

    fun deleteFlashcard(id: String) {
        viewModelScope.launch { graph.study.deleteFlashcard(id) }
    }

    fun reviewCard(id: String, rating: FlashcardRating) {
        viewModelScope.launch { graph.study.reviewFlashcard(id, rating) }
    }

    fun deleteBookmark(id: String) {
        viewModelScope.launch { graph.study.removeBookmark(id) }
    }

    fun deleteSnippet(id: String) {
        viewModelScope.launch { graph.study.deleteSnippet(id) }
    }

    fun deleteHighlight(id: String) {
        viewModelScope.launch { graph.annotationStore.deleteAnnotation(id) }
    }

    fun setDailyGoal(minutes: Int) {
        val safe = minutes.coerceIn(5, 240)
        viewModelScope.launch { graph.settings.update { it.copy(dailyGoalMinutes = safe) } }
    }

    companion object {
        fun factory(application: Application): ViewModelProvider.Factory = object : ViewModelProvider.Factory {
            @Suppress("UNCHECKED_CAST")
            override fun <T : ViewModel> create(modelClass: Class<T>): T = StudyDashboardViewModel(application) as T
        }
    }
}
