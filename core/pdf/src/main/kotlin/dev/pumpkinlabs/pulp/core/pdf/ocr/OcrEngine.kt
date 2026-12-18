package dev.pumpkinlabs.pulp.core.pdf.ocr

import android.content.Context
import android.graphics.Bitmap
import com.googlecode.tesseract.android.TessBaseAPI
import dev.pumpkinlabs.pulp.core.common.model.OcrPageText
import dev.pumpkinlabs.pulp.core.common.model.OcrWord
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream
import kotlin.math.roundToInt

data class OcrLanguage(
    val code: String,
    val displayName: String,
    val nativeName: String,
    val rtl: Boolean = false,
)

object OcrLanguages {
    val ALL: List<OcrLanguage> = listOf(
        OcrLanguage("eng", "English", "English"),
        OcrLanguage("fas", "Persian", "فارسی", rtl = true),
        OcrLanguage("ara", "Arabic", "العربية", rtl = true),
        OcrLanguage("jpn", "Japanese", "日本語"),
        OcrLanguage("kor", "Korean", "한국어"),
    )
}

class OcrException(message: String, cause: Throwable? = null) : Exception(message, cause)

interface OcrEngine {
    fun bundledLanguages(): List<OcrLanguage>
    suspend fun installedLanguages(): Set<String>
    suspend fun ensureLanguageInstalled(code: String): Boolean
    suspend fun recognize(bitmap: Bitmap, languageCode: String): OcrPageText
}

/**
 * Offline OCR powered by Tesseract 5 (Tesseract4Android 4.9.0). Language data is bundled in
 * assets/tessdata and copied lazily into app-private storage; nothing is downloaded at runtime.
 */
class TesseractOcrEngine(private val appContext: Context) : OcrEngine {

    override fun bundledLanguages(): List<OcrLanguage> = OcrLanguages.ALL

    private fun dataRoot(): File = File(appContext.filesDir, "tesseract").apply { mkdirs() }
    private fun tessdataDir(): File = File(dataRoot(), "tessdata").apply { mkdirs() }
    private fun languageFile(code: String): File = File(tessdataDir(), "${code.lowercase()}.traineddata")

    override suspend fun installedLanguages(): Set<String> = withContext(Dispatchers.IO) {
        OcrLanguages.ALL.filter { languageFile(it.code).let { f -> f.exists() && f.length() > 0L } }.map { it.code }.toSet()
    }

    override suspend fun ensureLanguageInstalled(code: String): Boolean = withContext(Dispatchers.IO) {
        val lang = OcrLanguages.ALL.firstOrNull { it.code == code.lowercase() } ?: return@withContext false
        val target = languageFile(lang.code)
        if (target.exists() && target.length() > 0L) return@withContext true
        val oem = try {
            val tmp = File(tessdataDir(), "${lang.code}.traineddata.tmp")
            appContext.assets.open("tessdata/${lang.code}.traineddata").use { input ->
                FileOutputStream(tmp).use { output -> input.copyTo(output); output.fd.sync() }
            }
            if (!tmp.renameTo(target)) {
                tmp.copyTo(target, overwrite = true)
                tmp.delete()
            }
            target.length() > 0L
        } catch (e: Exception) {
            false
        }
        oem
    }

    override suspend fun recognize(bitmap: Bitmap, languageCode: String): OcrPageText = withContext(Dispatchers.IO) {
        val lang = OcrLanguages.ALL.firstOrNull { it.code == languageCode.lowercase() }
            ?: throw OcrException("Unknown OCR language: $languageCode")
        if (!ensureLanguageInstalled(lang.code)) {
            throw OcrException("OCR language data for ${lang.displayName} is unavailable")
        }
        val api = TessBaseAPI()
        try {
            if (!api.init(dataRoot().absolutePath, lang.code)) {
                throw OcrException("Tesseract could not initialize ${lang.displayName} language data")
            }
            api.setPageSegMode(TessBaseAPI.PageSegMode.PSM_AUTO)
            // Tesseract's default LSTM engine works with tessdata_fast models without a
            // character whitelist, preserving Persian/Arabic shaping and CJK scripts.
            api.setImage(bitmap)
            val text = api.getUTF8Text().orEmpty().replace("\u000C", "").trim()
            val mean = api.meanConfidence().coerceIn(0, 100)
            val words = ArrayList<OcrWord>()
            val iterator = api.resultIterator
            if (iterator != null) {
                try {
                    iterator.begin()
                    var guard = 0
                    while (guard++ < MAX_OCR_WORDS) {
                        val word = iterator.getUTF8Text(TessBaseAPI.PageIteratorLevel.RIL_WORD)?.trim().orEmpty()
                        val rect = iterator.getBoundingRect(TessBaseAPI.PageIteratorLevel.RIL_WORD)
                        if (word.isNotEmpty() && rect != null && rect.width() > 0 && rect.height() > 0) {
                            val rawConfidence = iterator.confidence(TessBaseAPI.PageIteratorLevel.RIL_WORD)
                            val conf = if (rawConfidence <= 1f) (rawConfidence * 100f).roundToInt() else rawConfidence.roundToInt()
                            words.add(
                                OcrWord(
                                    text = word,
                                    left = rect.left.toFloat(),
                                    top = rect.top.toFloat(),
                                    right = rect.right.toFloat(),
                                    bottom = rect.bottom.toFloat(),
                                    confidence = conf.coerceIn(0, 100),
                                ),
                            )
                        }
                        if (!iterator.next(TessBaseAPI.PageIteratorLevel.RIL_WORD)) break
                    }
                } finally {
                    runCatching { iterator.delete() }
                }
            }
            OcrPageText(
                pageIndex = 0,
                language = lang.code,
                text = text,
                words = words,
                meanConfidence = mean,
                recognizedAt = System.currentTimeMillis(),
            )
        } catch (e: OcrException) {
            throw e
        } catch (e: OutOfMemoryError) {
            throw OcrException("Not enough memory to recognize this page", e)
        } catch (e: Exception) {
            throw OcrException("OCR failed: ${e.message ?: "engine error"}", e)
        } finally {
            runCatching { api.recycle() }
        }
    }

    companion object {
        private const val MAX_OCR_WORDS = 10_000
    }
}
