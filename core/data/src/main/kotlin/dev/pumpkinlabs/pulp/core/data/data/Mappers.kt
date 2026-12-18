package dev.pumpkinlabs.pulp.core.data.data

import dev.pumpkinlabs.pulp.core.common.backup.PulpJson
import dev.pumpkinlabs.pulp.core.common.model.AnnotationSummary
import dev.pumpkinlabs.pulp.core.common.model.AnnotationType
import dev.pumpkinlabs.pulp.core.common.model.Bookmark
import dev.pumpkinlabs.pulp.core.common.model.BookmarkKind
import dev.pumpkinlabs.pulp.core.common.model.CollectionSummary
import dev.pumpkinlabs.pulp.core.common.model.DocumentMode
import dev.pumpkinlabs.pulp.core.common.model.DocumentSummary
import dev.pumpkinlabs.pulp.core.common.model.Flashcard
import dev.pumpkinlabs.pulp.core.common.model.PageBox
import dev.pumpkinlabs.pulp.core.common.model.ReadingStatus
import dev.pumpkinlabs.pulp.core.common.model.StudyNote
import dev.pumpkinlabs.pulp.core.common.model.StudySessionRecord
import dev.pumpkinlabs.pulp.core.common.model.TextSnippet
import dev.pumpkinlabs.pulp.core.data.db.AnnotationEntity
import dev.pumpkinlabs.pulp.core.data.db.BookmarkEntity
import dev.pumpkinlabs.pulp.core.data.db.CollectionEntity
import dev.pumpkinlabs.pulp.core.data.db.DocumentEntity
import dev.pumpkinlabs.pulp.core.data.db.FlashcardEntity
import dev.pumpkinlabs.pulp.core.data.db.NoteEntity
import dev.pumpkinlabs.pulp.core.data.db.StudySessionEntity
import dev.pumpkinlabs.pulp.core.data.db.TextSnippetEntity
import kotlinx.serialization.encodeToString

    fun decodeTags(json: String): List<String> = runCatching { PulpJson.decodeFromString<List<String>>(json) }.getOrDefault(emptyList())

    fun encodeTags(tags: List<String>): String =
        PulpJson.encodeToString(tags.map { it.trim() }.filter { it.isNotEmpty() }.distinct().take(40))

    fun DocumentEntity.toSummary(): DocumentSummary = DocumentSummary(
        id = id,
        title = title,
        author = author,
        subject = subject,
        uri = uri,
        mode = runCatching { DocumentMode.valueOf(mode) }.getOrDefault(DocumentMode.REFERENCE),
        localPath = localPath,
        mimeType = mimeType,
        sizeBytes = sizeBytes,
        pageCount = pageCount,
        addedAt = addedAt,
        lastOpenedAt = lastOpenedAt,
        lastModifiedAt = lastModifiedAt,
        lastPage = lastPage,
        lastPageFraction = lastPageFraction,
        readingProgress = readingProgress,
        favorite = favorite,
        collectionId = collectionId,
        tags = decodeTags(tagsJson),
        coverFile = coverFile,
        sha256 = sha256,
        readingStatus = runCatching { ReadingStatus.valueOf(readingStatus) }.getOrDefault(ReadingStatus.UNREAD),
        deletedAt = deletedAt,
        isEncrypted = isEncrypted,
        hasSignatures = hasSignatures,
        hasForms = hasForms,
    )

    fun DocumentSummary.toEntity(tagsJson: String = encodeTags(tags)): DocumentEntity = DocumentEntity(
        id = id,
        title = title,
        author = author,
        subject = subject,
        uri = uri,
        mode = mode.name,
        localPath = localPath,
        mimeType = mimeType,
        sizeBytes = sizeBytes,
        pageCount = pageCount,
        addedAt = addedAt,
        lastOpenedAt = lastOpenedAt,
        lastModifiedAt = lastModifiedAt,
        lastPage = lastPage,
        lastPageFraction = lastPageFraction,
        readingProgress = readingProgress,
        favorite = favorite,
        collectionId = collectionId,
        tagsJson = tagsJson,
        coverFile = coverFile,
        sha256 = sha256,
        readingStatus = readingStatus.name,
        deletedAt = deletedAt,
        isEncrypted = isEncrypted,
        hasSignatures = hasSignatures,
        hasForms = hasForms,
    )

    fun CollectionEntity.toSummary(documentCount: Int = 0): CollectionSummary =
        CollectionSummary(id, name, colorArgb, createdAt, documentCount)

    fun AnnotationEntity.toSummary(): AnnotationSummary = AnnotationSummary(
        id = id,
        documentId = documentId,
        pageIndex = pageIndex,
        type = runCatching { AnnotationType.valueOf(type) }.getOrDefault(AnnotationType.INK),
        text = text,
        colorArgb = colorArgb,
        createdAt = createdAt,
        updatedAt = updatedAt,
        bounds = PageBox(boundsLeft, boundsTop, boundsRight, boundsBottom),
    )

    fun BookmarkEntity.toModel(): Bookmark = Bookmark(
        id = id,
        documentId = documentId,
        pageIndex = pageIndex,
        label = label,
        kind = runCatching { BookmarkKind.valueOf(kind) }.getOrDefault(BookmarkKind.BOOKMARK),
        createdAt = createdAt,
    )

    fun NoteEntity.toModel(): StudyNote = StudyNote(
        id = id,
        documentId = documentId,
        pageIndex = pageIndex,
        chapter = chapter,
        title = title,
        body = body,
        tags = decodeTags(tagsJson),
        createdAt = createdAt,
        updatedAt = updatedAt,
    )

    fun FlashcardEntity.toModel(): Flashcard = Flashcard(
        id = id,
        documentId = documentId,
        pageIndex = pageIndex,
        front = front,
        back = back,
        tags = decodeTags(tagsJson),
        createdAt = createdAt,
        updatedAt = updatedAt,
        dueAt = dueAt,
        intervalDays = intervalDays,
        ease = ease,
        reviews = reviews,
        lapses = lapses,
        lastReviewedAt = lastReviewedAt,
    )

    fun StudySessionEntity.toModel(): StudySessionRecord =
        StudySessionRecord(id, documentId, startedAt, endedAt, durationSeconds, pagesVisited)

    fun TextSnippetEntity.toModel(): TextSnippet = TextSnippet(id, documentId, pageIndex, text, createdAt)
