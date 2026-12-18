package dev.pumpkinlabs.pulp.core.data.data

import kotlinx.serialization.Serializable

@Serializable
data class AnnotationBackupRecord(
    val id: String,
    val documentId: String,
    val pageIndex: Int,
    val type: String,
    val text: String = "",
    val colorArgb: Long = 0,
    val zIndex: Int = 0,
    val payloadFile: String,
    val createdAt: Long = 0,
    val updatedAt: Long = 0,
)

@Serializable
data class OcrBackupRecord(
    val documentId: String,
    val pageIndex: Int,
    val language: String,
    val text: String,
    val wordsJson: String,
    val meanConfidence: Int = 0,
    val recognizedAt: Long = 0,
)

@Serializable
data class StudyBackup(
    val notes: List<dev.pumpkinlabs.pulp.core.common.model.StudyNote> = emptyList(),
    val flashcards: List<dev.pumpkinlabs.pulp.core.common.model.Flashcard> = emptyList(),
    val bookmarks: List<dev.pumpkinlabs.pulp.core.common.model.Bookmark> = emptyList(),
    val snippets: List<dev.pumpkinlabs.pulp.core.common.model.TextSnippet> = emptyList(),
    val sessions: List<dev.pumpkinlabs.pulp.core.common.model.StudySessionRecord> = emptyList(),
    val ocrPages: List<OcrBackupRecord> = emptyList(),
)

@Serializable
data class AnnotationsBackup(val annotations: List<AnnotationBackupRecord> = emptyList())
