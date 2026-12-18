package dev.pumpkinlabs.pulp.core.common.model

import kotlinx.serialization.Serializable

/** How Pulp accesses the bytes of a document. */
@Serializable
enum class DocumentMode {
    /** Reads the user's PDF in place through a Storage Access Framework URI. */
    REFERENCE,

    /** Pulp owns a private copy in its managed library. */
    MANAGED,
}

@Serializable
enum class ReadingStatus { UNREAD, IN_PROGRESS, FINISHED }

@Serializable
enum class DocumentSort { RECENT, TITLE, ADDED, SIZE, PAGE_COUNT }

@Serializable
data class DocumentSummary(
    val id: String,
    val title: String,
    val author: String = "",
    val subject: String = "",
    val uri: String,
    val mode: DocumentMode = DocumentMode.REFERENCE,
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
    val tags: List<String> = emptyList(),
    val coverFile: String? = null,
    val sha256: String? = null,
    val readingStatus: ReadingStatus = ReadingStatus.UNREAD,
    val deletedAt: Long? = null,
    val isEncrypted: Boolean = false,
    val hasSignatures: Boolean = false,
    val hasForms: Boolean = false,
)

@Serializable
data class CollectionSummary(
    val id: String,
    val name: String,
    val colorArgb: Long = 0xFFD96B1F,
    val createdAt: Long = 0,
    val documentCount: Int = 0,
)

@Serializable
data class DocumentDetails(
    val document: DocumentSummary,
    val annotationCount: Int = 0,
    val highlightCount: Int = 0,
    val bookmarkCount: Int = 0,
    val noteCount: Int = 0,
    val ocrPageCount: Int = 0,
)

@Serializable
data class PdfMetadataInfo(
    val title: String = "",
    val author: String = "",
    val subject: String = "",
    val keywords: String = "",
    val creator: String = "",
    val producer: String = "",
    val creationDate: String = "",
    val modificationDate: String = "",
)

@Serializable
data class PageSizePt(val width: Float, val height: Float) {
    init {
        require(width > 0f && height > 0f) { "Page dimensions must be positive" }
    }

    fun rotated(quarterTurnsClockwise: Int): PageSizePt =
        if (quarterTurnsClockwise.mod(4) % 2 == 0) this else PageSizePt(height, width)
}

@Serializable
data class OutlineNode(
    val title: String,
    val pageIndex: Int,
    val children: List<OutlineNode> = emptyList(),
)

@Serializable
data class PdfLinkInfo(
    val pageIndex: Int,
    val left: Float,
    val top: Float,
    val right: Float,
    val bottom: Float,
    val destinationPage: Int? = null,
    val uri: String? = null,
) {
    val width: Float get() = right - left
    val height: Float get() = bottom - top
}

@Serializable
data class PdfSearchHit(
    val pageIndex: Int,
    val snippet: String,
    val startChar: Int = -1,
    val charCount: Int = 0,
    val source: SearchSource = SearchSource.EMBEDDED,
    val bounds: List<Float> = emptyList(),
)

@Serializable
enum class SearchSource { EMBEDDED, OCR, NOTE, HIGHLIGHT }

@Serializable
data class OcrWord(
    val text: String,
    val left: Float,
    val top: Float,
    val right: Float,
    val bottom: Float,
    val confidence: Int,
)

@Serializable
data class OcrPageText(
    val pageIndex: Int,
    val language: String,
    val text: String,
    val words: List<OcrWord> = emptyList(),
    val meanConfidence: Int = 0,
    val recognizedAt: Long = 0,
)

@Serializable
enum class FormFieldKind { TEXT, CHECKBOX, RADIO, COMBOBOX, LISTBOX, SIGNATURE, UNKNOWN }

@Serializable
data class FormFieldInfo(
    val name: String,
    val kind: FormFieldKind,
    val value: String = "",
    val options: List<String> = emptyList(),
    val readOnly: Boolean = false,
    val required: Boolean = false,
    val pageIndex: Int = -1,
    val multiline: Boolean = false,
    val signed: Boolean = false,
)

@Serializable
data class TextSelection(
    val pageIndex: Int,
    val text: String,
    val rects: List<List<Float>> = emptyList(),
)

@Serializable
data class ExtractedTextPage(val pageIndex: Int, val text: String)

@Serializable
data class DocumentOpenError(
    val kind: OpenErrorKind,
    val message: String,
)

@Serializable
enum class OpenErrorKind { PASSWORD_REQUIRED, INVALID_PASSWORD, CORRUPT, TOO_LARGE, IO, UNSUPPORTED, NOT_FOUND }

@Serializable
data class DocumentStats(
    val pageCount: Int,
    val fileSizeBytes: Long,
    val annotationCount: Int = 0,
    val ocrPages: Int = 0,
    val lastOpenedAt: Long? = null,
    val sha256: String? = null,
)
