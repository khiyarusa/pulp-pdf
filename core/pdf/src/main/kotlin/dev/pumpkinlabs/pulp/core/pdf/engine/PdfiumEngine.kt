package dev.pumpkinlabs.pulp.core.pdf.engine

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.Matrix
import android.graphics.RectF
import android.net.Uri
import android.os.ParcelFileDescriptor
import dev.pumpkinlabs.pulp.core.common.model.OpenErrorKind
import dev.pumpkinlabs.pulp.core.common.model.OutlineNode
import dev.pumpkinlabs.pulp.core.common.model.PageSizePt
import dev.pumpkinlabs.pulp.core.common.model.PdfLinkInfo
import dev.pumpkinlabs.pulp.core.common.model.PdfMetadataInfo
import dev.pumpkinlabs.pulp.core.common.model.PdfSearchHit
import dev.pumpkinlabs.pulp.core.common.model.SearchSource
import dev.pumpkinlabs.pulp.core.common.model.TextSelection
import io.legere.pdfiumandroid.PdfDocument
import io.legere.pdfiumandroid.PdfPage
import io.legere.pdfiumandroid.PdfTextPage
import io.legere.pdfiumandroid.PdfiumCore
import io.legere.pdfiumandroid.api.Bookmark
import io.legere.pdfiumandroid.api.FindFlags
import io.legere.pdfiumandroid.api.PdfPasswordException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileNotFoundException
import java.io.IOException
import kotlin.coroutines.coroutineContext

/**
 * PDFium-backed rendering and text engine (io.legere:pdfiumandroid 2.0.3, PDFium native library).
 * Editing/export is intentionally not part of this class; see PdfDocumentEditor (PDFBox) so the
 * application is not locked to a single engine.
 */
class PdfiumEngine(private val appContext: Context) : PdfEngine {
    private val core = PdfiumCore(appContext.applicationContext)

    override suspend fun open(source: PdfSource, password: String?): PdfSession = withContext(Dispatchers.IO) {
        var pfd: ParcelFileDescriptor? = null
        try {
            val document: PdfDocument = when (source) {
                is PdfSource.ContentUri -> {
                    if (source.uri.isBlank()) throw PdfOpenException(OpenErrorKind.NOT_FOUND, "Document location is empty")
                    val uri = Uri.parse(source.uri)
                    pfd = appContext.contentResolver.openFileDescriptor(uri, "r")
                        ?: throw PdfOpenException(OpenErrorKind.NOT_FOUND, "The document is no longer accessible. Grant access again from the library.")
                    core.newDocument(pfd, password)
                }
                is PdfSource.LocalFile -> {
                    if (!source.file.exists() || !source.file.canRead()) {
                        throw PdfOpenException(OpenErrorKind.NOT_FOUND, "The local document file is missing")
                    }
                    if (source.file.length() > MAX_FILE_BYTES) {
                        throw PdfOpenException(OpenErrorKind.TOO_LARGE, "This document is larger than Pulp's 2 GB safety limit")
                    }
                    pfd = ParcelFileDescriptor.open(source.file, ParcelFileDescriptor.MODE_READ_ONLY)
                    core.newDocument(pfd, password)
                }
                is PdfSource.Bytes -> {
                    if (source.bytes.size > MAX_FILE_BYTES.toInt()) {
                        throw PdfOpenException(OpenErrorKind.TOO_LARGE, "This document is larger than Pulp's safety limit")
                    }
                    core.newDocument(source.bytes, password)
                }
            }
            val pageCount = document.getPageCount()
            if (pageCount <= 0) {
                document.close()
                throw PdfOpenException(OpenErrorKind.CORRUPT, "The PDF has no readable pages")
            }
            if (pageCount > MAX_PAGES) {
                document.close()
                throw PdfOpenException(OpenErrorKind.TOO_LARGE, "This PDF has more than $MAX_PAGES pages, which Pulp cannot open safely")
            }
            PdfiumSession(document, pageCount)
        } catch (e: CancellationException) {
            pfd?.closeQuietly()
            throw e
        } catch (e: PdfOpenException) {
            throw e
        } catch (e: PdfPasswordException) {
            pfd?.closeQuietly()
            val kind = if (password == null) OpenErrorKind.PASSWORD_REQUIRED else OpenErrorKind.INVALID_PASSWORD
            val message = if (password == null) "This PDF is password protected" else "The password is incorrect"
            throw PdfOpenException(kind, message, e)
        } catch (e: FileNotFoundException) {
            pfd?.closeQuietly()
            throw PdfOpenException(OpenErrorKind.NOT_FOUND, "The PDF file could not be found", e)
        } catch (e: SecurityException) {
            pfd?.closeQuietly()
            throw PdfOpenException(OpenErrorKind.NOT_FOUND, "Pulp no longer has permission to read this document", e)
        } catch (e: OutOfMemoryError) {
            pfd?.closeQuietly()
            throw PdfOpenException(OpenErrorKind.TOO_LARGE, "Not enough memory to open this PDF", e)
        } catch (e: IOException) {
            pfd?.closeQuietly()
            val raw = e.message.orEmpty()
            val passwordProblem = raw.contains("password", ignoreCase = true) || raw.contains("encrypt", ignoreCase = true)
            val kind = when {
                passwordProblem && password == null -> OpenErrorKind.PASSWORD_REQUIRED
                passwordProblem -> OpenErrorKind.INVALID_PASSWORD
                else -> OpenErrorKind.CORRUPT
            }
            val message = when (kind) {
                OpenErrorKind.PASSWORD_REQUIRED -> "This PDF is password protected"
                OpenErrorKind.INVALID_PASSWORD -> "The password is incorrect"
                else -> "This PDF could not be opened. It may be damaged or unsupported."
            }
            throw PdfOpenException(kind, message, e)
        } catch (e: RuntimeException) {
            pfd?.closeQuietly()
            throw PdfOpenException(OpenErrorKind.CORRUPT, "This PDF could not be opened. It may be damaged or unsupported.", e)
        }
    }

    private fun ParcelFileDescriptor.closeQuietly() {
        try { close() } catch (_: IOException) { }
    }

    private inner class PdfiumSession(
        private val document: PdfDocument,
        override val pageCount: Int,
    ) : PdfSession {
        private val mutex = Mutex()
        private var closed = false
        private val rotationCache = IntArray(pageCount) { -1 }

        override val pageSizesPt: List<PageSizePt> = runCatching {
            document.getPageSizes(72).map { size ->
                PageSizePt(size.width.toFloat().coerceAtLeast(1f), size.height.toFloat().coerceAtLeast(1f))
            }
        }.getOrElse { fallbackPageSizes() }

        override val metadata: PdfMetadataInfo = runCatching {
            val meta = document.getDocumentMeta()
            PdfMetadataInfo(
                title = meta.title.orEmpty().trim(),
                author = meta.author.orEmpty().trim(),
                subject = meta.subject.orEmpty().trim(),
                keywords = meta.keywords.orEmpty().trim(),
                creator = meta.creator.orEmpty().trim(),
                producer = meta.producer.orEmpty().trim(),
                creationDate = meta.creationDate.orEmpty(),
                modificationDate = meta.modDate.orEmpty(),
            )
        }.getOrDefault(PdfMetadataInfo())

        override val isEncrypted: Boolean = false

        private fun fallbackPageSizes(): List<PageSizePt> = (0 until pageCount).map { index ->
            runCatching {
                val page = document.openPage(index)
                if (page == null) PageSizePt(595f, 842f) else page.use { PageSizePt(it.getPageWidthPoint().toFloat().coerceAtLeast(1f), it.getPageHeightPoint().toFloat().coerceAtLeast(1f)) }
            }.getOrDefault(PageSizePt(595f, 842f))
        }

        override suspend fun renderPage(pageIndex: Int, widthPx: Int, heightPx: Int, backgroundColorArgb: Int): Bitmap? =
            withContext(Dispatchers.IO) {
                coroutineContext.ensureActive()
                if (widthPx <= 0 || heightPx <= 0) return@withContext null
                val pixels = widthPx.toLong() * heightPx.toLong()
                if (pixels > MAX_RENDER_PIXELS) throw IllegalArgumentException("Requested bitmap is too large")
                mutex.withLock {
                    if (closed) return@withLock null
                    val page = openPage(pageIndex) ?: return@withLock null
                    page.use {
                        val bitmap = try {
                            Bitmap.createBitmap(widthPx, heightPx, Bitmap.Config.ARGB_8888)
                        } catch (e: OutOfMemoryError) {
                            return@withLock null
                        }
                        bitmap.eraseColor(backgroundColorArgb)
                        it.renderPageBitmap(
                            bitmap = bitmap,
                            startX = 0,
                            startY = 0,
                            drawSizeX = widthPx,
                            drawSizeY = heightPx,
                            renderAnnot = false,
                            textMask = false,
                            canvasColor = 0,
                            pageBackgroundColor = Color.WHITE,
                        )
                        bitmap
                    }
                }
            }

        override suspend fun renderTile(
            pageIndex: Int,
            clipLeftPt: Float,
            clipTopPt: Float,
            clipRightPt: Float,
            clipBottomPt: Float,
            pixelWidth: Int,
            pixelHeight: Int,
        ): Bitmap? = withContext(Dispatchers.IO) {
            coroutineContext.ensureActive()
            if (pixelWidth <= 0 || pixelHeight <= 0) return@withContext null
            if (pixelWidth.toLong() * pixelHeight.toLong() > MAX_RENDER_PIXELS) throw IllegalArgumentException("Requested tile is too large")
            mutex.withLock {
                if (closed) return@withLock null
                val page = openPage(pageIndex) ?: return@withLock null
                page.use {
                    val rotation = it.getPageRotation()
                    val bitmap = try {
                        Bitmap.createBitmap(pixelWidth, pixelHeight, Bitmap.Config.ARGB_8888)
                    } catch (e: OutOfMemoryError) {
                        return@withLock null
                    }
                    bitmap.eraseColor(Color.WHITE)
                    if (rotation == 0) {
                        val clipW = (clipRightPt - clipLeftPt).coerceAtLeast(0.01f)
                        val clipH = (clipBottomPt - clipTopPt).coerceAtLeast(0.01f)
                        val sx = pixelWidth / clipW
                        val sy = pixelHeight / clipH
                        val matrix = Matrix().apply {
                            setScale(sx, sy)
                            postTranslate(-clipLeftPt * sx, -clipTopPt * sy)
                        }
                        it.renderPageBitmap(
                            bitmap = bitmap,
                            matrix = matrix,
                            clipRect = RectF(0f, 0f, pixelWidth.toFloat(), pixelHeight.toFloat()),
                            renderAnnot = false,
                            textMask = false,
                            canvasColor = 0,
                            pageBackgroundColor = Color.WHITE,
                        )
                        bitmap
                    } else {
                        // Pages with intrinsic /Rotate are rendered through the rotation-aware
                        // full-page path to avoid mismatched base coordinates.
                        bitmap.recycle()
                        null
                    }
                }
            }
        }

        override suspend fun pageRotation(pageIndex: Int): Int = withContext(Dispatchers.IO) {
            mutex.withLock {
                if (closed || pageIndex !in 0 until pageCount) return@withLock 0
                rotationCache[pageIndex].let { if (it >= 0) return@withLock it }
                val rotation = runCatching { openPage(pageIndex)?.use { it.getPageRotation() } ?: 0 }.getOrDefault(0).coerceIn(0, 3)
                rotationCache[pageIndex] = rotation
                rotation
            }
        }

        override suspend fun extractText(pageIndex: Int): String = withContext(Dispatchers.IO) {
            coroutineContext.ensureActive()
            mutex.withLock {
                if (closed) return@withLock ""
                val page = openPage(pageIndex) ?: return@withLock ""
                page.use { p ->
                    val textPage = p.openTextPage()
                    textPage.use { tp ->
                        val count = tp.textPageCountChars().coerceIn(0, MAX_TEXT_CHARS_PER_PAGE)
                        if (count == 0) "" else tp.textPageGetText(0, count).orEmpty()
                    }
                }
            }
        }

        override suspend fun searchPage(pageIndex: Int, query: String, limit: Int): List<PdfSearchHit> = withContext(Dispatchers.IO) {
            coroutineContext.ensureActive()
            val q = query.trim()
            if (q.isEmpty() || limit <= 0) return@withContext emptyList()
            mutex.withLock {
                if (closed) return@withLock emptyList()
                val page = openPage(pageIndex) ?: return@withLock emptyList()
                page.use { p ->
                    val textPage = p.openTextPage()
                    textPage.use { tp ->
                        val count = tp.textPageCountChars().coerceAtLeast(0)
                        val fullText = if (count > 0) tp.textPageGetText(0, count.coerceAtMost(MAX_SEARCH_TEXT_CHARS)).orEmpty() else ""
                        val hits = ArrayList<PdfSearchHit>()
                        val flags = emptySet<FindFlags>()
                        val find = try {
                            tp.findStart(q, flags, 0)
                        } catch (e: RuntimeException) {
                            null
                        }
                        if (find != null) {
                            find.use { result ->
                                var guard = 0
                                while (hits.size < limit && guard++ < MAX_FIND_ITERATIONS) {
                                    if (!result.findNext()) break
                                    val start = result.getSchResultIndex()
                                    val len = result.getSchCount()
                                    if (start < 0 || len <= 0) continue
                                    val bounds = rectsForRange(tp, start, len)
                                    val snippetStart = (start - 36).coerceAtLeast(0)
                                    val snippetEnd = (start + len + 60).coerceAtMost(fullText.length)
                                    val snippet = if (fullText.isNotEmpty() && snippetEnd > snippetStart) {
                                        (if (snippetStart > 0) "…" else "") +
                                            fullText.substring(snippetStart, snippetEnd).replace(Regex("\\s+"), " ").trim() +
                                            (if (snippetEnd < fullText.length) "…" else "")
                                    } else q
                                    hits.add(
                                        PdfSearchHit(
                                            pageIndex = pageIndex,
                                            snippet = snippet,
                                            startChar = start,
                                            charCount = len,
                                            source = SearchSource.EMBEDDED,
                                            bounds = bounds,
                                        ),
                                    )
                                }
                            }
                        }
                        if (hits.isEmpty() && fullText.isNotEmpty()) {
                            val fallback = dev.pumpkinlabs.pulp.core.common.search.TextSearchNormalizer.findAll(fullText, q, limit)
                            for (m in fallback) {
                                val len = (m.end - m.start).coerceAtLeast(1)
                                hits.add(
                                    PdfSearchHit(
                                        pageIndex = pageIndex,
                                        snippet = dev.pumpkinlabs.pulp.core.common.search.TextSearchNormalizer.snippet(fullText, m),
                                        startChar = m.start,
                                        charCount = len,
                                        source = SearchSource.EMBEDDED,
                                        bounds = rectsForRange(tp, m.start, len),
                                    ),
                                )
                            }
                        }
                        hits
                    }
                }
            }
        }

        override suspend fun outline(): List<OutlineNode> = withContext(Dispatchers.IO) {
            mutex.withLock {
                if (closed) return@withLock emptyList()
                runCatching { mapOutline(document.getTableOfContents(), 0) }.getOrDefault(emptyList())
            }
        }

        private fun mapOutline(items: List<Bookmark>, depth: Int): List<OutlineNode> {
            if (depth > 12) return emptyList()
            return items.take(MAX_OUTLINE_ITEMS).map { bm ->
                val page = when {
                    bm.pageIdx < 0 -> 0
                    bm.pageIdx >= pageCount -> pageCount - 1
                    else -> bm.pageIdx.toInt()
                }
                OutlineNode(
                    title = bm.title.orEmpty().ifBlank { "Untitled" }.take(400),
                    pageIndex = page,
                    children = mapOutline(bm.children.orEmpty(), depth + 1),
                )
            }
        }

        override suspend fun links(pageIndex: Int): List<PdfLinkInfo> = withContext(Dispatchers.IO) {
            mutex.withLock {
                if (closed) return@withLock emptyList()
                val page = openPage(pageIndex) ?: return@withLock emptyList()
                page.use { p ->
                    runCatching {
                        p.getPageLinks().take(MAX_LINKS_PER_PAGE).mapNotNull { link ->
                            val b = link.bounds ?: return@mapNotNull null
                            PdfLinkInfo(
                                pageIndex = pageIndex,
                                left = minOf(b.left, b.right),
                                top = minOf(b.top, b.bottom),
                                right = maxOf(b.left, b.right),
                                bottom = maxOf(b.top, b.bottom),
                                destinationPage = link.destPageIdx?.takeIf { it in 0 until pageCount },
                                uri = link.uri,
                            )
                        }
                    }.getOrDefault(emptyList())
                }
            }
        }

        override suspend fun textSelection(pageIndex: Int, startChar: Int, endCharInclusive: Int): TextSelection? = withContext(Dispatchers.IO) {
            mutex.withLock {
                if (closed) return@withLock null
                val page = openPage(pageIndex) ?: return@withLock null
                page.use { p ->
                    val tp = p.openTextPage()
                    tp.use {
                        val count = tp.textPageCountChars().coerceIn(0, MAX_TEXT_CHARS_PER_PAGE)
                        if (count == 0) return@withLock null
                        val start = startChar.coerceIn(0, count - 1)
                        val end = endCharInclusive.coerceIn(start, count - 1)
                        val len = end - start + 1
                        val text = tp.textPageGetText(start, len).orEmpty()
                        if (text.isEmpty()) return@withLock null
                        TextSelection(pageIndex, text, rectsForRange(tp, start, len).chunked(4).map { it })
                    }
                }
            }
        }

        override suspend fun charIndexAt(pageIndex: Int, pageX: Float, pageY: Float, tolerancePt: Float): Int? = withContext(Dispatchers.IO) {
            mutex.withLock {
                if (closed) return@withLock null
                val page = openPage(pageIndex) ?: return@withLock null
                page.use { p ->
                    val tp = p.openTextPage()
                    tp.use {
                        val count = tp.textPageCountChars()
                        if (count <= 0) return@withLock null
                        val index = runCatching {
                            tp.textPageGetCharIndexAtPos(pageX.toDouble(), pageY.toDouble(), tolerancePt.toDouble(), tolerancePt.toDouble())
                        }.getOrDefault(-1)
                        if (index in 0 until count) index else null
                    }
                }
            }
        }

        private fun rectsForRange(tp: PdfTextPage, start: Int, count: Int): List<Float> {
            return runCatching {
                val rectCount = tp.textPageCountRects(start, count).coerceIn(0, 64)
                val out = ArrayList<Float>(rectCount * 4)
                for (i in 0 until rectCount) {
                    val r = tp.textPageGetRect(i) ?: continue
                    out.add(minOf(r.left, r.right))
                    out.add(minOf(r.top, r.bottom))
                    out.add(maxOf(r.left, r.right))
                    out.add(maxOf(r.top, r.bottom))
                }
                out
            }.getOrDefault(emptyList())
        }

        private fun openPage(pageIndex: Int): PdfPage? {
            if (pageIndex !in 0 until pageCount) return null
            return try {
                document.openPage(pageIndex)
            } catch (e: RuntimeException) {
                null
            }
        }

        override fun close() {
            if (closed) return
            closed = true
            runCatching { document.close() }
        }
    }

    companion object {
        const val MAX_FILE_BYTES = 2L * 1024L * 1024L * 1024L
        const val MAX_PAGES = 20_000
        const val MAX_RENDER_PIXELS = 32_000_000L
        const val MAX_TEXT_CHARS_PER_PAGE = 2_000_000
        const val MAX_SEARCH_TEXT_CHARS = 400_000
        private const val MAX_FIND_ITERATIONS = 20_000
        private const val MAX_OUTLINE_ITEMS = 2_000
        private const val MAX_LINKS_PER_PAGE = 2_000
    }
}
