package dev.pumpkinlabs.pulp.core.common.reader

/** File types Pulp can import. Non-PDF formats are converted into a managed PDF copy. */
enum class ImportFormat { PDF, TEXT, MARKDOWN, HTML, EPUB, DOCX, IMAGE, COMIC_ARCHIVE, UNSUPPORTED }

object DocumentFormats {
    /** MIME filters for the Android document picker. */
    val pickerMimeTypes: Array<String> = arrayOf(
        "application/pdf",
        "text/plain",
        "text/markdown",
        "image/*",
        "application/vnd.comicbook+zip",
        "application/zip",
        "text/html",
        "application/epub+zip",
        "application/vnd.openxmlformats-officedocument.wordprocessingml.document",
        "application/octet-stream",
    )

    private val imageExtensions = setOf("jpg", "jpeg", "png", "webp", "bmp", "gif", "heic", "heif")
    private val markdownExtensions = setOf("md", "markdown", "mdown", "mkd")
    private val textExtensions = setOf("txt", "text", "log", "csv", "tsv", "json", "xml", "ini", "conf", "yaml", "yml")
    private val comicExtensions = setOf("cbz", "zip")
    private val htmlExtensions = setOf("html", "htm", "xhtml")
    private val nonComicZipExtensions = setOf("xlsx", "pptx", "odt", "ods", "odp", "apk", "jar")

    /** Detects the import format from filename, MIME type and optional content header bytes. */
    fun detect(displayName: String?, mimeType: String?, header: ByteArray? = null): ImportFormat {
        val name = displayName.orEmpty().trim()
        val ext = if ('.' in name) name.substringAfterLast('.').lowercase() else ""
        val mime = mimeType.orEmpty().substringBefore(';').trim().lowercase()

        if (startsWith(header, "%PDF".toByteArray(Charsets.US_ASCII))) return ImportFormat.PDF
        if (looksLikeImage(header)) return ImportFormat.IMAGE
        val zipHeader = header != null && header.size >= 2 &&
            header[0] == 0x50.toByte() && header[1] == 0x4B.toByte()
        // Other ZIP-based office/e-book containers are not comic archives; reject them explicitly
        // instead of failing later with a confusing "no images" message.
        if (mime in setOf("application/epub+zip", "application/vnd.openxmlformats-officedocument.wordprocessingml.document") ||
            ext == "epub" || ext == "docx"
        ) {
            return when {
                mime == "application/epub+zip" || ext == "epub" -> ImportFormat.EPUB
                else -> ImportFormat.DOCX
            }
        }
        if (mime == "text/html" || mime == "application/xhtml+xml" || ext in htmlExtensions) {
            return ImportFormat.HTML
        }
        if (ext in nonComicZipExtensions) return ImportFormat.UNSUPPORTED

        return when {
            mime == "application/pdf" || ext == "pdf" -> ImportFormat.PDF
            mime == "text/markdown" || ext in markdownExtensions -> ImportFormat.MARKDOWN
            mime.startsWith("image/") || ext in imageExtensions -> ImportFormat.IMAGE
            mime == "application/vnd.comicbook+zip" || mime == "application/x-cbz" -> ImportFormat.COMIC_ARCHIVE
            ext in comicExtensions -> ImportFormat.COMIC_ARCHIVE
            zipHeader -> ImportFormat.COMIC_ARCHIVE
            mime == "text/plain" || mime.startsWith("text/") || ext in textExtensions -> ImportFormat.TEXT
            header != null && looksLikeText(header) -> ImportFormat.TEXT
            else -> ImportFormat.UNSUPPORTED
        }
    }

    fun mimeFor(format: ImportFormat, originalMime: String?): String {
        val clean = originalMime.orEmpty().substringBefore(';').trim().lowercase()
        return when (format) {
            ImportFormat.PDF -> "application/pdf"
            ImportFormat.TEXT -> "text/plain"
            ImportFormat.MARKDOWN -> "text/markdown"
            ImportFormat.HTML -> "text/html"
            ImportFormat.EPUB -> "application/epub+zip"
            ImportFormat.DOCX -> "application/vnd.openxmlformats-officedocument.wordprocessingml.document"
            ImportFormat.IMAGE -> if (clean.startsWith("image/")) clean else "image/*"
            ImportFormat.COMIC_ARCHIVE -> "application/vnd.comicbook+zip"
            ImportFormat.UNSUPPORTED -> clean
        }
    }

    /** Short badge for converted/non-PDF documents; null for ordinary PDFs. */
    fun badgeLabel(mimeType: String?): String? {
        val mime = mimeType.orEmpty().lowercase()
        return when {
            mime == "text/markdown" -> "MD"
            mime == "text/html" -> "HTML"
            mime == "text/plain" || mime.startsWith("text/") -> "TXT"
            mime == "application/epub+zip" -> "EPUB"
            mime == "application/vnd.openxmlformats-officedocument.wordprocessingml.document" -> "DOCX"
            mime.startsWith("image/") -> "IMG"
            mime == "application/vnd.comicbook+zip" || mime == "application/x-cbz" -> "CBZ"
            else -> null
        }
    }

    fun titleFromFileName(name: String?): String {
        val raw = name.orEmpty().substringAfterLast('/').substringAfterLast('\\').trim()
        val stem = if ('.' in raw && raw.substringBeforeLast('.').isNotBlank()) raw.substringBeforeLast('.') else raw
        return stem.replace(Regex("\\s+"), " ").trim().take(180).ifBlank { "Untitled document" }
    }

    private fun startsWith(header: ByteArray?, magic: ByteArray): Boolean {
        if (header == null || header.size < magic.size) return false
        for (i in magic.indices) if (header[i] != magic[i]) return false
        return true
    }

    private fun looksLikeImage(header: ByteArray?): Boolean {
        if (header == null || header.size < 4) return false
        val b0 = header[0].toInt() and 0xFF
        val b1 = header[1].toInt() and 0xFF
        val b2 = header[2].toInt() and 0xFF
        val b3 = header[3].toInt() and 0xFF
        // JPEG
        if (b0 == 0xFF && b1 == 0xD8 && b2 == 0xFF) return true
        // PNG
        if (b0 == 0x89 && b1 == 0x50 && b2 == 0x4E && b3 == 0x47) return true
        // GIF
        if (b0 == 0x47 && b1 == 0x49 && b2 == 0x46) return true
        // BMP
        if (b0 == 0x42 && b1 == 0x4D) return true
        // WEBP: RIFF....WEBP
        if (header.size >= 12 && b0 == 0x52 && b1 == 0x49 && b2 == 0x46 && b3 == 0x46 &&
            header[8].toInt() == 0x57 && header[9].toInt() == 0x45 &&
            header[10].toInt() == 0x42 && header[11].toInt() == 0x50
        ) return true
        return false
    }

    private fun looksLikeText(header: ByteArray?): Boolean {
        if (header == null || header.isEmpty()) return false
        var printable = 0
        for (byte in header) {
            val v = byte.toInt() and 0xFF
            if (v == 0) return false
            if (v >= 0x20 || v == 0x09 || v == 0x0A || v >= 0x80) printable++
        }
        return printable >= header.size * 3 / 4
    }
}
