package dev.pumpkinlabs.pulp.core.data.backup

import dev.pumpkinlabs.pulp.core.data.AppSettings
import kotlinx.serialization.Serializable

@Serializable
data class AnnotationBackupRecord(
    val id: String,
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
    val payloadSha256: String = "",
    val byteSize: Long = 0,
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

@Serializable
data class SettingsBackup(
    val language: String = "fa",
    val dark: Boolean = false,
    val readerTheme: String = "PAPER",
    val pageFilter: String = "NONE",
    val pagedMode: Boolean = true,
    val reflowFontScale: Float = 1f,
    val reflowFont: String = "SERIF",
    val comicRtl: Boolean = false,
    val backupFrequency: String = "off",
    val backupFolderUri: String = "",
    val backupEncrypt: Boolean = false,
    val backupIncludeDocuments: Boolean = false,
    val backupRetention: Int = 5,
) {
    companion object {
        fun from(settings: AppSettings): SettingsBackup = SettingsBackup(
            language = settings.language.tag,
            dark = settings.dark,
            readerTheme = settings.readerTheme.key,
            pageFilter = settings.pageFilter.key,
            pagedMode = settings.pagedMode,
            reflowFontScale = settings.reflowFontScale,
            reflowFont = settings.reflowFont.key,
            comicRtl = settings.comicRtl,
            backupFrequency = settings.backupFrequency,
            backupFolderUri = settings.backupFolderUri,
            backupEncrypt = settings.backupEncrypt,
            backupIncludeDocuments = settings.backupIncludeDocuments,
            backupRetention = settings.backupRetention,
        )
    }
}
