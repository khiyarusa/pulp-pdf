package dev.pumpkinlabs.pulp.core.pdf.engine

import android.graphics.Bitmap
import dev.pumpkinlabs.pulp.core.common.model.OpenErrorKind
import dev.pumpkinlabs.pulp.core.common.model.OutlineNode
import dev.pumpkinlabs.pulp.core.common.model.PageSizePt
import dev.pumpkinlabs.pulp.core.common.model.PdfLinkInfo
import dev.pumpkinlabs.pulp.core.common.model.PdfMetadataInfo
import dev.pumpkinlabs.pulp.core.common.model.PdfSearchHit
import dev.pumpkinlabs.pulp.core.common.model.TextSelection
import java.io.Closeable
import java.io.File

/** Byte source for a PDF. URIs are opened through the ContentResolver with read-only access. */
sealed interface PdfSource {
    data class ContentUri(val uri: String) : PdfSource
    data class LocalFile(val file: File) : PdfSource
    data class Bytes(val bytes: ByteArray) : PdfSource
}

class PdfOpenException(
    val kind: OpenErrorKind,
    override val message: String,
    cause: Throwable? = null,
) : Exception(message, cause)

/**
 * Engine-independent view of an open PDF. Implementations must serialize access to their native
 * document and close every native resource in [close].
 */
interface PdfSession : Closeable {
    val pageCount: Int
    val pageSizesPt: List<PageSizePt>
    val metadata: PdfMetadataInfo
    val isEncrypted: Boolean

    suspend fun renderPage(
        pageIndex: Int,
        widthPx: Int,
        heightPx: Int,
        backgroundColorArgb: Int = 0xFFFFFFFF.toInt(),
    ): Bitmap?

    /**
     * Renders a page at [widthPx] and also returns the page's display size, so the first render of
     * a page does not need a separate page-open just to read its dimensions.
     */
    suspend fun renderPageToWidth(
        pageIndex: Int,
        widthPx: Int,
        backgroundColorArgb: Int = 0xFFFFFFFF.toInt(),
    ): Pair<Bitmap, PageSizePt>? {
        val size = pageSizesPt.getOrNull(pageIndex) ?: return null
        val height = (widthPx.toFloat() * size.height / size.width).toInt().coerceIn(64, 8192)
        val bitmap = renderPage(pageIndex, widthPx, height, backgroundColorArgb) ?: return null
        return bitmap to size
    }

    /**
     * Renders a high-resolution tile in the page's base orientation. [clipLeftPt]..[clipBottomPt]
     * describe the tile in PDF points. Implementations may fall back to a cropped full-page render.
     */
    suspend fun renderTile(
        pageIndex: Int,
        clipLeftPt: Float,
        clipTopPt: Float,
        clipRightPt: Float,
        clipBottomPt: Float,
        pixelWidth: Int,
        pixelHeight: Int,
    ): Bitmap?

    suspend fun extractText(pageIndex: Int): String

    suspend fun searchPage(pageIndex: Int, query: String, limit: Int = 100): List<PdfSearchHit>

    suspend fun outline(): List<OutlineNode>

    suspend fun links(pageIndex: Int): List<PdfLinkInfo>

    suspend fun textSelection(pageIndex: Int, startChar: Int, endCharInclusive: Int): TextSelection?

    /** Returns the text character index near (pageX, pageY) in base page points, or null. */
    suspend fun charIndexAt(pageIndex: Int, pageX: Float, pageY: Float, tolerancePt: Float = 8f): Int?

    /** 0 = unrotated, 1 = 90° clockwise, 2 = 180°, 3 = 270°. */
    suspend fun pageRotation(pageIndex: Int): Int

    override fun close()
}

interface PdfEngine {
    suspend fun open(source: PdfSource, password: String? = null): PdfSession

    /** Loads the native engine ahead of the first open so tapping a book is not paying for it. */
    fun warmUp() {}
}
