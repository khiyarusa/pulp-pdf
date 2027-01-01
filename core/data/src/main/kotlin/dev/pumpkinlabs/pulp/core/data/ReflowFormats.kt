package dev.pumpkinlabs.pulp.core.data

/**
 * Mapping between Rust format ids, stored MIME types and the reader route. Reflowable documents
 * (EPUB, FB2, MOBI, HTML, RTF, Markdown, plain text) are extracted by the Rust core and rendered
 * by the reflow reader; everything else in the library is a PDF handled by the paged reader.
 */
object ReflowFormats {
    const val PDF_MIME = "application/pdf"

    /** Formats the Rust reflow engine extracts right now. */
    val openableIds: Set<String> = setOf("epub", "fb2", "mobi", "html", "markdown", "rtf", "text", "txt")

    fun isPdf(mimeType: String?): Boolean =
        mimeType?.lowercase()?.startsWith(PDF_MIME) == true

    fun isReflow(mimeType: String?): Boolean = !isPdf(mimeType)

    fun mimeFor(formatId: String): String = when (formatId.lowercase()) {
        "pdf" -> PDF_MIME
        "epub" -> "application/epub+zip"
        "fb2" -> "application/x-fictionbook+xml"
        "mobi" -> "application/x-mobipocket-ebook"
        "html" -> "text/html"
        "markdown" -> "text/markdown"
        "rtf" -> "application/rtf"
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
