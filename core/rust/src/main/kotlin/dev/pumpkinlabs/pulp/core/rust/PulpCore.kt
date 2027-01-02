package dev.pumpkinlabs.pulp.core.rust

import dev.pumpkinlabs.pulp.core.rust.annotationBounds as ffiAnnotationBounds
import dev.pumpkinlabs.pulp.core.rust.annotationHitTest as ffiAnnotationHitTest
import dev.pumpkinlabs.pulp.core.rust.coreVersion as ffiCoreVersion
import dev.pumpkinlabs.pulp.core.rust.decodeAnnotation as ffiDecodeAnnotation
import dev.pumpkinlabs.pulp.core.rust.detectCodeLanguage as ffiDetectCodeLanguage
import dev.pumpkinlabs.pulp.core.rust.encodeAnnotation as ffiEncodeAnnotation
import dev.pumpkinlabs.pulp.core.rust.eraseAnnotation as ffiEraseAnnotation
import dev.pumpkinlabs.pulp.core.rust.extractArchiveEntry as ffiExtractArchiveEntry
import dev.pumpkinlabs.pulp.core.rust.extractOffice as ffiExtractOffice
import dev.pumpkinlabs.pulp.core.rust.extractReflow as ffiExtractReflow
import dev.pumpkinlabs.pulp.core.rust.extractSheet as ffiExtractSheet
import dev.pumpkinlabs.pulp.core.rust.extractSlides as ffiExtractSlides
import dev.pumpkinlabs.pulp.core.rust.highlightCode as ffiHighlightCode
import dev.pumpkinlabs.pulp.core.rust.indexDocCount as ffiIndexDocCount
import dev.pumpkinlabs.pulp.core.rust.indexRemove as ffiIndexRemove
import dev.pumpkinlabs.pulp.core.rust.indexSearch as ffiIndexSearch
import dev.pumpkinlabs.pulp.core.rust.indexUpsert as ffiIndexUpsert
import dev.pumpkinlabs.pulp.core.rust.jsonOutline as ffiJsonOutline
import dev.pumpkinlabs.pulp.core.rust.listArchive as ffiListArchive
import dev.pumpkinlabs.pulp.core.rust.normalizeSearch as ffiNormalizeSearch
import dev.pumpkinlabs.pulp.core.rust.parseSubtitle as ffiParseSubtitle
import dev.pumpkinlabs.pulp.core.rust.searchContains as ffiSearchContains
import dev.pumpkinlabs.pulp.core.rust.simplifyStroke as ffiSimplifyStroke
import dev.pumpkinlabs.pulp.core.rust.sniffFormat as ffiSniffFormat
import dev.pumpkinlabs.pulp.core.rust.translateAnnotation as ffiTranslateAnnotation

/**
 * Thin Kotlin facade over the UniFFI-generated bindings of the Rust core (`libpulp_core.so`).
 *
 * Every call crosses into Rust; failures at the FFI boundary (missing native library, unexpected
 * runtime error) are contained here so the UI can always degrade gracefully.
 */
object PulpCore {
    fun version(): String = runCatching { ffiCoreVersion() }.getOrDefault("unavailable")

    fun sniff(header: ByteArray, name: String, mime: String? = null): FormatInfo =
        runCatching { ffiSniffFormat(header, name, mime) }.getOrElse {
            FormatInfo(
                id = "unknown",
                label = "Unknown file",
                extension = "",
                category = FormatCategory.UNKNOWN,
                modes = emptyList(),
                availableNow = false,
                rejection = "unknown",
                reason = "Pulp doesn't recognise this file type.",
                suggestion = "Convert it to PDF first.",
            )
        }

    /**
     * Extracts a reflowable document (EPUB, FB2, MOBI, HTML, RTF, Markdown, plain text) into
     * chapters and blocks in Rust. Failures are returned as a failed [Result] so the reader can
     * show a friendly error instead of crashing.
     */
    fun extractReflow(bytes: ByteArray, formatId: String, fileName: String): Result<ReflowDocument> =
        runCatching { ffiExtractReflow(bytes, formatId, fileName) }

    /** Extracts a DOCX or ODT document (paragraphs, headings, lists, images, tables) in Rust. */
    fun extractOffice(bytes: ByteArray, formatId: String, fileName: String): Result<ReflowDocument> =
        runCatching { ffiExtractOffice(bytes, formatId, fileName) }

    /** Extracts an XLSX, ODS, CSV or TSV workbook into sheets of cell text in Rust. */
    fun extractSheet(bytes: ByteArray, formatId: String, fileName: String): Result<SheetDocument> =
        runCatching { ffiExtractSheet(bytes, formatId, fileName) }

    /** Extracts a PPTX or ODP presentation into slides of titled blocks in Rust. */
    fun extractSlides(bytes: ByteArray, formatId: String, fileName: String): Result<SlideDeck> =
        runCatching { ffiExtractSlides(bytes, formatId, fileName) }

    /**
     * Lists the entries of an archive (ZIP/CBZ, 7z/CB7, RAR/CBR, TAR/CBT, GZIP) in Rust without
     * extracting data. The listing is bounded and rejects unsafe paths and compression bombs.
     */
    fun listArchive(bytes: ByteArray, format: String): Result<ArchiveListingRecord> =
        runCatching { ffiListArchive(bytes, format) }

    /** Extracts one archive entry (by the index from [listArchive]) into memory. */
    fun extractArchiveEntry(bytes: ByteArray, format: String, index: Int): Result<ByteArray> =
        runCatching { ffiExtractArchiveEntry(bytes, format, index.toUInt()) }

    /** Parses an SRT or WebVTT subtitle payload into timed cues in Rust. */
    fun parseSubtitle(bytes: ByteArray, format: String): Result<SubtitleTrackRecord> =
        runCatching { ffiParseSubtitle(bytes, format) }

    /** Picks a highlighting language id from a file name/extension and optional MIME type. */
    fun detectCodeLanguage(name: String, mime: String?): String =
        runCatching { ffiDetectCodeLanguage(name, mime) }.getOrDefault("text")

    /** Highlights text line by line for the given language id. */
    fun highlightCode(text: String, language: String): List<CodeLineRecord> =
        runCatching { ffiHighlightCode(text, language) }.getOrDefault(emptyList())

    /** Flattens a JSON document into parent-linked outline nodes for the tree view. */
    fun jsonOutline(text: String): Result<List<JsonOutlineNodeRecord>> =
        runCatching { ffiJsonOutline(text) }

    /** Inserts or replaces one document in the serialised full-text index. */
    fun indexUpsert(index: ByteArray, docId: String, title: String, pages: List<String>): ByteArray? =
        runCatching { ffiIndexUpsert(index, docId, title, pages) }.getOrNull()

    /** Removes one document from the serialised full-text index. */
    fun indexRemove(index: ByteArray, docId: String): ByteArray? =
        runCatching { ffiIndexRemove(index, docId) }.getOrNull()

    /** Searches the serialised full-text index for [query] with Persian-aware normalisation. */
    fun indexSearch(index: ByteArray, query: String, limit: Int = 60): List<SearchHitRecord> =
        runCatching { ffiIndexSearch(index, query, limit.toUInt()) }.getOrDefault(emptyList())

    /** Number of documents stored in the serialised full-text index. */
    fun indexDocCount(index: ByteArray): Int =
        runCatching { ffiIndexDocCount(index).toInt() }.getOrDefault(0)

    fun encodeAnnotation(annotation: AnnotationRecord): ByteArray = ffiEncodeAnnotation(annotation)

    fun decodeAnnotation(bytes: ByteArray): AnnotationRecord = ffiDecodeAnnotation(bytes)

    fun annotationBounds(points: List<StrokePointRecord>, rects: List<PageRectRecord>): PageRectRecord =
        ffiAnnotationBounds(points, rects)

    /** Hit-tests an annotation in page points; tolerant of FFI failure (never selects by mistake). */
    fun hitTest(annotation: AnnotationRecord, x: Float, y: Float, tolerancePt: Float): Boolean =
        runCatching { ffiAnnotationHitTest(annotation, x, y, tolerancePt) }.getOrDefault(false)

    /** Returns a copy of the annotation shifted by (dx, dy) page points. */
    fun translate(annotation: AnnotationRecord, dx: Float, dy: Float): AnnotationRecord =
        ffiTranslateAnnotation(annotation, dx, dy)

    /** Erases the annotation under (x, y) within `radiusPt`, returning the remaining pieces. */
    fun erase(annotation: AnnotationRecord, x: Float, y: Float, radiusPt: Float): List<AnnotationRecord> =
        runCatching { ffiEraseAnnotation(annotation, x, y, radiusPt) }.getOrDefault(listOf(annotation))

    /** Ramer–Douglas–Peucker simplification of a stroke in page points. */
    fun simplify(points: List<StrokePointRecord>, epsilonPt: Float): List<StrokePointRecord> =
        runCatching { ffiSimplifyStroke(points, epsilonPt) }.getOrDefault(points)

    fun normalize(text: String): String = runCatching { ffiNormalizeSearch(text) }.getOrDefault(text.lowercase())

    fun contains(haystack: String, needle: String): Boolean =
        runCatching { ffiSearchContains(haystack, needle) }.getOrElse { needle.isNotBlank() && haystack.contains(needle, ignoreCase = true) }
}
