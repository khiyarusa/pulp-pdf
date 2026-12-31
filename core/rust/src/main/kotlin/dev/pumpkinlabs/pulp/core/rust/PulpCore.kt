package dev.pumpkinlabs.pulp.core.rust

import dev.pumpkinlabs.pulp.core.rust.annotationBounds as ffiAnnotationBounds
import dev.pumpkinlabs.pulp.core.rust.coreVersion as ffiCoreVersion
import dev.pumpkinlabs.pulp.core.rust.decodeAnnotation as ffiDecodeAnnotation
import dev.pumpkinlabs.pulp.core.rust.encodeAnnotation as ffiEncodeAnnotation
import dev.pumpkinlabs.pulp.core.rust.normalizeSearch as ffiNormalizeSearch
import dev.pumpkinlabs.pulp.core.rust.searchContains as ffiSearchContains
import dev.pumpkinlabs.pulp.core.rust.sniffFormat as ffiSniffFormat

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

    fun encodeAnnotation(annotation: AnnotationRecord): ByteArray = ffiEncodeAnnotation(annotation)

    fun decodeAnnotation(bytes: ByteArray): AnnotationRecord = ffiDecodeAnnotation(bytes)

    fun annotationBounds(points: List<StrokePointRecord>, rects: List<PageRectRecord>): PageRectRecord =
        ffiAnnotationBounds(points, rects)

    fun normalize(text: String): String = runCatching { ffiNormalizeSearch(text) }.getOrDefault(text.lowercase())

    fun contains(haystack: String, needle: String): Boolean =
        runCatching { ffiSearchContains(haystack, needle) }.getOrElse { needle.isNotBlank() && haystack.contains(needle, ignoreCase = true) }
}
