package dev.pumpkinlabs.pulp.core.data.data

import dev.pumpkinlabs.pulp.core.common.backup.PulpJson
import dev.pumpkinlabs.pulp.core.common.model.Bookmark
import dev.pumpkinlabs.pulp.core.common.model.BookmarkKind
import dev.pumpkinlabs.pulp.core.common.model.Flashcard
import dev.pumpkinlabs.pulp.core.common.model.FlashcardRating
import dev.pumpkinlabs.pulp.core.common.model.OcrPageText
import dev.pumpkinlabs.pulp.core.common.model.OcrWord
import dev.pumpkinlabs.pulp.core.common.model.SearchSource
import dev.pumpkinlabs.pulp.core.common.model.PdfSearchHit
import dev.pumpkinlabs.pulp.core.common.model.StudyNote
import dev.pumpkinlabs.pulp.core.common.model.StudySessionRecord
import dev.pumpkinlabs.pulp.core.common.model.TextSnippet
import dev.pumpkinlabs.pulp.core.common.search.TextSearchNormalizer
import dev.pumpkinlabs.pulp.core.common.study.FlashcardScheduler
import dev.pumpkinlabs.pulp.core.data.db.BookmarkEntity
import dev.pumpkinlabs.pulp.core.data.db.FlashcardEntity
import dev.pumpkinlabs.pulp.core.data.db.NoteEntity
import dev.pumpkinlabs.pulp.core.data.db.OcrPageEntity
import dev.pumpkinlabs.pulp.core.data.db.PulpDatabase
import dev.pumpkinlabs.pulp.core.data.db.StudySessionEntity
import dev.pumpkinlabs.pulp.core.data.db.TextSnippetEntity
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withContext
import kotlinx.serialization.encodeToString
import java.util.UUID

class StudyRepository(private val database: PulpDatabase) {
    private val dao = database.studyDao()

    // Bookmarks and important pages
    fun observeAllBookmarks(): Flow<List<Bookmark>> = dao.observeAllBookmarks().map { list -> list.map { it.toModel() } }.flowOn(Dispatchers.Default)
    fun observeBookmarks(documentId: String): Flow<List<Bookmark>> = dao.observeBookmarks(documentId).map { list -> list.map { it.toModel() } }.flowOn(Dispatchers.Default)

    suspend fun toggleBookmark(documentId: String, pageIndex: Int, label: String = "", kind: BookmarkKind = BookmarkKind.BOOKMARK, now: Long = System.currentTimeMillis()): Boolean =
        withContext(Dispatchers.IO) {
            val existing = dao.getBookmarks(documentId).firstOrNull { it.pageIndex == pageIndex && it.kind == kind.name }
            if (existing != null) {
                dao.deleteBookmark(existing.id)
                false
            } else {
                dao.upsertBookmark(
                    BookmarkEntity(
                        id = UUID.randomUUID().toString(),
                        documentId = documentId,
                        pageIndex = pageIndex,
                        label = label.trim().take(200),
                        kind = kind.name,
                        createdAt = now,
                    ),
                )
                true
            }
        }

    suspend fun removeBookmark(id: String) = withContext(Dispatchers.IO) { dao.deleteBookmark(id) }

    // Notes
    fun observeAllNotes(): Flow<List<StudyNote>> = dao.observeAllNotes().map { list -> list.map { it.toModel() } }.flowOn(Dispatchers.Default)
    fun observeNotes(documentId: String): Flow<List<StudyNote>> = dao.observeNotesForDocument(documentId).map { list -> list.map { it.toModel() } }.flowOn(Dispatchers.Default)

    suspend fun saveNote(note: StudyNote): StudyNote = withContext(Dispatchers.IO) {
        val now = System.currentTimeMillis()
        val id = note.id.ifBlank { UUID.randomUUID().toString() }
        val entity = NoteEntity(
            id = id,
            documentId = note.documentId,
            pageIndex = note.pageIndex,
            chapter = note.chapter.trim().take(120),
            title = note.title.trim().take(200).ifBlank { "Untitled note" },
            body = note.body.take(200_000),
            tagsJson = encodeTags(note.tags),
            createdAt = if (note.createdAt > 0) note.createdAt else now,
            updatedAt = now,
        )
        dao.upsertNote(entity)
        entity.toModel()
    }

    suspend fun deleteNote(id: String) = withContext(Dispatchers.IO) { dao.deleteNote(id) }

    // Flashcards
    fun observeAllFlashcards(): Flow<List<Flashcard>> = dao.observeAllFlashcards().map { list -> list.map { it.toModel() } }.flowOn(Dispatchers.Default)
    fun observeFlashcards(documentId: String): Flow<List<Flashcard>> = dao.observeFlashcardsForDocument(documentId).map { list -> list.map { it.toModel() } }.flowOn(Dispatchers.Default)

    suspend fun saveFlashcard(card: Flashcard): Flashcard = withContext(Dispatchers.IO) {
        val now = System.currentTimeMillis()
        val id = card.id.ifBlank { UUID.randomUUID().toString() }
        val entity = FlashcardEntity(
            id = id,
            documentId = card.documentId,
            pageIndex = card.pageIndex,
            front = card.front.trim().take(4000).ifBlank { "Question" },
            back = card.back.trim().take(8000),
            tagsJson = encodeTags(card.tags),
            createdAt = if (card.createdAt > 0) card.createdAt else now,
            updatedAt = now,
            dueAt = if (card.dueAt > 0) card.dueAt else now,
            intervalDays = card.intervalDays,
            ease = card.ease.coerceIn(1.3f, 3.2f),
            reviews = card.reviews.coerceAtLeast(0),
            lapses = card.lapses.coerceAtLeast(0),
            lastReviewedAt = card.lastReviewedAt,
        )
        dao.upsertFlashcard(entity)
        entity.toModel()
    }

    suspend fun deleteFlashcard(id: String) = withContext(Dispatchers.IO) { dao.deleteFlashcard(id) }

    suspend fun reviewFlashcard(cardId: String, rating: FlashcardRating, now: Long = System.currentTimeMillis()): Flashcard? = withContext(Dispatchers.IO) {
        val entity = dao.getAllFlashcards().firstOrNull { it.id == cardId } ?: return@withContext null
        val reviewed = FlashcardScheduler.review(entity.toModel(), rating, now)
        val updated = entity.copy(
            dueAt = reviewed.dueAt,
            intervalDays = reviewed.intervalDays,
            ease = reviewed.ease,
            reviews = reviewed.reviews,
            lapses = reviewed.lapses,
            lastReviewedAt = reviewed.lastReviewedAt,
            updatedAt = reviewed.updatedAt,
        )
        dao.upsertFlashcard(updated)
        updated.toModel()
    }

    // Study sessions
    fun observeRecentSessions(): Flow<List<StudySessionRecord>> = dao.observeRecentSessions().map { list -> list.map { it.toModel() } }.flowOn(Dispatchers.Default)

    suspend fun startStudySession(documentId: String?, now: Long = System.currentTimeMillis()): String = withContext(Dispatchers.IO) {
        val id = UUID.randomUUID().toString()
        dao.upsertSession(StudySessionEntity(id = id, documentId = documentId, startedAt = now, endedAt = now, durationSeconds = 0, pagesVisited = 0))
        id
    }

    suspend fun checkpointStudySession(id: String, startedAt: Long, pagesVisited: Int, active: Boolean, now: Long = System.currentTimeMillis()) = withContext(Dispatchers.IO) {
        dao.upsertSession(
            StudySessionEntity(
                id = id,
                documentId = dao.getSession(id)?.documentId,
                startedAt = startedAt,
                endedAt = if (active) null else now,
                durationSeconds = ((now - startedAt) / 1000L).coerceAtLeast(0),
                pagesVisited = pagesVisited.coerceAtLeast(0),
            ),
        )
    }

    // Snippets
    fun observeAllSnippets(): Flow<List<TextSnippet>> = dao.observeAllSnippets().map { list -> list.map { it.toModel() } }.flowOn(Dispatchers.Default)
    fun observeSnippets(documentId: String): Flow<List<TextSnippet>> = dao.observeSnippetsForDocument(documentId).map { list -> list.map { it.toModel() } }.flowOn(Dispatchers.Default)

    suspend fun addSnippet(documentId: String, pageIndex: Int, text: String): TextSnippet? = withContext(Dispatchers.IO) {
        val clean = text.trim().take(20_000)
        if (clean.isEmpty()) return@withContext null
        val existing = dao.getAllSnippets().firstOrNull { it.documentId == documentId && it.pageIndex == pageIndex && it.text == clean }
        if (existing != null) return@withContext existing.toModel()
        val entity = TextSnippetEntity(UUID.randomUUID().toString(), documentId, pageIndex, clean, System.currentTimeMillis())
        dao.upsertSnippet(entity)
        entity.toModel()
    }

    suspend fun deleteSnippet(id: String) = withContext(Dispatchers.IO) { dao.deleteSnippet(id) }

    // OCR
    fun observeOcrPages(documentId: String): Flow<List<OcrPageText>> =
        dao.observeOcrPages(documentId).map { list -> list.map { it.toOcr() } }.flowOn(Dispatchers.Default)

    suspend fun getOcrPages(documentId: String): List<OcrPageText> = withContext(Dispatchers.IO) {
        dao.getOcrPages(documentId).map { it.toOcr() }
    }

    suspend fun saveOcrPages(documentId: String, pages: List<OcrPageText>) = withContext(Dispatchers.IO) {
        dao.upsertOcrPages(
            pages.map {
                OcrPageEntity(
                    documentId = documentId,
                    pageIndex = it.pageIndex,
                    language = it.language,
                    text = it.text.take(2_000_000),
                    wordsJson = PulpJson.encodeToString(it.words.take(20_000)),
                    meanConfidence = it.meanConfidence.coerceIn(0, 100),
                    recognizedAt = it.recognizedAt,
                )
            },
        )
    }

    suspend fun deleteOcrPage(documentId: String, pageIndex: Int) = withContext(Dispatchers.IO) { dao.deleteOcrPage(documentId, pageIndex) }

    suspend fun searchOcr(documentId: String, query: String, limit: Int = 100): List<PdfSearchHit> = withContext(Dispatchers.IO) {
        val pages = dao.getOcrPages(documentId)
        val hits = ArrayList<PdfSearchHit>()
        for (p in pages) {
            if (hits.size >= limit) break
            val matches = TextSearchNormalizer.findAll(p.text, query, limit - hits.size)
            for (m in matches) {
                hits.add(
                    PdfSearchHit(
                        pageIndex = p.pageIndex,
                        snippet = TextSearchNormalizer.snippet(p.text, m),
                        startChar = m.start,
                        charCount = (m.end - m.start).coerceAtLeast(1),
                        source = SearchSource.OCR,
                    ),
                )
            }
        }
        hits
    }

    private fun OcrPageEntity.toOcr(): OcrPageText = OcrPageText(
        pageIndex = pageIndex,
        language = language,
        text = text,
        words = runCatching { PulpJson.decodeFromString<List<OcrWord>>(wordsJson) }.getOrDefault(emptyList()),
        meanConfidence = meanConfidence,
        recognizedAt = recognizedAt,
    )

    suspend fun getAllSessions(): List<StudySessionEntity> = dao.getAllSessions()
}
