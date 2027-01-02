package dev.pumpkinlabs.pulp.core.data

/** Which reader screen opens a library document. */
enum class DocumentKind { PDF, REFLOW, SHEET, SLIDES, IMAGE, COMIC, ARCHIVE, MEDIA, SUBTITLE, CODE }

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

    /** Image formats the image viewer decodes right now. */
    val imageIds: Set<String> = setOf("jpg", "png", "webp", "gif", "bmp", "heic", "avif")

    /** Comic archives read page by page. */
    val comicIds: Set<String> = setOf("cbz", "cbr", "cb7", "cbt")

    /** Archives browsed in the archive browser. */
    val archiveIds: Set<String> = setOf("zip", "rar", "7z", "tar", "tgz", "targz", "gzip")

    /** Audio and video formats the media player opens right now. */
    val audioIds: Set<String> = setOf("mp3", "m4a", "ogg", "opus", "wav", "flac", "amr")
    val videoIds: Set<String> = setOf("mp4", "mkv", "webm", "3gp", "mov")
    val mediaIds: Set<String> = audioIds + videoIds

    /** Subtitle formats the cue viewer parses right now. */
    val subtitleIds: Set<String> = setOf("srt", "vtt")

    /** Text and code formats the syntax-highlighted viewer opens right now. */
    val codeIds: Set<String> = setOf("code", "json", "xml", "yaml", "toml", "config", "log")

    /** True when the Rust archive reader can list and extract this format id. */
    fun isArchiveFormat(id: String): Boolean = id in archiveIds || id in comicIds

    /** True when an archive entry name looks like an image page (comics and galleries). */
    fun isImageName(name: String): Boolean = when (name.substringAfterLast('.', "").lowercase()) {
        "jpg", "jpeg", "png", "webp", "gif", "bmp", "heic", "heif", "avif" -> true
        else -> false
    }

    fun isPdf(mimeType: String?): Boolean = kindFor(mimeType) == DocumentKind.PDF

    fun isReflow(mimeType: String?): Boolean = kindFor(mimeType) == DocumentKind.REFLOW

    fun kindFor(mimeType: String?): DocumentKind {
        val id = formatIdFor(mimeType)
        return when {
            id == "pdf" -> DocumentKind.PDF
            id in imageIds -> DocumentKind.IMAGE
            id in comicIds -> DocumentKind.COMIC
            id in archiveIds -> DocumentKind.ARCHIVE
            id in mediaIds -> DocumentKind.MEDIA
            id in subtitleIds -> DocumentKind.SUBTITLE
            id in codeIds -> DocumentKind.CODE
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
        "jpg" -> "image/jpeg"
        "png" -> "image/png"
        "webp" -> "image/webp"
        "gif" -> "image/gif"
        "bmp" -> "image/bmp"
        "heic" -> "image/heic"
        "avif" -> "image/avif"
        "cbz" -> "application/vnd.comicbook+zip"
        "cbr" -> "application/vnd.comicbook-rar"
        "cb7" -> "application/x-cb7"
        "cbt" -> "application/x-cbt"
        "zip" -> "application/zip"
        "rar" -> "application/vnd.rar"
        "7z" -> "application/x-7z-compressed"
        "tar" -> "application/x-tar"
        "tgz", "targz" -> "application/x-compressed-tar"
        "gzip" -> "application/gzip"
        "mp3" -> "audio/mpeg"
        "m4a" -> "audio/mp4"
        "ogg" -> "audio/ogg"
        "opus" -> "audio/opus"
        "wav" -> "audio/wav"
        "flac" -> "audio/flac"
        "amr" -> "audio/amr"
        "mp4" -> "video/mp4"
        "mkv" -> "video/x-matroska"
        "webm" -> "video/webm"
        "3gp" -> "video/3gpp"
        "mov" -> "video/quicktime"
        "srt" -> "application/x-subrip"
        "vtt" -> "text/vtt"
        "json" -> "application/json"
        "xml" -> "application/xml"
        "yaml" -> "application/yaml"
        "toml" -> "application/toml"
        "config" -> "application/x-config"
        "log" -> "text/x-log"
        "code" -> "text/x-code"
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
        "image/jpeg", "image/jpg" -> "jpg"
        "image/png" -> "png"
        "image/webp" -> "webp"
        "image/gif" -> "gif"
        "image/bmp", "image/x-ms-bmp" -> "bmp"
        "image/heic", "image/heif" -> "heic"
        "image/avif" -> "avif"
        "application/vnd.comicbook+zip", "application/x-cbz" -> "cbz"
        "application/vnd.comicbook-rar", "application/x-cbr" -> "cbr"
        "application/x-cb7" -> "cb7"
        "application/x-cbt" -> "cbt"
        "application/zip", "application/x-zip-compressed" -> "zip"
        "application/vnd.rar", "application/x-rar-compressed" -> "rar"
        "application/x-7z-compressed" -> "7z"
        "application/x-tar" -> "tar"
        "application/x-compressed-tar" -> "targz"
        "application/gzip", "application/x-gzip" -> "gzip"
        "audio/mpeg" -> "mp3"
        "audio/mp4", "audio/x-m4a" -> "m4a"
        "audio/ogg", "application/ogg" -> "ogg"
        "audio/opus" -> "opus"
        "audio/wav", "audio/x-wav" -> "wav"
        "audio/flac", "audio/x-flac" -> "flac"
        "audio/amr" -> "amr"
        "video/mp4" -> "mp4"
        "video/x-matroska" -> "mkv"
        "video/webm" -> "webm"
        "video/3gpp" -> "3gp"
        "video/quicktime" -> "mov"
        "application/x-subrip", "text/srt" -> "srt"
        "text/vtt" -> "vtt"
        "application/json", "text/json" -> "json"
        "application/xml", "text/xml" -> "xml"
        "application/yaml", "text/yaml", "application/x-yaml" -> "yaml"
        "application/toml" -> "toml"
        "application/x-config" -> "config"
        "text/x-log" -> "log"
        "text/x-code" -> "code"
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
        "jpg" -> "jpg"
        "png" -> "png"
        "webp" -> "webp"
        "gif" -> "gif"
        "bmp" -> "bmp"
        "heic" -> "heic"
        "avif" -> "avif"
        "cbz" -> "cbz"
        "cbr" -> "cbr"
        "cb7" -> "cb7"
        "cbt" -> "cbt"
        "zip" -> "zip"
        "rar" -> "rar"
        "7z" -> "7z"
        "tar" -> "tar"
        "tgz", "targz" -> "tgz"
        "gzip" -> "gz"
        "mp3" -> "mp3"
        "m4a" -> "m4a"
        "ogg" -> "ogg"
        "opus" -> "opus"
        "wav" -> "wav"
        "flac" -> "flac"
        "amr" -> "amr"
        "mp4" -> "mp4"
        "mkv" -> "mkv"
        "webm" -> "webm"
        "3gp" -> "3gp"
        "mov" -> "mov"
        "srt" -> "srt"
        "vtt" -> "vtt"
        "json" -> "json"
        "xml" -> "xml"
        "yaml" -> "yaml"
        "toml" -> "toml"
        "config" -> fallback.ifBlank { "conf" }
        "log" -> "log"
        "code" -> fallback.ifBlank { "txt" }
        else -> fallback.ifBlank { "bin" }
    }

    /** Image formats the library cover loader can decode directly. */
    fun coverExtensionFor(mime: String?): String? = when (mime?.lowercase()?.substringBefore(';')?.trim()) {
        "image/png" -> "png"
        "image/jpeg", "image/jpg" -> "jpg"
        "image/webp" -> "webp"
        "image/gif" -> "gif"
        "image/bmp" -> "bmp"
        else -> null
    }
}
