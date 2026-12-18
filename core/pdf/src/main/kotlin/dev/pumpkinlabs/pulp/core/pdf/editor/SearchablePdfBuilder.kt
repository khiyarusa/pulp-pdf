package dev.pumpkinlabs.pulp.core.pdf.editor

import android.content.Context
import com.tom_roush.pdfbox.pdmodel.PDDocument
import com.tom_roush.pdfbox.pdmodel.PDPage
import com.tom_roush.pdfbox.pdmodel.PDPageContentStream
import com.tom_roush.pdfbox.pdmodel.common.PDRectangle
import com.tom_roush.pdfbox.pdmodel.font.PDType0Font
import com.tom_roush.pdfbox.pdmodel.graphics.image.JPEGFactory
import com.tom_roush.pdfbox.pdmodel.graphics.state.RenderingMode
import dev.pumpkinlabs.pulp.core.common.export.ExportKind
import dev.pumpkinlabs.pulp.core.common.model.OcrPageText
import dev.pumpkinlabs.pulp.core.common.model.OcrWord
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.OutputStream
import kotlin.math.max

/**
 * Builds a searchable "OCR sandwich" PDF: every raster page image is followed by an invisible
 * Unicode text layer (render mode 3 / Neither) embedded with Noto Sans (Latin), Noto Sans Arabic
 * (Persian/Arabic) and Droid Sans Fallback (CJK/Hangul). Fonts are bundled in assets and subset
 * when embedded, so no network or device fonts are required.
 */
class SearchablePdfBuilder(private val appContext: Context) {

    suspend fun build(
        pages: List<RasterPage>,
        ocrPages: Map<Int, OcrPageText>,
        title: String,
        to: OutputStream,
    ): ExportOutcome = withContext(Dispatchers.IO) {
        if (pages.isEmpty()) throw PdfEditException("No pages to build")
        PdfBoxRuntime.init(appContext)
        val doc = PDDocument()
        try {
            doc.documentInformation.title = title.take(500)
            doc.documentInformation.creator = "Pulp ${PdfDocumentEditor.PULP_VERSION}"
            doc.documentInformation.producer = "Pulp OCR export"
            val latin = loadFont(doc, "fonts/NotoSans-Regular.ttf")
            val arabic = loadFont(doc, "fonts/NotoSansArabic-Regular.ttf")
            val cjk = loadFont(doc, "fonts/DroidSansFallbackFull.ttf")
            var wordsWritten = 0
            var wordsSkipped = 0
            for ((index, raster) in pages.withIndex()) {
                val page = PDPage(PDRectangle(0f, 0f, raster.widthPt, raster.heightPt))
                doc.addPage(page)
                val image = JPEGFactory.createFromByteArray(doc, raster.jpegBytes)
                PDPageContentStream(doc, page, PDPageContentStream.AppendMode.OVERWRITE, true, true).use { cs ->
                    cs.drawImage(image, 0f, 0f, raster.widthPt, raster.heightPt)
                    val ocr = ocrPages[index]
                    if (ocr != null && ocr.words.isNotEmpty()) {
                        cs.beginText()
                        cs.setRenderingMode(RenderingMode.NEITHER)
                        for (word in ocr.words) {
                            val font = chooseFont(word, ocr.language, latin, arabic, cjk) ?: continue
                            val size = ((word.bottom - word.top) / raster.pixelHeight * raster.heightPt * 0.82f).coerceIn(4f, 72f)
                            val x = word.left / raster.pixelWidth * raster.widthPt
                            val y = raster.heightPt - word.bottom / raster.pixelHeight * raster.heightPt
                            val clean = sanitize(word.text)
                            if (clean.isEmpty()) continue
                            try {
                                val width = font.getStringWidth(clean) / 1000f * size
                                val targetWidth = (word.right - word.left) / raster.pixelWidth * raster.widthPt
                                val scaling = if (width > 0.01f && targetWidth > 0.01f) (targetWidth / width * 100f).coerceIn(10f, 1000f) else 100f
                                cs.setFont(font, size)
                                cs.setHorizontalScaling(scaling)
                                cs.setTextTranslation(x.toDouble(), y.toDouble())
                                cs.showText(clean)
                                wordsWritten++
                            } catch (e: Exception) {
                                wordsSkipped++
                            }
                        }
                        cs.endText()
                    }
                }
            }
            doc.save(to)
            to.flush()
            val warnings = if (wordsSkipped > 0) listOf("$wordsSkipped OCR words could not be encoded with the bundled PDF fonts and were omitted from the searchable text layer.") else emptyList()
            ExportOutcome(ExportKind.SEARCHABLE_PDF, pages.size, wordsWritten, warnings)
        } finally {
            runCatching { doc.close() }
        }
    }

    private fun loadFont(doc: PDDocument, assetPath: String): PDType0Font? = runCatching {
        appContext.assets.open(assetPath).use { PDType0Font.load(doc, it, true) }
    }.getOrNull()

    private fun chooseFont(word: OcrWord, language: String, latin: PDType0Font?, arabic: PDType0Font?, cjk: PDType0Font?): PDType0Font? {
        val text = word.text
        val hasArabic = text.any { it.code in 0x0600..0x06FF || it.code in 0x0750..0x077F || it.code in 0xFB50..0xFDFF || it.code in 0xFE70..0xFEFF }
        val hasCjk = text.any {
            it.code in 0x3040..0x30FF || it.code in 0x3400..0x4DBF || it.code in 0x4E00..0x9FFF ||
                it.code in 0xAC00..0xD7AF || it.code in 0x1100..0x11FF || it.code in 0x3130..0x318F
        }
        return when {
            hasArabic -> arabic ?: latin
            hasCjk -> cjk ?: latin
            language == "jpn" || language == "kor" -> cjk ?: latin
            else -> latin ?: arabic ?: cjk
        }
    }

    /** Removes unpaired surrogates and control characters that PDF fonts cannot encode. */
    private fun sanitize(input: String): String {
        val sb = StringBuilder(input.length)
        var i = 0
        while (i < input.length) {
            val c = input[i]
            if (Character.isHighSurrogate(c)) {
                if (i + 1 < input.length && Character.isLowSurrogate(input[i + 1])) {
                    sb.append(c).append(input[i + 1])
                    i += 2
                    continue
                }
            } else if (!Character.isLowSurrogate(c) && !c.isISOControl()) {
                sb.append(c)
            }
            i++
        }
        return sb.toString().trim()
    }
}
