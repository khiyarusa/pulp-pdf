package dev.pumpkinlabs.pulp.core.pdf.engine

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.Matrix
import android.graphics.RectF
import android.net.Uri
import android.os.SystemClock
import android.util.Log
import android.os.ParcelFileDescriptor
import dev.pumpkinlabs.pulp.core.common.model.OpenErrorKind
import dev.pumpkinlabs.pulp.core.common.model.OutlineNode
import dev.pumpkinlabs.pulp.core.common.model.PageSizePt
import dev.pumpkinlabs.pulp.core.common.model.PdfLinkInfo
import dev.pumpkinlabs.pulp.core.common.model.PdfMetadataInfo
import dev.pumpkinlabs.pulp.core.common.model.PdfSearchHit
import dev.pumpkinlabs.pulp.core.common.model.SearchSource
import dev.pumpkinlabs.pulp.core.common.model.TextSelection
import dev.pumpkinlabs.pulp.core.common.reader.PdfPageDisplayTransform
import dev.pumpkinlabs.pulp.core.common.reader.PdfPageDisplayTransforms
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
 *
 * Threading contract: every native access (render, text, links, rotation, close) is serialized by
 * one session mutex and one blocking native monitor. `close()` waits for any in-flight native call
 * instead of racing it; coroutine cancellation is checked before/after native dispatch and any
 * discarded bitmap is recycled.
 */
class PdfiumEngine(private val appContext: Context) : PdfEngine {
    // PdfiumCore loads the native library in its constructor; defer that to the first open() call,
    // which runs on Dispatchers.IO, so app/library startup stays light on low-end devices.
    private val core: PdfiumCore by lazy { PdfiumCore(appContext.applicationContext) }

    override fun warmUp() {
        runCatching { core }
    }

    override suspend fun open(source: PdfSource, password: String?): PdfSession = withContext(Dispatchers.IO) {
        val tOpen = SystemClock.uptimeMillis()
        var pfd: ParcelFileDescriptor? = null
        var document: PdfDocument? = null
        var keepPfd = false
        try {
            val opened: PdfDocument = when (source) {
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
                    if (source.bytes.size.toLong() > MAX_FILE_BYTES) {
                        throw PdfOpenException(OpenErrorKind.TOO_LARGE, "This document is larger than Pulp's safety limit")
                    }
                    core.newDocument(source.bytes, password)
                }
            }
            document = opened
            val openedAt = SystemClock.uptimeMillis()
            val pageCount = opened.getPageCount()
            val countedAt = SystemClock.uptimeMillis()
            if (pageCount <= 0) throw PdfOpenException(OpenErrorKind.CORRUPT, "The PDF has no readable pages")
            if (pageCount > MAX_PAGES) {
                throw PdfOpenException(OpenErrorKind.TOO_LARGE, "This PDF has more than $MAX_PAGES pages, which Pulp cannot open safely")
            }
            keepPfd = true
            val session = PdfiumSession(opened, pageCount, pfd, isEncrypted = password != null)
            Log.i(
                "PulpOpen",
                "pdf_open new_doc_ms=${openedAt - tOpen} page_count_ms=${countedAt - openedAt} session_ms=${SystemClock.uptimeMillis() - countedAt}",
            )
            session
        } catch (e: CancellationException) {
            runCatching { document?.close() }
            throw e
        } catch (e: PdfOpenException) {
            runCatching { document?.close() }
            throw e
        } catch (e: PdfPasswordException) {
            runCatching { document?.close() }
            val kind = if (password == null) OpenErrorKind.PASSWORD_REQUIRED else OpenErrorKind.INVALID_PASSWORD
            val message = if (password == null) "This PDF is password protected" else "The password is incorrect"
            throw PdfOpenException(kind, message, e)
        } catch (e: FileNotFoundException) {
            runCatching { document?.close() }
            throw PdfOpenException(OpenErrorKind.NOT_FOUND, "The PDF file could not be found", e)
        } catch (e: SecurityException) {
            runCatching { document?.close() }
            throw PdfOpenException(OpenErrorKind.NOT_FOUND, "Pulp no longer has permission to read this document", e)
        } catch (e: OutOfMemoryError) {
            runCatching { document?.close() }
            throw PdfOpenException(OpenErrorKind.TOO_LARGE, "Not enough memory to open this PDF", e)
        } catch (e: IOException) {
            runCatching { document?.close() }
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
            runCatching { document?.close() }
            throw PdfOpenException(OpenErrorKind.CORRUPT, "This PDF could not be opened. It may be damaged or unsupported.", e)
        } finally {
            if (!keepPfd) {
                try {
                    pfd?.close()
                } catch (_: IOException) {
                }
            }
        }
    }

    private inner class PdfiumSession(
        private val document: PdfDocument,
        override val pageCount: Int,
        private val pfd: ParcelFileDescriptor?,
        override val isEncrypted: Boolean,
    ) : PdfSession {
        private val mutex = Mutex()
        private val nativeLock = Any()
        @Volatile
        private var closed = false
        private val rotationCache = IntArray(pageCount) { -1 }

        private val sizeCache = arrayOfNulls<PageSizePt>(pageCount)

        /**
         * Page sizes are resolved on demand: opening every page up front made a 100-page document
         * pay 100 native page opens before the first page could be drawn.
         */
        override val pageSizesPt: List<PageSizePt> = object : AbstractList<PageSizePt>() {
            override val size: Int get() = pageCount
            override fun get(index: Int): PageSizePt = sizeAt(index)
        }

        private fun sizeAt(index: Int): PageSizePt {
            if (index !in 0 until pageCount) return PageSizePt(595f, 842f)
            sizeCache[index]?.let { return it }
            val computed = runCatching {
                synchronized(nativeLock) {
                    if (closed) return@runCatching PageSizePt(595f, 842f)
                    val page = document.openPage(index)
                    if (page == null) {
                        PageSizePt(595f, 842f)
                    } else {
                        page.use {
                            val transform = pageTransform(it)
                            PageSizePt(transform.displayWidth.coerceAtLeast(1f), transform.displayHeight.coerceAtLeast(1f))
                        }
                    }
                }
            }.getOrDefault(PageSizePt(595f, 842f))
            sizeCache[index] = computed
            return computed
        }

        override val metadata: PdfMetadataInfo by lazy {
            runCatching {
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
        }

        private fun pageTransform(page: PdfPage): PdfPageDisplayTransform {
            val rotation = runCatching { page.getPageRotation() }.getOrDefault(0).coerceIn(0, 3)
            val box = runCatching { page.getPageBoundingBox() }.getOrNull()
            val fallbackW = runCatching { page.getPageWidthPoint().toFloat() }.getOrDefault(595f).coerceAtLeast(1f)
            val fallbackH = runCatching { page.getPageHeightPoint().toFloat() }.getOrDefault(842f).coerceAtLeast(1f)
            return if (box != null && box.right > box.left && maxOf(box.top, box.bottom) > minOf(box.top, box.bottom)) {
                PdfPageDisplayTransforms.fromPdfiumBox(box.left, box.top, box.right, box.bottom, rotation, fallbackW, fallbackH)
            } else {
                val media = runCatching { page.getPageMediaBox() }.getOrNull()
                if (media != null && media.right > media.left && maxOf(media.top, media.bottom) > minOf(media.top, media.bottom)) {
                    PdfPageDisplayTransforms.fromPdfiumBox(media.left, media.top, media.right, media.bottom, rotation, fallbackW, fallbackH)
                } else {
                    PdfPageDisplayTransforms.fromPdfiumBox(0f, fallbackH, fallbackW, 0f, rotation, fallbackW, fallbackH)
                }
            }
        }

        private fun renderBitmapLocked(page: PdfPage, widthPx: Int, heightPx: Int, backgroundColorArgb: Int): Bitmap? {
            val bitmap = try {
                Bitmap.createBitmap(widthPx, heightPx, Bitmap.Config.ARGB_8888)
            } catch (e: OutOfMemoryError) {
                return null
            }
            return try {
                bitmap.eraseColor(backgroundColorArgb)
                page.renderPageBitmap(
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
            } catch (t: Throwable) {
                if (!bitmap.isRecycled) bitmap.recycle()
                throw t
            }
        }

        override suspend fun renderPage(pageIndex: Int, widthPx: Int, heightPx: Int, backgroundColorArgb: Int): Bitmap? =
            withContext(Dispatchers.IO) {
                coroutineContext.ensureActive()
                if (widthPx <= 0 || heightPx <= 0) return@withContext null
                val pixels = widthPx.toLong() * heightPx.toLong()
                if (pixels > MAX_RENDER_PIXELS) throw IllegalArgumentException("Requested bitmap is too large")
                mutex.withLock {
                    coroutineContext.ensureActive()
                    synchronized(nativeLock) {
                        if (closed) return@withLock null
                        val page = openPage(pageIndex) ?: return@withLock null
                        page.use {
                            val bitmap = renderBitmapLocked(it, widthPx, heightPx, backgroundColorArgb) ?: return@withLock null
                            coroutineContext.ensureActive()
                            bitmap
                        }
                    }
                }
            }

        override suspend fun renderPageToWidth(pageIndex: Int, widthPx: Int, backgroundColorArgb: Int): Pair<Bitmap, PageSizePt>? =
            withContext(Dispatchers.IO) {
                coroutineContext.ensureActive()
                if (widthPx <= 0) return@withContext null
                mutex.withLock {
                    coroutineContext.ensureActive()
                    synchronized(nativeLock) {
                        if (closed) return@withLock null
                        val page = openPage(pageIndex) ?: return@withLock null
                        page.use {
                            val transform = pageTransform(it)
                            val size = PageSizePt(transform.displayWidth.coerceAtLeast(1f), transform.displayHeight.coerceAtLeast(1f))
                            sizeCache[pageIndex] = size
                            val heightPx = (widthPx.toFloat() * size.height / size.width).toInt().coerceIn(64, MAX_RENDER_HEIGHT)
                            if (widthPx.toLong() * heightPx.toLong() > MAX_RENDER_PIXELS) return@withLock null
                            val bitmap = renderBitmapLocked(it, widthPx, heightPx, backgroundColorArgb) ?: return@withLock null
                            coroutineContext.ensureActive()
                            bitmap to size
                        }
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
            if (!clipLeftPt.isFinite() || !clipTopPt.isFinite() || !clipRightPt.isFinite() || !clipBottomPt.isFinite()) {
                return@withContext null
            }
            if (clipRightPt <= clipLeftPt || clipBottomPt <= clipTopPt) return@withContext null
            if (pixelWidth.toLong() * pixelHeight.toLong() > MAX_RENDER_PIXELS) {
                throw IllegalArgumentException("Requested tile is too large")
            }
            mutex.withLock {
                coroutineContext.ensureActive()
                synchronized(nativeLock) {
                    if (closed) return@withLock null
                    val page = openPage(pageIndex) ?: return@withLock null
                    page.use {
                        // The matrix path relies on PDFium's upright display coordinate space; pages
                        // with intrinsic /Rotate are served by the budgeted full-page path instead.
                        val rotation = runCatching { it.getPageRotation() }.getOrDefault(0)
                        if (rotation != 0) return@withLock null
                        val pageW = it.getPageWidthPoint().toFloat().coerceAtLeast(1f)
                        val pageH = it.getPageHeightPoint().toFloat().coerceAtLeast(1f)
                        if (clipLeftPt < -0.25f || clipTopPt < -0.25f || clipRightPt > pageW + 0.25f || clipBottomPt > pageH + 0.25f) {
                            return@withLock null
                        }
                        val cl = clipLeftPt.coerceIn(0f, pageW)
                        val ct = clipTopPt.coerceIn(0f, pageH)
                        val cr = clipRightPt.coerceIn(cl, pageW)
                        val cb = clipBottomPt.coerceIn(ct, pageH)
                        val clipW = cr - cl
                        val clipH = cb - ct
                        if (clipW <= 0.01f || clipH <= 0.01f) return@withLock null
                        val bitmap = try {
                            Bitmap.createBitmap(pixelWidth, pixelHeight, Bitmap.Config.ARGB_8888)
                        } catch (e: OutOfMemoryError) {
                            return@withLock null
                        }
                        try {
                            bitmap.eraseColor(Color.WHITE)
                            val sx = pixelWidth / clipW
                            val sy = pixelHeight / clipH
                            val matrix = Matrix().apply {
                                setScale(sx, sy)
                                postTranslate(-cl * sx, -ct * sy)
                            }
                            coroutineContext.ensureActive()
                            it.renderPageBitmap(
                                bitmap = bitmap,
                                matrix = matrix,
                                clipRect = RectF(0f, 0f, pixelWidth.toFloat(), pixelHeight.toFloat()),
                                renderAnnot = false,
                                textMask = false,
                                canvasColor = 0,
                                pageBackgroundColor = Color.WHITE,
                            )
                            coroutineContext.ensureActive()
                            bitmap
                        } catch (t: Throwable) {
                            if (!bitmap.isRecycled) bitmap.recycle()
                            throw t
                        }
                    }
                }
            }
        }

        override suspend fun pageRotation(pageIndex: Int): Int = withContext(Dispatchers.IO) {
            mutex.withLock {
                coroutineContext.ensureActive()
                synchronized(nativeLock) {
                    if (closed || pageIndex !in 0 until pageCount) return@withLock 0
                    rotationCache[pageIndex].let { if (it >= 0) return@withLock it }
                    val rotation = try {
                        openPage(pageIndex)?.use { it.getPageRotation().coerceIn(0, 3) } ?: 0
                    } catch (e: CancellationException) {
                        throw e
                    } catch (_: Exception) {
                        0
                    }
                    rotationCache[pageIndex] = rotation
                    rotation
                }
            }
        }

        override suspend fun extractText(pageIndex: Int): String = withContext(Dispatchers.IO) {
            coroutineContext.ensureActive()
            mutex.withLock {
                coroutineContext.ensureActive()
                synchronized(nativeLock) {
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
        }

        override suspend fun searchPage(pageIndex: Int, query: String, limit: Int): List<PdfSearchHit> = withContext(Dispatchers.IO) {
            coroutineContext.ensureActive()
            val q = query.trim()
            if (q.isEmpty() || limit <= 0) return@withContext emptyList()
            mutex.withLock {
                coroutineContext.ensureActive()
                synchronized(nativeLock) {
                    if (closed) return@withLock emptyList()
                    val page = openPage(pageIndex) ?: return@withLock emptyList()
                    page.use { p ->
                        val transform = pageTransform(p)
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
                                        coroutineContext.ensureActive()
                                        if (!result.findNext()) break
                                        val start = result.getSchResultIndex()
                                        val len = result.getSchCount()
                                        if (start < 0 || len <= 0) continue
                                        val bounds = rectsForRange(tp, start, len, transform)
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
                                            bounds = rectsForRange(tp, m.start, len, transform),
                                        ),
                                    )
                                }
                            }
                            hits
                        }
                    }
                }
            }
        }

        override suspend fun outline(): List<OutlineNode> = withContext(Dispatchers.IO) {
            coroutineContext.ensureActive()
            mutex.withLock {
                coroutineContext.ensureActive()
                synchronized(nativeLock) {
                    if (closed) return@withLock emptyList()
                    runCatching { mapOutline(document.getTableOfContents(), 0) }.getOrDefault(emptyList())
                }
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
            coroutineContext.ensureActive()
            mutex.withLock {
                coroutineContext.ensureActive()
                synchronized(nativeLock) {
                    if (closed) return@withLock emptyList()
                    val page = openPage(pageIndex) ?: return@withLock emptyList()
                    page.use { p ->
                        val transform = pageTransform(p)
                        runCatching {
                            p.getPageLinks().take(MAX_LINKS_PER_PAGE).mapNotNull { link ->
                                val b = link.bounds ?: return@mapNotNull null
                                val box = transform.userRectToDisplay(
                                    minOf(b.left, b.right),
                                    minOf(b.top, b.bottom),
                                    maxOf(b.left, b.right),
                                    maxOf(b.top, b.bottom),
                                )
                                PdfLinkInfo(
                                    pageIndex = pageIndex,
                                    left = box.left,
                                    top = box.top,
                                    right = box.right,
                                    bottom = box.bottom,
                                    destinationPage = link.destPageIdx?.takeIf { it in 0 until pageCount },
                                    uri = link.uri,
                                )
                            }
                        }.getOrDefault(emptyList())
                    }
                }
            }
        }

        override suspend fun textSelection(pageIndex: Int, startChar: Int, endCharInclusive: Int): TextSelection? = withContext(Dispatchers.IO) {
            coroutineContext.ensureActive()
            mutex.withLock {
                coroutineContext.ensureActive()
                synchronized(nativeLock) {
                    if (closed) return@withLock null
                    val page = openPage(pageIndex) ?: return@withLock null
                    page.use { p ->
                        val transform = pageTransform(p)
                        val tp = p.openTextPage()
                        tp.use {
                            val count = tp.textPageCountChars().coerceIn(0, MAX_TEXT_CHARS_PER_PAGE)
                            if (count == 0) return@withLock null
                            val start = startChar.coerceIn(0, count - 1)
                            val end = endCharInclusive.coerceIn(start, count - 1)
                            val len = end - start + 1
                            val text = tp.textPageGetText(start, len).orEmpty()
                            if (text.isEmpty()) return@withLock null
                            TextSelection(pageIndex, text, rectsForRange(tp, start, len, transform).chunked(4).map { it })
                        }
                    }
                }
            }
        }

        override suspend fun charIndexAt(pageIndex: Int, pageX: Float, pageY: Float, tolerancePt: Float): Int? = withContext(Dispatchers.IO) {
            coroutineContext.ensureActive()
            mutex.withLock {
                coroutineContext.ensureActive()
                synchronized(nativeLock) {
                    if (closed) return@withLock null
                    val page = openPage(pageIndex) ?: return@withLock null
                    page.use { p ->
                        val transform = pageTransform(p)
                        val (userX, userY) = transform.displayToUser(pageX, pageY)
                        val tp = p.openTextPage()
                        tp.use {
                            val count = tp.textPageCountChars()
                            if (count <= 0) return@withLock null
                            val index = runCatching {
                                tp.textPageGetCharIndexAtPos(userX.toDouble(), userY.toDouble(), tolerancePt.toDouble(), tolerancePt.toDouble())
                            }.getOrDefault(-1)
                            if (index in 0 until count) index else null
                        }
                    }
                }
            }
        }

        /** Returns flattened display-space boxes: [left, top, right, bottom, ...]. */
        private fun rectsForRange(tp: PdfTextPage, start: Int, count: Int, transform: PdfPageDisplayTransform): List<Float> {
            return runCatching {
                val rectCount = tp.textPageCountRects(start, count).coerceIn(0, 64)
                val out = ArrayList<Float>(rectCount * 4)
                for (i in 0 until rectCount) {
                    val r = tp.textPageGetRect(i) ?: continue
                    val box = transform.userRectToDisplay(r.left, r.top, r.right, r.bottom)
                    if (box.width <= 0.01f || box.height <= 0.01f) continue
                    out.add(box.left)
                    out.add(box.top)
                    out.add(box.right)
                    out.add(box.bottom)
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
            synchronized(nativeLock) {
                if (closed) return
                closed = true
                runCatching { document.close() }
                runCatching { pfd?.close() }
            }
        }
    }

    companion object {
        const val MAX_FILE_BYTES = 2L * 1024L * 1024L * 1024L
        const val MAX_PAGES = 20_000
        const val MAX_RENDER_PIXELS = 32_000_000L
        const val MAX_RENDER_HEIGHT = 8192
        const val MAX_TEXT_CHARS_PER_PAGE = 2_000_000
        const val MAX_SEARCH_TEXT_CHARS = 400_000
        private const val MAX_FIND_ITERATIONS = 20_000
        private const val MAX_OUTLINE_ITEMS = 2_000
        private const val MAX_LINKS_PER_PAGE = 2_000
    }
}
