package dev.pumpkinlabs.pulp.core.pdf.editor

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.pdf.PdfDocument
import android.text.Layout
import android.text.StaticLayout
import android.text.TextDirectionHeuristics
import android.text.TextPaint
import dev.pumpkinlabs.pulp.core.common.pdf.ImagePdfPage
import dev.pumpkinlabs.pulp.core.common.pdf.MinimalPdfWriter
import dev.pumpkinlabs.pulp.core.common.reader.DocxExtractor
import dev.pumpkinlabs.pulp.core.common.reader.EpubExtractor
import dev.pumpkinlabs.pulp.core.common.reader.TextBlock
import dev.pumpkinlabs.pulp.core.common.reader.TextBlockKind
import dev.pumpkinlabs.pulp.core.common.reader.TextDocumentBlocks
import java.io.BufferedInputStream
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.util.Locale
import java.util.zip.ZipInputStream
import kotlin.math.roundToInt

/**
 * Converts non-PDF study documents into clean, managed PDF copies using only Android platform APIs
 * (PdfDocument + StaticLayout for shaped/RTL text, MinimalPdfWriter for images and CBZ comics).
 * Original files are never modified; callers write the result atomically into private storage.
 */
class DocumentImportConverter {

    fun readText(input: InputStream, maxBytes: Int = MAX_TEXT_BYTES): String {
        val bytes = readLimited(input, maxBytes)
        val offset = if (bytes.size >= 3 && bytes[0] == 0xEF.toByte() && bytes[1] == 0xBB.toByte() && bytes[2] == 0xBF.toByte()) 3 else 0
        return String(bytes, offset, bytes.size - offset, Charsets.UTF_8)
            .replace("\u0000", "")
            .replace("\r\n", "\n")
            .replace('\r', '\n')
            .trim()
    }

    fun writeTextPdf(text: String, markdown: Boolean, out: OutputStream) {
        val blocks = if (markdown) TextDocumentBlocks.fromMarkdown(text) else TextDocumentBlocks.fromPlainText(text)
        writeBlocksPdf(blocks, out)
    }

    fun writeHtmlPdf(html: String, out: OutputStream) {
        writeBlocksPdf(TextDocumentBlocks.fromHtml(html), out)
    }

    fun writeEpubPdf(input: InputStream, out: OutputStream) {
        val content = EpubExtractor.extract(input)
        writeBlocksPdf(content.blocks, out)
    }

    fun writeDocxPdf(input: InputStream, out: OutputStream) {
        writeBlocksPdf(DocxExtractor.extract(input), out)
    }

    private fun writeBlocksPdf(rawBlocks: List<TextBlock>, out: OutputStream) {
        val blocks = rawBlocks.ifEmpty { listOf(TextBlock(TextBlockKind.BODY, " ")) }
        val document = PdfDocument()
        var pageNumber = 1
        var page: PdfDocument.Page? = null
        var canvas: Canvas? = null
        var y = 0f

        fun finishCurrentPage() {
            val current = page ?: return
            runCatching { document.finishPage(current) }
            page = null
            canvas = null
        }

        fun startPage() {
            finishCurrentPage()
            val info = PdfDocument.PageInfo.Builder(PAGE_WIDTH.toInt(), PAGE_HEIGHT.toInt(), pageNumber++).create()
            val newPage = document.startPage(info)
            page = newPage
            canvas = newPage.canvas
            canvas?.drawColor(Color.WHITE)
            y = MARGIN_TOP
        }

        try {
            startPage()
            for (block in blocks) {
                if (pageNumber > MAX_TEXT_PAGES) break
                val style = styleFor(block.kind)
                val paint = TextPaint(PaintFlags.ANTI_ALIAS).apply {
                    isAntiAlias = true
                    color = style.color
                    textSize = style.textSize
                    typeface = style.typeface
                }
                val bulletPrefix = if (block.kind == TextBlockKind.BULLET) "•  " else ""
                val content = bulletPrefix + block.text
                if (content.isBlank()) continue
                val indent = style.indent
                val width = PAGE_WIDTH - MARGIN_LEFT - MARGIN_RIGHT - indent * 2f
                val rtl = TextDocumentBlocks.isRtlDominant(content)
                val builder = StaticLayout.Builder
                    .obtain(content, 0, content.length, paint, width.roundToInt().coerceAtLeast(1))
                    .setAlignment(Layout.Alignment.ALIGN_NORMAL)
                    .setIncludePad(false)
                    .setLineSpacing(2f, 1f)
                    .setTextDirection(if (rtl) TextDirectionHeuristics.FIRSTSTRONG_RTL else TextDirectionHeuristics.FIRSTSTRONG_LTR)
                val layout = builder.build()
                val left = MARGIN_LEFT + indent
                var lineStart = 0
                while (lineStart < layout.lineCount) {
                    val available = PAGE_HEIGHT - MARGIN_BOTTOM - y
                    if (available < paint.textSize * 1.25f) {
                        startPage()
                        continue
                    }
                    val blockTop = layout.getLineTop(lineStart)
                    var endLine = lineStart
                    while (endLine < layout.lineCount && layout.getLineBottom(endLine) - blockTop <= available) endLine++
                    if (endLine == lineStart) endLine = lineStart + 1
                    val blockBottom = layout.getLineBottom(endLine - 1)
                    val activeCanvas = canvas ?: break
                    activeCanvas.save()
                    activeCanvas.translate(left, y - blockTop)
                    activeCanvas.clipRect(0f, blockTop.toFloat(), width, blockBottom.toFloat())
                    layout.draw(activeCanvas)
                    activeCanvas.restore()
                    y += (blockBottom - blockTop) + style.lineGap
                    lineStart = endLine
                    if (lineStart < layout.lineCount) startPage()
                }
                y += style.spaceAfter
                val maxY = PAGE_HEIGHT - MARGIN_BOTTOM
                if (y > maxY) startPage()
            }
            finishCurrentPage()
            document.writeTo(out)
            out.flush()
        } finally {
            finishCurrentPage()
            runCatching { document.close() }
        }
    }

    fun writeSingleImagePdf(input: InputStream, out: OutputStream) {
        val bytes = readLimited(input, MAX_IMAGE_BYTES)
        val page = decodeToJpegPage(bytes) ?: throw IllegalArgumentException("The selected image could not be read or is unsupported")
        val pdf = MinimalPdfWriter.writeImagePdf(listOf(page), title = "Imported image", creator = "Pulp")
        out.write(pdf)
        out.flush()
    }

    fun writeComicArchivePdf(input: InputStream, out: OutputStream) {
        val entries = ArrayList<Pair<String, ByteArray>>()
        var totalBytes = 0L
        ZipInputStream(BufferedInputStream(input, 64 * 1024)).use { zip ->
            var entry = zip.nextEntry
            while (entry != null) {
                val name = entry.name.orEmpty()
                val base = name.substringAfterLast('/')
                val isImage = !entry.isDirectory && !base.startsWith(".") &&
                    !name.startsWith("__MACOSX/") && isImageName(base)
                if (isImage) {
                    if (entries.size >= MAX_COMIC_PAGES) {
                        throw IllegalArgumentException("Archive has more than $MAX_COMIC_PAGES images")
                    }
                    val bytes = readLimited(zip, MAX_IMAGE_BYTES)
                    totalBytes += bytes.size
                    if (totalBytes > MAX_COMIC_TOTAL_BYTES) {
                        throw IllegalArgumentException("Archive is too large to convert safely")
                    }
                    entries.add(name to bytes)
                }
                zip.closeEntry()
                entry = zip.nextEntry
            }
        }
        if (entries.isEmpty()) throw IllegalArgumentException("The archive does not contain readable images")
        entries.sortWith(compareBy(String.CASE_INSENSITIVE_ORDER) { it.first })
        val pages = ArrayList<ImagePdfPage>(entries.size)
        for ((_, bytes) in entries) {
            val page = decodeToJpegPage(bytes) ?: continue
            pages.add(page)
        }
        if (pages.isEmpty()) throw IllegalArgumentException("The archive does not contain readable images")
        val pdf = MinimalPdfWriter.writeImagePdf(pages, title = "Comic archive", creator = "Pulp")
        out.write(pdf)
        out.flush()
    }

    private data class TextStyle(
        val textSize: Float,
        val typeface: Typeface,
        val color: Int,
        val indent: Float,
        val spaceAfter: Float,
        val lineGap: Float,
    )

    private fun styleFor(kind: TextBlockKind): TextStyle = when (kind) {
        TextBlockKind.TITLE -> TextStyle(20f, Typeface.create("sans-serif", Typeface.BOLD), 0xFF1F1B16.toInt(), 0f, 12f, 4f)
        TextBlockKind.HEADING -> TextStyle(16f, Typeface.create("sans-serif", Typeface.BOLD), 0xFF1F1B16.toInt(), 0f, 9f, 3f)
        TextBlockKind.SUBHEADING -> TextStyle(13.5f, Typeface.create("sans-serif", Typeface.BOLD), 0xFF3E2A1B.toInt(), 0f, 7f, 2f)
        TextBlockKind.BULLET -> TextStyle(11.5f, Typeface.create("sans-serif", Typeface.NORMAL), 0xFF1F1B16.toInt(), 14f, 4f, 1.5f)
        TextBlockKind.QUOTE -> TextStyle(11.5f, Typeface.create("sans-serif", Typeface.ITALIC), 0xFF50463C.toInt(), 18f, 8f, 2f)
        TextBlockKind.CODE -> TextStyle(9.5f, Typeface.MONOSPACE, 0xFF243B53.toInt(), 8f, 8f, 1f)
        TextBlockKind.BODY -> TextStyle(11.5f, Typeface.create("sans-serif", Typeface.NORMAL), 0xFF1F1B16.toInt(), 0f, 6f, 2f)
    }

    private object PaintFlags {
        const val ANTI_ALIAS = android.graphics.Paint.ANTI_ALIAS_FLAG
    }

    private fun decodeToJpegPage(bytes: ByteArray): ImagePdfPage? {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null
        var sample = 1
        while (bounds.outWidth / sample > MAX_IMAGE_DIMENSION || bounds.outHeight / sample > MAX_IMAGE_DIMENSION) sample *= 2
        val bitmap = try {
            BitmapFactory.decodeByteArray(bytes, 0, bytes.size, BitmapFactory.Options().apply { inSampleSize = sample })
        } catch (_: OutOfMemoryError) {
            null
        } ?: return null
        try {
            val flattened = if (bitmap.hasAlpha()) {
                Bitmap.createBitmap(bitmap.width, bitmap.height, Bitmap.Config.ARGB_8888).also { out ->
                    val canvas = Canvas(out)
                    canvas.drawColor(Color.WHITE)
                    canvas.drawBitmap(bitmap, 0f, 0f, null)
                }
            } else bitmap
            try {
                val encoded = ByteArrayOutputStream()
                if (!flattened.compress(Bitmap.CompressFormat.JPEG, JPEG_QUALITY, encoded)) return null
                val (pageW, pageH) = fitPageSize(flattened.width, flattened.height)
                return ImagePdfPage(encoded.toByteArray(), flattened.width, flattened.height, pageW, pageH)
            } finally {
                if (flattened !== bitmap) flattened.recycle()
            }
        } catch (_: OutOfMemoryError) {
            return null
        } finally {
            if (!bitmap.isRecycled) bitmap.recycle()
        }
    }

    private fun fitPageSize(pixelWidth: Int, pixelHeight: Int): Pair<Float, Float> {
        val w = pixelWidth.coerceAtLeast(1).toFloat()
        val h = pixelHeight.coerceAtLeast(1).toFloat()
        return if (w >= h) {
            MAX_PAGE_SIDE to (MAX_PAGE_SIDE * h / w).coerceAtLeast(1f)
        } else {
            (MAX_PAGE_SIDE * w / h).coerceAtLeast(1f) to MAX_PAGE_SIDE
        }
    }

    private fun isImageName(name: String): Boolean = when (name.substringAfterLast('.', "").lowercase(Locale.ROOT)) {
        "jpg", "jpeg", "png", "webp", "bmp", "gif" -> true
        else -> false
    }

    private fun readLimited(input: InputStream, limit: Int): ByteArray {
        val out = ByteArrayOutputStream()
        val buffer = ByteArray(64 * 1024)
        var total = 0
        while (true) {
            val read = input.read(buffer)
            if (read < 0) break
            total += read
            if (total > limit) throw IllegalArgumentException("File is too large to convert safely")
            out.write(buffer, 0, read)
        }
        return out.toByteArray()
    }

    companion object {
        private const val PAGE_WIDTH = 595f
        private const val PAGE_HEIGHT = 842f
        private const val MARGIN_LEFT = 48f
        private const val MARGIN_RIGHT = 48f
        private const val MARGIN_TOP = 54f
        private const val MARGIN_BOTTOM = 50f
        private const val MAX_TEXT_PAGES = 1_500
        private const val MAX_TEXT_BYTES = 8 * 1024 * 1024
        private const val MAX_IMAGE_BYTES = 32 * 1024 * 1024
        private const val MAX_COMIC_PAGES = 300
        private const val MAX_COMIC_TOTAL_BYTES = 96L * 1024L * 1024L
        private const val MAX_IMAGE_DIMENSION = 2200
        private const val JPEG_QUALITY = 86
        private const val MAX_PAGE_SIDE = 842f
    }
}
