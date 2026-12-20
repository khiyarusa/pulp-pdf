package dev.pumpkinlabs.pulp.core.common.model

import dev.pumpkinlabs.pulp.core.common.annotation.ToolDockConfig
import kotlinx.serialization.Serializable

@Serializable
enum class ReaderLayoutMode { CONTINUOUS, SINGLE_PAGE, TWO_PAGE }

@Serializable
enum class FitMode { WIDTH, PAGE, CUSTOM }

@Serializable
enum class ReadingTheme { PAPER, SEPIA, NIGHT, BLACK, CUSTOM }

@Serializable
enum class PageTransition { NONE, FADE, SLIDE }

@Serializable
enum class BookmarkKind { BOOKMARK, IMPORTANT_PAGE }

@Serializable
data class ReaderPreferences(
    val layoutMode: ReaderLayoutMode = ReaderLayoutMode.CONTINUOUS,
    val fitMode: FitMode = FitMode.WIDTH,
    val readingTheme: ReadingTheme = ReadingTheme.PAPER,
    val customBackgroundArgb: Long = 0xFFF4EFE6,
    val pageTransition: PageTransition = PageTransition.FADE,
    val keepScreenOn: Boolean = true,
    val lockOrientation: Boolean = false,
    val stylusOnlyDrawing: Boolean = false,
    val palmRejection: Boolean = true,
    val pressureSensitivity: Boolean = true,
    val smoothing: Float = 0.35f,
    val brightness: Float = -1f,
    val cropMargins: Boolean = false,
    /** Comfort filter applied to rendered PDF pages: NONE, NIGHT, INVERT, GRAYSCALE or SEPIA. */
    val pageFilter: String = "NONE",
    val tapTurnsPage: Boolean = false,
    val defaultZoom: Float = 1f,
    /** Last active annotation tool; restored when re-entering drawing mode or reopening a file. */
    val lastDrawingTool: String = Tool.BALLPOINT.name,
    /** Ordered names of tools pinned in the reader drawing dock (user-customizable). */
    val quickTools: List<String> = ToolDockConfig.DEFAULT_QUICK_TOOL_NAMES,
)

@Serializable
data class AppPreferences(
    val themeMode: String = "system", // system | light | dark
    val dynamicColor: Boolean = false,
    val accentTheme: String = "pumpkin", // pumpkin | ocean | forest | berry | violet | graphite
    val amoledDark: Boolean = false,
    val languageTag: String = "system", // system | en | fa
    val libraryViewMode: String = "grid", // grid | list
    val librarySort: String = "RECENT", // DocumentSort name
    val dailyGoalMinutes: Int = 20,
    val reader: ReaderPreferences = ReaderPreferences(),
    val toolStyles: Map<String, AnnotationStyle> = emptyMap(),
    val recentColors: List<Long> = emptyList(),
    val favoriteColors: List<Long> = AnnotationPresets.favoriteColors,
    val backupFrequency: String = "off", // off | daily | weekly
    val backupFolderUri: String? = null,
    val backupEncrypt: Boolean = false,
    val backupIncludeDocuments: Boolean = false,
    val backupRetention: Int = 5,
    val lastBackupAt: Long? = null,
    val onboardingDone: Boolean = false,
)

@Serializable
data class StudySessionRecord(
    val id: String,
    val documentId: String? = null,
    val startedAt: Long,
    val endedAt: Long? = null,
    val durationSeconds: Long = 0,
    val pagesVisited: Int = 0,
)

@Serializable
data class StudyNote(
    val id: String,
    val documentId: String? = null,
    val pageIndex: Int? = null,
    val chapter: String = "",
    val title: String,
    val body: String,
    val tags: List<String> = emptyList(),
    val createdAt: Long = 0,
    val updatedAt: Long = 0,
)

@Serializable
enum class FlashcardRating { AGAIN, HARD, GOOD, EASY }

@Serializable
data class Flashcard(
    val id: String,
    val documentId: String? = null,
    val pageIndex: Int? = null,
    val front: String,
    val back: String,
    val tags: List<String> = emptyList(),
    val createdAt: Long = 0,
    val updatedAt: Long = 0,
    val dueAt: Long = 0,
    val intervalDays: Float = 0f,
    val ease: Float = 2.5f,
    val reviews: Int = 0,
    val lapses: Int = 0,
    val lastReviewedAt: Long? = null,
)

@Serializable
data class Bookmark(
    val id: String,
    val documentId: String,
    val pageIndex: Int,
    val label: String,
    val kind: BookmarkKind = BookmarkKind.BOOKMARK,
    val createdAt: Long = 0,
)

@Serializable
data class TextSnippet(
    val id: String,
    val documentId: String,
    val pageIndex: Int,
    val text: String,
    val createdAt: Long = 0,
)
