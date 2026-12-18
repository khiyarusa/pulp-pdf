package dev.pumpkinlabs.pulp.core.data.db

import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey

@Entity(
    tableName = "documents",
    indices = [Index("lastOpenedAt"), Index("collectionId"), Index("deletedAt"), Index("sha256")],
)
data class DocumentEntity(
    @PrimaryKey val id: String,
    val title: String,
    val author: String = "",
    val subject: String = "",
    val uri: String,
    val mode: String,
    val localPath: String? = null,
    val mimeType: String = "application/pdf",
    val sizeBytes: Long = 0,
    val pageCount: Int = 0,
    val addedAt: Long = 0,
    val lastOpenedAt: Long? = null,
    val lastModifiedAt: Long = 0,
    val lastPage: Int = 0,
    val lastPageFraction: Float = 0f,
    val readingProgress: Float = 0f,
    val favorite: Boolean = false,
    val collectionId: String? = null,
    val tagsJson: String = "[]",
    val coverFile: String? = null,
    val sha256: String? = null,
    val readingStatus: String = "UNREAD",
    val deletedAt: Long? = null,
    val isEncrypted: Boolean = false,
    val hasSignatures: Boolean = false,
    val hasForms: Boolean = false,
)

@Entity(tableName = "collections", indices = [Index(value = ["name"], unique = true)])
data class CollectionEntity(
    @PrimaryKey val id: String,
    val name: String,
    val colorArgb: Long = 0xFFD96B1F,
    val createdAt: Long = 0,
    val sortOrder: Int = 0,
)

@Entity(
    tableName = "annotations",
    foreignKeys = [
        ForeignKey(
            entity = DocumentEntity::class,
            parentColumns = ["id"],
            childColumns = ["documentId"],
            onDelete = ForeignKey.CASCADE,
        ),
    ],
    indices = [Index("documentId"), Index(value = ["documentId", "pageIndex"])],
)
data class AnnotationEntity(
    @PrimaryKey val id: String,
    val documentId: String,
    val pageIndex: Int,
    val type: String,
    val text: String = "",
    val colorArgb: Long = 0,
    val boundsLeft: Float = 0f,
    val boundsTop: Float = 0f,
    val boundsRight: Float = 0f,
    val boundsBottom: Float = 0f,
    val zIndex: Int = 0,
    val payloadFile: String,
    val payloadSha256: String,
    val byteSize: Long = 0,
    val createdAt: Long = 0,
    val updatedAt: Long = 0,
)

@Entity(tableName = "bookmarks", indices = [Index("documentId"), Index("pageIndex")])
data class BookmarkEntity(
    @PrimaryKey val id: String,
    val documentId: String,
    val pageIndex: Int,
    val label: String = "",
    val kind: String = "BOOKMARK",
    val createdAt: Long = 0,
)

@Entity(tableName = "notes", indices = [Index("documentId"), Index("updatedAt")])
data class NoteEntity(
    @PrimaryKey val id: String,
    val documentId: String? = null,
    val pageIndex: Int? = null,
    val chapter: String = "",
    val title: String,
    val body: String,
    val tagsJson: String = "[]",
    val createdAt: Long = 0,
    val updatedAt: Long = 0,
)

@Entity(tableName = "flashcards", indices = [Index("documentId"), Index("dueAt")])
data class FlashcardEntity(
    @PrimaryKey val id: String,
    val documentId: String? = null,
    val pageIndex: Int? = null,
    val front: String,
    val back: String,
    val tagsJson: String = "[]",
    val createdAt: Long = 0,
    val updatedAt: Long = 0,
    val dueAt: Long = 0,
    val intervalDays: Float = 0f,
    val ease: Float = 2.5f,
    val reviews: Int = 0,
    val lapses: Int = 0,
    val lastReviewedAt: Long? = null,
)

@Entity(tableName = "study_sessions", indices = [Index("documentId"), Index("startedAt")])
data class StudySessionEntity(
    @PrimaryKey val id: String,
    val documentId: String? = null,
    val startedAt: Long,
    val endedAt: Long? = null,
    val durationSeconds: Long = 0,
    val pagesVisited: Int = 0,
)

@Entity(tableName = "text_snippets", indices = [Index("documentId")])
data class TextSnippetEntity(
    @PrimaryKey val id: String,
    val documentId: String,
    val pageIndex: Int,
    val text: String,
    val createdAt: Long = 0,
)

@Entity(
    tableName = "ocr_pages",
    primaryKeys = ["documentId", "pageIndex"],
    indices = [Index("documentId")],
)
data class OcrPageEntity(
    val documentId: String,
    val pageIndex: Int,
    val language: String,
    val text: String,
    val wordsJson: String,
    val meanConfidence: Int = 0,
    val recognizedAt: Long = 0,
)

@Entity(tableName = "backup_history", indices = [Index("createdAt")])
data class BackupHistoryEntity(
    @PrimaryKey val id: String,
    val fileName: String,
    val createdAt: Long,
    val sizeBytes: Long = 0,
    val kind: String = "MANUAL",
    val encrypted: Boolean = false,
    val verified: Boolean = false,
    val location: String = "",
    val note: String = "",
)
