package dev.pumpkinlabs.pulp.core.pdf.editor

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import dev.pumpkinlabs.pulp.core.common.export.CompressExportOptions
import dev.pumpkinlabs.pulp.core.common.export.ExportKind
import dev.pumpkinlabs.pulp.core.common.export.RedactionExportOptions
import dev.pumpkinlabs.pulp.core.common.export.RedactionPlan
import dev.pumpkinlabs.pulp.core.common.model.Annotation
import dev.pumpkinlabs.pulp.core.common.pdf.ImagePdfPage
import dev.pumpkinlabs.pulp.core.common.pdf.MinimalPdfWriter
import dev.pumpkinlabs.pulp.core.pdf.engine.PdfEngine
import dev.pumpkinlabs.pulp.core.pdf.engine.PdfSession
import dev.pumpkinlabs.pulp.core.pdf.engine.PdfSource
import dev.pumpkinlabs.pulp.core.pdf.graphics.AnnotationCanvasRenderer
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.io.OutputStream
import kotlin.coroutines.coroutineContext
import kotlin.math.min
import kotlin.math.roundToInt

data class RasterPage(
    val jpegBytes: ByteArray,
    val pixelWidth: Int,
    val pixelHeight: Int,
    val widthPt: Float,
    val heightPt: Float,
)

/**
 * Rasterizing export pipeline. Used for irreversible redaction (rebuilds every page as a new
 * image-only PDF, removing all underlying text/vector data), rasterized compression, image-to-PDF
 * conversion and the base layer of searchable OCR PDFs.
 */
class RasterExportManager(
    private val appContext: Context,
    private val engine: PdfEngine,
) {
    private suspend fun renderRasterPages(
        session: PdfSession,
        annotationsByPage: Map<Int, List<Annotation>>,
        dpi: Int,
        jpegQuality: Int,
        redactions: RedactionPlan? = null,
        maxDimension: Int = 4096,
        onPageRendered: ((Int, Int) -> Unit)? = null,
    ): List<RasterPage> {
        val pages = ArrayList<RasterPage>(session.pageCount)
        val quality = jpegQuality.coerceIn(35, 97)
        // Keep renderer state (image cache) local to one export so concurrent exports cannot
        // recycle each other's cached bitmaps.
        val renderer = AnnotationCanvasRenderer(maxImageCacheBytes = 6 * 1024 * 1024)
        try {
        for (i in 0 until session.pageCount) {
            coroutineContext.ensureActive()
            val size = session.pageSizesPt[i]
            val requested = (dpi / 72f).coerceIn(0.5f, 5f)
            var w = (size.width * requested).roundToInt().coerceAtLeast(1)
            var h = (size.height * requested).roundToInt().coerceAtLeast(1)
            val maxDim = maxOf(w, h)
            if (maxDim > maxDimension) {
                val k = maxDimension.toFloat() / maxDim
                w = (w * k).roundToInt().coerceAtLeast(1)
                h = (h * k).roundToInt().coerceAtLeast(1)
            }
            while (w.toLong() * h.toLong() > 14_000_000L) {
                w = (w * 0.85f).roundToInt().coerceAtLeast(1)
                h = (h * 0.85f).roundToInt().coerceAtLeast(1)
            }
            val bitmap = session.renderPage(i, w, h, Color.WHITE)
                ?: throw PdfEditException("Page ${i + 1} could not be rendered for rasterized export")
            try {
                val canvas = Canvas(bitmap)
                val anns = annotationsByPage[i].orEmpty()
                if (anns.isNotEmpty()) {
                    canvas.save()
                    canvas.scale(bitmap.width / size.width, bitmap.height / size.height)
                    renderer.drawAnnotations(canvas, anns)
                    canvas.restore()
                }
                if (redactions != null) {
                    val regions = redactions.regions[i].orEmpty()
                    if (regions.isNotEmpty()) {
                        val paint = Paint().apply {
                            color = Color.BLACK
                            style = Paint.Style.FILL
                        }
                        for (r in regions) {
                            val n = r.normalized()
                            canvas.drawRect(n.left * bitmap.width, n.top * bitmap.height, n.right * bitmap.width, n.bottom * bitmap.height, paint)
                        }
                    }
                }
                val jpeg = ByteArrayOutputStream()
                if (!bitmap.compress(Bitmap.CompressFormat.JPEG, quality, jpeg)) {
                    throw PdfEditException("Page ${i + 1} could not be encoded as JPEG")
                }
                // Page dimensions in points are the displayed dimensions produced by PDFium.
                pages.add(RasterPage(jpeg.toByteArray(), bitmap.width, bitmap.height, size.width, size.height))
            } finally {
                bitmap.recycle()
            }
            onPageRendered?.invoke(i + 1, session.pageCount)
        }
        return pages
        } finally {
            renderer.clear()
        }
    }

    /**
     * Irreversibly rasterizes the document and burns redaction regions into page pixels. The
     * resulting file contains no original text, vector objects, metadata streams or hidden layers
     * from the source pages.
     */
    suspend fun redact(
        source: PdfSource,
        password: String? = null,
        annotationsByPage: Map<Int, List<Annotation>> = emptyMap(),
        plan: RedactionPlan,
        options: RedactionExportOptions = RedactionExportOptions(),
        to: OutputStream,
        onProgress: ((Int, Int) -> Unit)? = null,
    ): ExportOutcome = withContext(Dispatchers.IO) {
        if (!plan.isNotEmpty) throw PdfEditException("Mark at least one area to redact")
        val session = engine.open(source, password)
        try {
            val pages = renderRasterPages(
                session, annotationsByPage, options.dpi, options.jpegQuality, plan,
                onPageRendered = onProgress,
            )
            val pdf = MinimalPdfWriter.writeImagePdf(
                pages.map { ImagePdfPage(it.jpegBytes, it.pixelWidth, it.pixelHeight, it.widthPt, it.heightPt) },
                title = "Redacted copy",
                creator = "Pulp ${PdfDocumentEditor.PULP_VERSION}",
            )
            to.write(pdf)
            to.flush()
            ExportOutcome(
                kind = ExportKind.FLATTENED_PDF,
                pageCount = pages.size,
                annotatedPages = plan.affectedPages.size,
                warnings = listOf(
                    "Irreversible rasterized redaction: all pages were rebuilt as images. Original text, links, forms and vector objects are not present in the exported copy; annotated/redacted pixels cannot be recovered.",
                ),
                byteCount = pdf.size.toLong(),
            )
        } finally {
            runCatching { session.close() }
        }
    }

    /** Rasterized compression with optional flattened annotations. All pages become JPEG images. */
    suspend fun compress(
        source: PdfSource,
        password: String? = null,
        annotationsByPage: Map<Int, List<Annotation>> = emptyMap(),
        options: CompressExportOptions = CompressExportOptions(),
        to: OutputStream,
        onProgress: ((Int, Int) -> Unit)? = null,
    ): ExportOutcome = withContext(Dispatchers.IO) {
        val session = engine.open(source, password)
        try {
            val pages = renderRasterPages(
                session, if (options.flattenAnnotations) annotationsByPage else emptyMap(),
                options.dpi, options.jpegQuality, onPageRendered = onProgress,
            )
            val pdf = MinimalPdfWriter.writeImagePdf(
                pages.map { ImagePdfPage(it.jpegBytes, it.pixelWidth, it.pixelHeight, it.widthPt, it.heightPt) },
                title = "Compressed copy",
                creator = "Pulp ${PdfDocumentEditor.PULP_VERSION}",
            )
            to.write(pdf)
            to.flush()
            ExportOutcome(
                kind = ExportKind.FLATTENED_PDF,
                pageCount = pages.size,
                warnings = listOf("Rasterized compression: text selection, links and forms are not preserved in this copy."),
                byteCount = pdf.size.toLong(),
            )
        } finally {
            runCatching { session.close() }
        }
    }

    suspend fun buildRasterPagesForSearch(
        source: PdfSource,
        password: String? = null,
        annotationsByPage: Map<Int, List<Annotation>> = emptyMap(),
        dpi: Int = 200,
        onProgress: ((Int, Int) -> Unit)? = null,
    ): List<RasterPage> = withContext(Dispatchers.IO) {
        val session = engine.open(source, password)
        try {
            renderRasterPages(session, annotationsByPage, dpi, 88, onPageRendered = onProgress)
        } finally {
            runCatching { session.close() }
        }
    }

    /** Converts image files (content:// or local paths) into a valid PDF, one page per image. */
    suspend fun imagesToPdf(
        imageLocations: List<String>,
        to: OutputStream,
        jpegQuality: Int = 90,
    ): ExportOutcome = withContext(Dispatchers.IO) {
        if (imageLocations.isEmpty()) throw PdfEditException("Select at least one image")
        if (imageLocations.size > 2_000) throw PdfEditException("Too many images (limit 2000)")
        val pages = ArrayList<ImagePdfPage>(imageLocations.size)
        for (location in imageLocations) {
            coroutineContext.ensureActive()
            val source = PdfBoxRuntime.sourceFor(location)
            val bytes = when (source) {
                is PdfSource.ContentUri -> appContext.contentResolver.openInputStream(android.net.Uri.parse(source.uri))?.use { it.readBytesLimited(64 * 1024 * 1024) }
                is PdfSource.LocalFile -> if (source.file.exists()) source.file.readBytes().takeIf { it.size <= 64 * 1024 * 1024 } else null
                is PdfSource.Bytes -> source.bytes
            } ?: throw PdfEditException("An image could not be read")
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
            if (bounds.outWidth <= 0 || bounds.outHeight <= 0) throw PdfEditException("An unsupported image format was selected")
            var sample = 1
            while (bounds.outWidth / sample > 4096 || bounds.outHeight / sample > 4096) sample *= 2
            val bitmap = BitmapFactory.decodeByteArray(bytes, 0, bytes.size, BitmapFactory.Options().apply { inSampleSize = sample })
                ?: throw PdfEditException("An image could not be decoded")
            try {
                // Flatten alpha onto white for JPEG.
                val flattened = if (bitmap.hasAlpha()) {
                    Bitmap.createBitmap(bitmap.width, bitmap.height, Bitmap.Config.ARGB_8888).also { out ->
                        val c = Canvas(out)
                        c.drawColor(Color.WHITE)
                        c.drawBitmap(bitmap, 0f, 0f, null)
                    }
                } else bitmap
                try {
                    val jpegOut = ByteArrayOutputStream()
                    if (!flattened.compress(Bitmap.CompressFormat.JPEG, jpegQuality.coerceIn(50, 98), jpegOut)) {
                        throw PdfEditException("An image could not be encoded")
                    }
                    val landscape = flattened.width > flattened.height
                    val shortSide = 595.28f
                    val pageW = if (landscape) 841.89f else shortSide
                    val pageH = if (landscape) shortSide else 841.89f
                    val ratio = flattened.height.toFloat() / flattened.width
                    val fitW: Float
                    val fitH: Float
                    if (pageW / pageH <= flattened.width.toFloat() / flattened.height) {
                        fitW = pageW
                        fitH = pageW * ratio
                    } else {
                        fitH = pageH
                        fitW = pageH / ratio
                    }
                    pages.add(ImagePdfPage(jpegOut.toByteArray(), flattened.width, flattened.height, fitW, fitH))
                } finally {
                    if (flattened !== bitmap) flattened.recycle()
                }
            } finally {
                bitmap.recycle()
            }
        }
        val pdf = MinimalPdfWriter.writeImagePdf(pages, title = "Images", creator = "Pulp ${PdfDocumentEditor.PULP_VERSION}")
        to.write(pdf)
        to.flush()
        ExportOutcome(ExportKind.FLATTENED_PDF, pages.size, byteCount = pdf.size.toLong())
    }

    private fun java.io.InputStream.readBytesLimited(limit: Int): ByteArray {
        val out = ByteArrayOutputStream()
        val buf = ByteArray(64 * 1024)
        var total = 0
        while (true) {
            val n = read(buf)
            if (n < 0) break
            total += n
            if (total > limit) throw IOException("Image exceeds size limit")
            out.write(buf, 0, n)
        }
        return out.toByteArray()
    }
}
