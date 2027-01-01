package dev.pumpkinlabs.pulp.core.data

/** Which reader screen opens a library document. */
enum class DocumentKind { PDF, REFLOW, SHEET, SLIDES }

/**
 * Mapping between Rust format ids, stored MIME types and the reader route. PDFs use the paged
 * reader; reflowable documents (EPUB, FB2, MOBI, HTML, RTF, Markdown, plain text, DOCX, ODT) use
 * the reflow reader; spreadsheets (XLSX, ODS, CSV, TSV) use the sheet viewer; presentations
 * (PPTX, ODP) use the slide viewer.
 */
object ReflowFormats {
    const val PDF_MIME = "application/pdf"

    /** Formats the Rust reflow engine extracts right now. */
    val openableIds: Set<String> = setOf(
        "epub", "fb2", "mobi", "html", "markdown", "rtf", "text", "txt", "docx", "odt",
    )

    /** Formats the Rust sheet extractor opens right now. */
    val sheetIds: Set<String> = setOf("xlsx", "ods", "csv", "tsv")

    /** Formats the Rust slide extractor opens right now. */
    val slideIds: Set<String> = setOf("pptx", "odp")

    fun isPdf(mimeType: String?): Boolean = kindFor(mimeType) == DocumentKind.PDF

    fun isReflow(mimeType: String?): Boolean = kindFor(mimeType) == DocumentKind.REFLOW

    fun kindFor(mimeType: String?): DocumentKind {
        val id = formatIdFor(mimeType)
        return when {
            id == "pdf" -> DocumentKind.PDF
            id in sheetIds -> DocumentKind.SHEET
            id in slideIds -> DocumentKind.SLIDES
            else -> DocumentKind.REFLOW
        }
    }

    fun mimeFor(formatId: String): String = when (formatId.lowercase()) {
        "pdf" -> PDF_MIME
        "epub" -> "application/epub+zip"
        "fb2" -> "application/x-fictionbook+xml"
        "mobi" -> "application/x-mobipocket-ebook"
        "html" -> "text/html"
        "markdown" -> "text/markdown"
        "rtf" -> "application/rtf"
        "docx" -> "application/vnd.openxmlformats-officedocument.wordprocessingml.document"
        "odt" -> "application/vnd.oasis.opendocument.text"
        "xlsx" -> "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet"
        "ods" -> "application/vnd.oasis.opendocument.spreadsheet"
        "csv" -> "text/csv"
        "tsv" -> "text/tab-separated-values"
        "pptx" -> "application/vnd.openxmlformats-officedocument.presentationml.presentation"
        "odp" -> "application/vnd.oasis.opendocument.presentation"
        "text", "txt" -> "text/plain"
        else -> "application/octet-stream"
    }

    fun formatIdFor(mimeType: String?): String = when (mimeType?.lowercase()?.substringBefore(';')?.trim()) {
        "application/pdf" -> "pdf"
        "application/epub+zip" -> "epub"
        "application/x-fictionbook+xml", "application/fb2+xml" -> "fb2"
        "application/x-mobipocket-ebook" -> "mobi"
        "text/html", "application/xhtml+xml" -> "html"
        "text/markdown", "text/x-markdown" -> "markdown"
        "application/rtf", "text/rtf" -> "rtf"
        "application/vnd.openxmlformats-officedocument.wordprocessingml.document" -> "docx"
        "application/vnd.oasis.opendocument.text" -> "odt"
        "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet" -> "xlsx"
        "application/vnd.oasis.opendocument.spreadsheet" -> "ods"
        "text/csv", "application/csv" -> "csv"
        "text/tab-separated-values" -> "tsv"
        "application/vnd.openxmlformats-officedocument.presentationml.presentation" -> "pptx"
        "application/vnd.oasis.opendocument.presentation" -> "odp"
        else -> "text"
    }

    /** Extension used for the stored copy of an imported file. */
    fun extensionFor(formatId: String, fallback: String): String = when (formatId.lowercase()) {
        "pdf" -> "pdf"
        "epub" -> "epub"
        "fb2" -> "fb2"
        "mobi" -> "mobi"
        "html" -> "html"
        "markdown" -> "md"
        "rtf" -> "rtf"
        "docx" -> "docx"
        "odt" -> "odt"
        "xlsx" -> "xlsx"
        "ods" -> "ods"
        "csv" -> "csv"
        "tsv" -> "tsv"
        "pptx" -> "pptx"
        "odp" -> "odp"
        "text", "txt" -> "txt"
        else -> fallback.ifBlank { "bin" }
    }

    /** Image formats the library cover loader can decode directly. */
    fun coverExtensionFor(mime: String?): String? = when (mime?.lowercase()?.substringBefore(';')?.trim()) {
        "image/png" -> "png"
        "image/jpeg", "image/jpg" -> "jpg"
        "image/webp" -> "webp"
        "image/gif" -> "gif"
        else -> null
    }
}
