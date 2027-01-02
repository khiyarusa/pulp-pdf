package dev.pumpkinlabs.pulp.feature.reader

import android.app.Application
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import dev.pumpkinlabs.pulp.core.common.model.Flashcard
import dev.pumpkinlabs.pulp.core.common.model.FlashcardRating
import dev.pumpkinlabs.pulp.core.common.model.StudyNote
import dev.pumpkinlabs.pulp.core.common.model.StudySessionRecord
import dev.pumpkinlabs.pulp.core.common.study.FlashcardCsvExport
import dev.pumpkinlabs.pulp.core.common.study.FlashcardScheduler
import dev.pumpkinlabs.pulp.core.common.study.StudyCalculator
import dev.pumpkinlabs.pulp.core.common.study.StudyExport
import dev.pumpkinlabs.pulp.core.common.study.StudyStatistics
import dev.pumpkinlabs.pulp.core.data.AppLanguage
import dev.pumpkinlabs.pulp.core.data.PulpGraph
import dev.pumpkinlabs.pulp.core.data.ReaderThemeName
import dev.pumpkinlabs.pulp.core.data.db.FlashcardEntity
import dev.pumpkinlabs.pulp.core.data.db.NoteEntity
import dev.pumpkinlabs.pulp.core.data.db.StudySessionEntity
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.util.UUID

enum class StudyTab { CARDS, NOTES, STATS, EXPORT }

data class StudyUiState(
    val loading: Boolean = true,
    val documentId: String? = null,
    val documentTitle: String = "",
    val tab: StudyTab = StudyTab.CARDS,
    val cards: List<Flashcard> = emptyList(),
    val notes: List<StudyNote> = emptyList(),
    val stats: StudyStatistics = StudyStatistics(),
    val dueCount: Int = 0,
    val reviewing: Boolean = false,
    val reviewQueue: List<Flashcard> = emptyList(),
    val reviewIndex: Int = 0,
    val reviewRevealed: Boolean = false,
    val cardDialogOpen: Boolean = false,
    val noteDialogOpen: Boolean = false,
    val message: String? = null,
    val readingTheme: ReaderThemeName = ReaderThemeName.PAPER,
    val language: AppLanguage = AppLanguage.FA,
) {
    val currentCard: Flashcard? get() = reviewQueue.getOrNull(reviewIndex)
}

/**
 * Drives the study screen: notes, spaced-repetition flashcards (scheduled by
 * [FlashcardScheduler]), a study-session timer with statistics, and Markdown/CSV export.
 */
class StudyViewModel(application: Application, private val documentId: String?) : ViewModel() {
    private val graph = PulpGraph.get(application)
    private val store = graph.store
    private val _state = MutableStateFlow(StudyUiState(documentId = documentId))
    val state: StateFlow<StudyUiState> = _state.asStateFlow()
    private var sessionId: String? = null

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
            store.observeNotes(documentId).collect { list ->
                _state.value = _state.value.copy(notes = list.map { it.toModel() }, loading = false)
            }
        }
        viewModelScope.launch {
            store.observeFlashcards(documentId).collect { list ->
                val cards = list.map { it.toModel() }
                val due = FlashcardScheduler.dueCards(cards, System.currentTimeMillis()).size
                _state.value = _state.value.copy(cards = cards, dueCount = due, loading = false)
            }
        }
        viewModelScope.launch {
            store.observeStudySessions().collect { list ->
                val sessions = list.map { it.toModel() }
                _state.value = _state.value.copy(stats = StudyCalculator.compute(sessions))
            }
        }
        viewModelScope.launch {
            if (documentId != null) {
                val document = store.getDocument(documentId)
                _state.value = _state.value.copy(documentTitle = document?.title.orEmpty())
            }
            sessionId = runCatching { store.startStudySession(documentId) }.getOrNull()
        }
    }

    fun setTab(tab: StudyTab) {
        _state.value = _state.value.copy(tab = tab)
    }

    fun openCardDialog() {
        _state.value = _state.value.copy(cardDialogOpen = true)
    }

    fun closeCardDialog() {
        _state.value = _state.value.copy(cardDialogOpen = false)
    }

    fun openNoteDialog() {
        _state.value = _state.value.copy(noteDialogOpen = true)
    }

    fun closeNoteDialog() {
        _state.value = _state.value.copy(noteDialogOpen = false)
    }

    fun clearMessage() {
        _state.value = _state.value.copy(message = null)
    }

    fun addCard(front: String, back: String) {
        val cleanFront = front.trim()
        if (cleanFront.isEmpty()) return
        val now = System.currentTimeMillis()
        val entity = FlashcardEntity(
            id = UUID.randomUUID().toString(),
            documentId = documentId,
            pageIndex = null,
            front = cleanFront,
            back = back.trim(),
            createdAt = now,
            updatedAt = now,
            dueAt = now,
        )
        viewModelScope.launch { runCatching { store.saveFlashcard(entity) } }
        _state.value = _state.value.copy(cardDialogOpen = false)
    }

    fun deleteCard(id: String) {
        viewModelScope.launch { runCatching { store.deleteFlashcard(id) } }
    }

    fun addNote(title: String, body: String) {
        val cleanTitle = title.trim()
        val cleanBody = body.trim()
        if (cleanTitle.isEmpty() && cleanBody.isEmpty()) return
        val now = System.currentTimeMillis()
        val entity = NoteEntity(
            id = UUID.randomUUID().toString(),
            documentId = documentId,
            pageIndex = null,
            chapter = _state.value.documentTitle,
            title = cleanTitle.ifEmpty { cleanBody.take(40) },
            body = cleanBody,
            createdAt = now,
            updatedAt = now,
        )
        viewModelScope.launch { runCatching { store.saveNote(entity) } }
        _state.value = _state.value.copy(noteDialogOpen = false)
    }

    fun deleteNote(id: String) {
        viewModelScope.launch { runCatching { store.deleteNote(id) } }
    }

    fun startReview() {
        val now = System.currentTimeMillis()
        val cards = _state.value.cards
        val due = FlashcardScheduler.dueCards(cards, now).ifEmpty { cards }
        if (due.isEmpty()) return
        _state.value = _state.value.copy(
            reviewing = true,
            reviewQueue = due,
            reviewIndex = 0,
            reviewRevealed = false,
        )
    }

    fun reveal() {
        _state.value = _state.value.copy(reviewRevealed = true)
    }

    fun rate(rating: FlashcardRating) {
        val current = _state.value.currentCard ?: return
        val now = System.currentTimeMillis()
        val updated = FlashcardScheduler.review(current, rating, now)
        viewModelScope.launch { runCatching { store.saveFlashcard(updated.toEntity()) } }
        val next = _state.value.reviewIndex + 1
        if (next >= _state.value.reviewQueue.size) {
            _state.value = _state.value.copy(reviewing = false, reviewQueue = emptyList(), reviewIndex = 0, reviewRevealed = false)
        } else {
            _state.value = _state.value.copy(reviewIndex = next, reviewRevealed = false)
        }
    }

    fun closeReview() {
        _state.value = _state.value.copy(reviewing = false, reviewQueue = emptyList(), reviewIndex = 0, reviewRevealed = false)
    }

    fun nextIntervalLabel(rating: FlashcardRating): String {
        val card = _state.value.currentCard ?: return ""
        return FlashcardScheduler.nextIntervalLabel(card, rating, System.currentTimeMillis())
    }

    suspend fun exportMarkdown(): File? {
        val notes = store.allNotes().filter { documentId == null || it.documentId == documentId }.map { it.toModel() }
        val cards = store.allFlashcards().filter { documentId == null || it.documentId == documentId }.map { it.toModel() }
        if (notes.isEmpty() && cards.isEmpty()) return null
        val titles = runCatching { store.observeActive().first() }.getOrDefault(emptyList()).associate { it.id to it.title }
        val text = StudyExport.buildMarkdown(
            notes = notes,
            flashcards = cards,
            snippets = emptyList(),
            highlights = emptyList(),
            bookmarks = emptyList(),
            titleFor = { id -> id?.let { titles[it] } ?: _state.value.documentTitle.ifBlank { "Library" } },
        )
        return writeShareFile("pulp-study-${System.currentTimeMillis()}.md", text)
    }

    suspend fun exportCsv(): File? {
        val cards = store.allFlashcards().filter { documentId == null || it.documentId == documentId }.map { it.toModel() }
        if (cards.isEmpty()) return null
        val titles = runCatching { store.observeActive().first() }.getOrDefault(emptyList()).associate { it.id to it.title }
        val text = FlashcardCsvExport.build(cards) { id -> id?.let { titles[it] } ?: _state.value.documentTitle.ifBlank { "Library" } }
        return writeShareFile("pulp-cards-${System.currentTimeMillis()}.csv", text)
    }

    private suspend fun writeShareFile(name: String, text: String): File? {
        val dir = File(graph.appContext.cacheDir, "share").apply { mkdirs() }
        val file = File(dir, name)
        withContext(Dispatchers.IO) {
            runCatching { file.writeText(text) }
        }
        return file.takeIf { it.exists() && it.length() > 0 }
    }

    override fun onCleared() {
        val id = sessionId
        if (id != null) {
            CoroutineScope(Dispatchers.IO).launch { runCatching { store.endStudySession(id) } }
        }
        super.onCleared()
    }

    companion object {
        fun factory(documentId: String?) = viewModelFactory {
            initializer {
                val app = this[ViewModelProvider.AndroidViewModelFactory.APPLICATION_KEY] as Application
                StudyViewModel(app, documentId)
            }
        }
    }
}

private fun NoteEntity.toModel(): StudyNote = StudyNote(
    id = id,
    documentId = documentId,
    pageIndex = pageIndex,
    chapter = chapter,
    title = title,
    body = body,
    tags = emptyList(),
    createdAt = createdAt,
    updatedAt = updatedAt,
)

private fun FlashcardEntity.toModel(): Flashcard = Flashcard(
    id = id,
    documentId = documentId,
    pageIndex = pageIndex,
    front = front,
    back = back,
    tags = emptyList(),
    createdAt = createdAt,
    updatedAt = updatedAt,
    dueAt = dueAt,
    intervalDays = intervalDays,
    ease = ease,
    reviews = reviews,
    lapses = lapses,
    lastReviewedAt = lastReviewedAt,
)

private fun Flashcard.toEntity(): FlashcardEntity = FlashcardEntity(
    id = id,
    documentId = documentId,
    pageIndex = pageIndex,
    front = front,
    back = back,
    createdAt = createdAt,
    updatedAt = updatedAt,
    dueAt = dueAt,
    intervalDays = intervalDays,
    ease = ease,
    reviews = reviews,
    lapses = lapses,
    lastReviewedAt = lastReviewedAt,
)

private fun StudySessionEntity.toModel(): StudySessionRecord = StudySessionRecord(
    id = id,
    documentId = documentId,
    startedAt = startedAt,
    endedAt = endedAt,
    durationSeconds = durationSeconds,
    pagesVisited = pagesVisited,
)
