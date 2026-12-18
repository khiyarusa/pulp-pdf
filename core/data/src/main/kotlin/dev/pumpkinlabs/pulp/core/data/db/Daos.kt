package dev.pumpkinlabs.pulp.core.data.db

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Transaction
import kotlinx.coroutines.flow.Flow

@Dao
interface DocumentDao {
    @Query("SELECT * FROM documents WHERE deletedAt IS NULL")
    fun observeActive(): Flow<List<DocumentEntity>>

    @Query("SELECT * FROM documents WHERE deletedAt IS NULL AND id = :id")
    fun observe(id: String): Flow<DocumentEntity?>

    @Query("SELECT * FROM documents WHERE deletedAt IS NOT NULL ORDER BY deletedAt DESC")
    fun observeDeleted(): Flow<List<DocumentEntity>>

    @Query("SELECT * FROM documents WHERE id = :id")
    suspend fun get(id: String): DocumentEntity?

    @Query("SELECT * FROM documents WHERE deletedAt IS NULL")
    suspend fun getActive(): List<DocumentEntity>

    @Query("SELECT * FROM documents")
    suspend fun getAll(): List<DocumentEntity>

    @Query("SELECT * FROM documents WHERE deletedAt IS NULL AND sha256 = :sha256 AND sizeBytes = :sizeBytes LIMIT 1")
    suspend fun findByHash(sha256: String, sizeBytes: Long): DocumentEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(document: DocumentEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertAll(documents: List<DocumentEntity>)

    @Query("UPDATE documents SET deletedAt = :now, lastModifiedAt = :now WHERE id = :id")
    suspend fun softDelete(id: String, now: Long)

    @Query("UPDATE documents SET deletedAt = NULL, lastModifiedAt = :now WHERE id = :id")
    suspend fun restore(id: String, now: Long)

    @Query("DELETE FROM documents WHERE id = :id")
    suspend fun delete(id: String)

    @Query("DELETE FROM documents WHERE deletedAt IS NOT NULL")
    suspend fun purgeDeleted()

    @Query("DELETE FROM documents")
    suspend fun deleteAll()

    @Query(
        "UPDATE documents SET lastPage = :page, lastPageFraction = :fraction, readingProgress = :progress, " +
            "readingStatus = :status, lastOpenedAt = :openedAt, lastModifiedAt = :openedAt WHERE id = :id",
    )
    suspend fun updateProgress(id: String, page: Int, fraction: Float, progress: Float, status: String, openedAt: Long)

    @Query("UPDATE documents SET lastOpenedAt = :openedAt WHERE id = :id")
    suspend fun touchOpened(id: String, openedAt: Long)

    @Query("UPDATE documents SET favorite = :favorite, lastModifiedAt = :now WHERE id = :id")
    suspend fun setFavorite(id: String, favorite: Boolean, now: Long)

    @Query("UPDATE documents SET collectionId = :collectionId, lastModifiedAt = :now WHERE id = :id")
    suspend fun setCollection(id: String, collectionId: String?, now: Long)

    @Query("UPDATE documents SET tagsJson = :tagsJson, lastModifiedAt = :now WHERE id = :id")
    suspend fun setTags(id: String, tagsJson: String, now: Long)

    @Query("UPDATE documents SET title = :title, lastModifiedAt = :now WHERE id = :id")
    suspend fun setTitle(id: String, title: String, now: Long)

    @Query("UPDATE documents SET coverFile = :coverFile WHERE id = :id")
    suspend fun setCover(id: String, coverFile: String?)

    @Query("UPDATE documents SET hasForms = :hasForms, hasSignatures = :hasSignatures WHERE id = :id")
    suspend fun setStructureFlags(id: String, hasForms: Boolean, hasSignatures: Boolean)
}

@Dao
interface CollectionDao {
    @Query("SELECT * FROM collections ORDER BY sortOrder, name")
    fun observeAll(): Flow<List<CollectionEntity>>

    @Query("SELECT * FROM collections ORDER BY sortOrder, name")
    suspend fun getAll(): List<CollectionEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(collection: CollectionEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertAll(collections: List<CollectionEntity>)

    @Query("DELETE FROM collections WHERE id = :id")
    suspend fun delete(id: String)

    @Query("UPDATE collections SET name = :name, colorArgb = :colorArgb WHERE id = :id")
    suspend fun update(id: String, name: String, colorArgb: Long)

    @Query("UPDATE documents SET collectionId = NULL WHERE collectionId = :id")
    suspend fun detachDocuments(id: String)

    @Query("DELETE FROM collections")
    suspend fun deleteAll()
}

@Dao
interface AnnotationDao {
    @Query("SELECT * FROM annotations WHERE documentId = :documentId ORDER BY pageIndex, zIndex, createdAt")
    suspend fun getForDocument(documentId: String): List<AnnotationEntity>

    @Query("SELECT * FROM annotations WHERE documentId = :documentId ORDER BY pageIndex, zIndex, createdAt")
    fun observeForDocument(documentId: String): Flow<List<AnnotationEntity>>

    @Query("SELECT * FROM annotations")
    suspend fun getAll(): List<AnnotationEntity>

    @Query("SELECT * FROM annotations ORDER BY createdAt DESC")
    fun observeAll(): Flow<List<AnnotationEntity>>

    @Query("SELECT * FROM annotations WHERE id = :id")
    suspend fun get(id: String): AnnotationEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(annotation: AnnotationEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertAll(annotations: List<AnnotationEntity>)

    @Query("DELETE FROM annotations WHERE id IN (:ids)")
    suspend fun deleteIds(ids: List<String>)

    @Query("DELETE FROM annotations WHERE documentId = :documentId")
    suspend fun deleteForDocument(documentId: String)

    @Query("DELETE FROM annotations")
    suspend fun deleteAll()
}

@Dao
interface StudyDao {
    // Bookmarks
    @Query("SELECT * FROM bookmarks ORDER BY createdAt DESC")
    fun observeAllBookmarks(): Flow<List<BookmarkEntity>>

    @Query("SELECT * FROM bookmarks WHERE documentId = :documentId ORDER BY pageIndex, createdAt")
    fun observeBookmarks(documentId: String): Flow<List<BookmarkEntity>>

    @Query("SELECT * FROM bookmarks WHERE documentId = :documentId ORDER BY pageIndex, createdAt")
    suspend fun getBookmarks(documentId: String): List<BookmarkEntity>

    @Query("SELECT * FROM bookmarks")
    suspend fun getAllBookmarks(): List<BookmarkEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertBookmark(bookmark: BookmarkEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertBookmarks(bookmarks: List<BookmarkEntity>)

    @Query("DELETE FROM bookmarks WHERE id = :id")
    suspend fun deleteBookmark(id: String)

    @Query("DELETE FROM bookmarks")
    suspend fun deleteAllBookmarks()

    // Notes
    @Query("SELECT * FROM notes ORDER BY updatedAt DESC")
    fun observeAllNotes(): Flow<List<NoteEntity>>

    @Query("SELECT * FROM notes WHERE documentId = :documentId ORDER BY pageIndex, updatedAt DESC")
    fun observeNotesForDocument(documentId: String): Flow<List<NoteEntity>>

    @Query("SELECT * FROM notes")
    suspend fun getAllNotes(): List<NoteEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertNote(note: NoteEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertNotes(notes: List<NoteEntity>)

    @Query("DELETE FROM notes WHERE id = :id")
    suspend fun deleteNote(id: String)

    @Query("DELETE FROM notes WHERE documentId = :documentId")
    suspend fun deleteNotesForDocument(documentId: String)

    @Query("DELETE FROM notes")
    suspend fun deleteAllNotes()

    // Flashcards
    @Query("SELECT * FROM flashcards ORDER BY dueAt, createdAt")
    fun observeAllFlashcards(): Flow<List<FlashcardEntity>>

    @Query("SELECT * FROM flashcards WHERE documentId = :documentId ORDER BY dueAt, createdAt")
    fun observeFlashcardsForDocument(documentId: String): Flow<List<FlashcardEntity>>

    @Query("SELECT * FROM flashcards")
    suspend fun getAllFlashcards(): List<FlashcardEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertFlashcard(card: FlashcardEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertFlashcards(cards: List<FlashcardEntity>)

    @Query("DELETE FROM flashcards WHERE id = :id")
    suspend fun deleteFlashcard(id: String)

    @Query("DELETE FROM flashcards")
    suspend fun deleteAllFlashcards()

    // Sessions
    @Query("SELECT * FROM study_sessions ORDER BY startedAt DESC LIMIT 200")
    fun observeRecentSessions(): Flow<List<StudySessionEntity>>

    @Query("SELECT * FROM study_sessions WHERE id = :id")
    suspend fun getSession(id: String): StudySessionEntity?

    @Query("SELECT * FROM study_sessions")
    suspend fun getAllSessions(): List<StudySessionEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertSession(session: StudySessionEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertSessions(sessions: List<StudySessionEntity>)

    @Query("DELETE FROM study_sessions")
    suspend fun deleteAllSessions()

    // Snippets
    @Query("SELECT * FROM text_snippets ORDER BY createdAt DESC")
    fun observeAllSnippets(): Flow<List<TextSnippetEntity>>

    @Query("SELECT * FROM text_snippets WHERE documentId = :documentId ORDER BY createdAt DESC")
    fun observeSnippetsForDocument(documentId: String): Flow<List<TextSnippetEntity>>

    @Query("SELECT * FROM text_snippets")
    suspend fun getAllSnippets(): List<TextSnippetEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertSnippet(snippet: TextSnippetEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertSnippets(snippets: List<TextSnippetEntity>)

    @Query("DELETE FROM text_snippets WHERE id = :id")
    suspend fun deleteSnippet(id: String)

    @Query("DELETE FROM text_snippets")
    suspend fun deleteAllSnippets()

    // OCR pages
    @Query("SELECT * FROM ocr_pages WHERE documentId = :documentId ORDER BY pageIndex")
    fun observeOcrPages(documentId: String): Flow<List<OcrPageEntity>>

    @Query("SELECT * FROM ocr_pages WHERE documentId = :documentId ORDER BY pageIndex")
    suspend fun getOcrPages(documentId: String): List<OcrPageEntity>

    @Query("SELECT * FROM ocr_pages")
    suspend fun getAllOcrPages(): List<OcrPageEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertOcrPage(page: OcrPageEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertOcrPages(pages: List<OcrPageEntity>)

    @Query("DELETE FROM ocr_pages WHERE documentId = :documentId AND pageIndex = :pageIndex")
    suspend fun deleteOcrPage(documentId: String, pageIndex: Int)

    @Query("DELETE FROM ocr_pages WHERE documentId = :documentId")
    suspend fun deleteOcrForDocument(documentId: String)

    @Query("DELETE FROM ocr_pages")
    suspend fun deleteAllOcrPages()

    // Backup history
    @Query("SELECT * FROM backup_history ORDER BY createdAt DESC LIMIT 100")
    fun observeBackupHistory(): Flow<List<BackupHistoryEntity>>

    @Query("SELECT * FROM backup_history ORDER BY createdAt DESC")
    suspend fun getBackupHistory(): List<BackupHistoryEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertBackupHistory(entry: BackupHistoryEntity)

    @Query("DELETE FROM backup_history WHERE id = :id")
    suspend fun deleteBackupHistory(id: String)

    @Query("DELETE FROM backup_history")
    suspend fun deleteAllBackupHistory()
}

@Dao
interface MaintenanceDao {
    @Query("DELETE FROM notes WHERE documentId = :documentId")
    suspend fun deleteNotesForDocument(documentId: String)

    @Query("DELETE FROM flashcards WHERE documentId = :documentId")
    suspend fun deleteFlashcardsForDocument(documentId: String)

    @Query("DELETE FROM bookmarks WHERE documentId = :documentId")
    suspend fun deleteBookmarksForDocument(documentId: String)

    @Query("DELETE FROM text_snippets WHERE documentId = :documentId")
    suspend fun deleteSnippetsForDocument(documentId: String)
}
