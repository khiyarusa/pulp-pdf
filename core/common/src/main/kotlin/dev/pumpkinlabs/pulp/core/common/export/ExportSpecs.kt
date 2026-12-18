package dev.pumpkinlabs.pulp.core.common.export

import kotlinx.serialization.Serializable
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone

@Serializable
enum class ExportKind {
    /** Original pages with all annotations rendered and flattened into the page content. */
    FLATTENED_PDF,

    /** PDF annotation objects for the annotation types that can be mapped reliably. */
    NATIVE_ANNOTATIONS_PDF,

    /** Pulp project package: editable annotations and study data, with optional source PDFs. */
    PULP_PROJECT,

    /** Plain text extracted from embedded text or OCR. */
    TEXT,

    /** Images extracted from the PDF, packaged as a ZIP. */
    IMAGES_ZIP,

    /** Rasterized copy with an invisible OCR text layer. */
    SEARCHABLE_PDF,
}

@Serializable
data class NormalizedRect(
    val left: Float,
    val top: Float,
    val right: Float,
    val bottom: Float,
) {
    init {
        require(left in 0f..1f && top in 0f..1f && right in 0f..1f && bottom in 0f..1f) { "Normalized coordinates must be within 0..1" }
    }

    val width: Float get() = right - left
    val height: Float get() = bottom - top
    fun normalized(): NormalizedRect {
        val l = minOf(left, right).coerceIn(0f, 1f)
        val r = maxOf(left, right).coerceIn(0f, 1f)
        val t = minOf(top, bottom).coerceIn(0f, 1f)
        val b = maxOf(top, bottom).coerceIn(0f, 1f)
        return if (r > l && b > t) NormalizedRect(l, t, r, b) else NormalizedRect(0f, 0f, 1f, 1f)
    }
}

/**
 * One page in an edited output document. All edits are expressed as a plan and never mutate
 * the source PDF. [rotationDelta] is clockwise quarter turns added to the source page rotation.
 */
@Serializable
sealed interface PageSource {
    val rotationDelta: Int
    val crop: NormalizedRect?
}

@Serializable
data class OriginalPage(
    val sourcePage: Int,
    override val rotationDelta: Int = 0,
    override val crop: NormalizedRect? = null,
) : PageSource

@Serializable
data class ExternalPdfPage(
    val documentId: String,
    val uri: String,
    val pageIndex: Int,
    override val rotationDelta: Int = 0,
    override val crop: NormalizedRect? = null,
) : PageSource

@Serializable
data class ImagePageSource(
    val uri: String,
    val displayName: String = "Image",
    override val rotationDelta: Int = 0,
    override val crop: NormalizedRect? = null,
) : PageSource

@Serializable
data class BlankPageSource(
    val widthPt: Float = 595f,
    val heightPt: Float = 842f,
    val backgroundArgb: Long = 0xFFFFFFFF,
    override val rotationDelta: Int = 0,
    override val crop: NormalizedRect? = null,
) : PageSource

@Serializable
data class PagePlan(
    val baseUri: String,
    val pages: List<PageSource>,
    val baseDocumentId: String = "",
) {
    val pageCount: Int get() = pages.size
}

/** Immutable page-plan operations used by the Studio and covered by unit tests. */
object PagePlanEditor {
    fun move(plan: PagePlan, from: Int, to: Int): PagePlan {
        if (from !in plan.pages.indices) return plan
        val target = to.coerceIn(0, plan.pages.lastIndex)
        if (from == target) return plan
        val list = plan.pages.toMutableList()
        val item = list.removeAt(from)
        list.add(target, item)
        return plan.copy(pages = list)
    }

    fun remove(plan: PagePlan, indices: Set<Int>): PagePlan {
        if (indices.isEmpty()) return plan
        val remaining = plan.pages.filterIndexed { index, _ -> index !in indices }
        if (remaining.isEmpty()) return plan
        return plan.copy(pages = remaining)
    }

    /** Duplicates selected pages immediately after each selected page. */
    fun duplicate(plan: PagePlan, indices: Set<Int>): PagePlan {
        if (indices.isEmpty()) return plan
        val result = ArrayList<PageSource>(plan.pages.size + indices.size)
        plan.pages.forEachIndexed { index, page ->
            result.add(page)
            if (index in indices) result.add(page)
        }
        return plan.copy(pages = result)
    }

    fun rotate(plan: PagePlan, indices: Set<Int>, quarterTurnsClockwise: Int): PagePlan {
        if (indices.isEmpty() || quarterTurnsClockwise == 0) return plan
        return plan.copy(pages = plan.pages.mapIndexed { index, page ->
            if (index in indices) rotateSource(page, quarterTurnsClockwise) else page
        })
    }

    fun rotateSource(page: PageSource, quarterTurnsClockwise: Int): PageSource {
        val next = ((page.rotationDelta + quarterTurnsClockwise) % 4 + 4) % 4
        return when (page) {
            is OriginalPage -> page.copy(rotationDelta = next)
            is ExternalPdfPage -> page.copy(rotationDelta = next)
            is ImagePageSource -> page.copy(rotationDelta = next)
            is BlankPageSource -> page.copy(rotationDelta = next)
        }
    }

    fun insert(plan: PagePlan, at: Int, pages: List<PageSource>): PagePlan {
        if (pages.isEmpty()) return plan
        val index = at.coerceIn(0, plan.pages.size)
        val list = plan.pages.toMutableList()
        list.addAll(index, pages)
        return plan.copy(pages = list)
    }

    fun replace(plan: PagePlan, index: Int, pages: List<PageSource>): PagePlan {
        if (index !in plan.pages.indices || pages.isEmpty()) return plan
        val list = plan.pages.toMutableList()
        list.removeAt(index)
        list.addAll(index, pages)
        return plan.copy(pages = list)
    }

    fun setCrop(plan: PagePlan, index: Int, crop: NormalizedRect?): PagePlan {
        if (index !in plan.pages.indices) return plan
        return plan.copy(pages = plan.pages.mapIndexed { i, page ->
            if (i != index) page else when (page) {
                is OriginalPage -> page.copy(crop = crop)
                is ExternalPdfPage -> page.copy(crop = crop)
                is ImagePageSource -> page.copy(crop = crop)
                is BlankPageSource -> page.copy(crop = crop)
            }
        })
    }

    fun extract(plan: PagePlan, indices: Set<Int>): PagePlan =
        plan.copy(pages = plan.pages.filterIndexed { index, _ -> index in indices }).let {
            if (it.pages.isEmpty()) plan.copy(pages = plan.pages.take(1)) else it
        }

    fun describe(page: PageSource): String = when (page) {
        is OriginalPage -> "Page ${page.sourcePage + 1}" + rotationSuffix(page.rotationDelta)
        is ExternalPdfPage -> "PDF page ${page.pageIndex + 1}" + rotationSuffix(page.rotationDelta)
        is ImagePageSource -> page.displayName + rotationSuffix(page.rotationDelta)
        is BlankPageSource -> "Blank page" + rotationSuffix(page.rotationDelta)
    }

    private fun rotationSuffix(delta: Int): String = if (delta % 4 == 0) "" else " · ↻ ${(delta % 4) * 90}°"
}

@Serializable
enum class OverlayAnchor {
    HEADER_LEFT,
    HEADER_CENTER,
    HEADER_RIGHT,
    FOOTER_LEFT,
    FOOTER_CENTER,
    FOOTER_RIGHT,
    WATERMARK_CENTER,
    CUSTOM,
}

@Serializable
data class TextOverlaySpec(
    val anchor: OverlayAnchor,
    val text: String,
    val fontSizePt: Float = 11f,
    val colorArgb: Long = 0xFF1F2328,
    val opacity: Float = 1f,
    val marginPt: Float = 28f,
    val xNorm: Float = 0.5f,
    val yNorm: Float = 0.5f,
    val rotationDeg: Float = 0f,
    val bold: Boolean = false,
    val pageStart: Int? = null,
    val pageEnd: Int? = null,
)

@Serializable
data class PdfMetadataEdit(
    val title: String,
    val author: String,
    val subject: String,
    val keywords: String,
)

@Serializable
data class FlattenExportOptions(
    /** Pixel density multiplier for flattened annotation overlays. 2.0 = 144 DPI. */
    val overlayScale: Float = 2f,
    /** Optional 0-based page range to export. Null exports the whole document. */
    val pageStart: Int? = null,
    val pageEnd: Int? = null,
    val includeAnnotations: Boolean = true,
)

@Serializable
data class CompressExportOptions(
    val dpi: Int = 150,
    val jpegQuality: Int = 72,
    val flattenAnnotations: Boolean = true,
)

@Serializable
data class RedactionExportOptions(
    val dpi: Int = 200,
    val jpegQuality: Int = 88,
)

@Serializable
data class RedactionPlan(
    /** 0-based page index -> normalized rectangles to burn into the rasterized page. */
    val regions: Map<Int, List<NormalizedRect>>,
) {
    val isNotEmpty: Boolean get() = regions.values.any { it.isNotEmpty() }
    val affectedPages: Set<Int> get() = regions.filterValues { it.isNotEmpty() }.keys
}

@Serializable
data class SignatureWarning(
    val hasSignatures: Boolean,
    val message: String = "This document contains existing digital signature fields. Editing or exporting a modified copy does not preserve their cryptographic validity.",
)

object OverlayTextFormatter {
    fun expand(
        template: String,
        pageNumber1Based: Int,
        totalPages: Int,
        title: String = "",
        dateIso: String = defaultDateIso(),
    ): String = template
        .replace("{page}", pageNumber1Based.toString())
        .replace("{pages}", totalPages.toString())
        .replace("{title}", title)
        .replace("{date}", dateIso)

    private fun defaultDateIso(): String {
        val format = SimpleDateFormat("yyyy-MM-dd", Locale.US)
        format.timeZone = TimeZone.getTimeZone("UTC")
        return format.format(Date())
    }

    fun shouldDrawOnPage(spec: TextOverlaySpec, pageIndex0: Int): Boolean {
        val p = pageIndex0 + 1
        val start = spec.pageStart ?: 1
        val end = spec.pageEnd ?: Int.MAX_VALUE
        return p in start..end
    }
}
