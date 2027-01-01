package dev.pumpkinlabs.pulp.feature.reader

import android.graphics.Bitmap
import android.util.LruCache
import dev.pumpkinlabs.pulp.core.common.model.PageSizePt
import dev.pumpkinlabs.pulp.core.pdf.engine.PdfSession
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.util.concurrent.ConcurrentHashMap

/**
 * Renders PDF pages into a bounded LRU cache. A page's first render uses the session's
 * single-open path ([PdfSession.renderPageToWidth]) so page dimensions and pixels come from one
 * native page open; later renders (other widths, re-renders) reuse the cached size.
 */
class PageRenderer(
    private val session: PdfSession,
) {
    private val cache = object : LruCache<String, Bitmap>(CACHE_BYTES) {
        override fun sizeOf(key: String, value: Bitmap): Int = value.byteCount.coerceAtLeast(1)
    }
    private val sizes = ConcurrentHashMap<Int, PageSizePt>()
    private val mutex = Mutex()
    @Volatile
    private var closed = false

    fun cachedSize(pageIndex: Int): PageSizePt? = sizes[pageIndex]

    fun cached(pageIndex: Int, requestedWidthPx: Int): Bitmap? = cache.get(key(pageIndex, bucket(requestedWidthPx)))

    suspend fun render(pageIndex: Int, requestedWidthPx: Int): Bitmap? {
        if (closed || pageIndex < 0 || pageIndex >= session.pageCount) return null
        val width = bucket(requestedWidthPx)
        val cacheKey = key(pageIndex, width)
        cache.get(cacheKey)?.let { return it }
        return mutex.withLock {
            if (closed) return@withLock null
            cache.get(cacheKey)?.let { return@withLock it }
            val known = sizes[pageIndex]
            val bitmap: Bitmap? = if (known == null) {
                val result = try {
                    session.renderPageToWidth(pageIndex, width)
                } catch (_: Throwable) {
                    null
                } ?: return@withLock null
                sizes[pageIndex] = result.second
                result.first
            } else {
                val height = (width.toFloat() * known.height / known.width).toInt().coerceIn(64, MAX_RENDER_HEIGHT)
                try {
                    session.renderPage(pageIndex, width, height)
                } catch (_: Throwable) {
                    null
                } ?: return@withLock null
            }
            if (closed) {
                bitmap.recycle()
                null
            } else {
                cache.put(cacheKey, bitmap)
                bitmap
            }
        }
    }

    fun close() {
        closed = true
        cache.evictAll()
        runCatching { session.close() }
    }

    private fun bucket(requestedWidthPx: Int): Int {
        val clamped = requestedWidthPx.coerceIn(160, MAX_RENDER_WIDTH)
        return ((clamped + 63) / 64) * 64
    }

    private fun key(pageIndex: Int, width: Int): String = "$pageIndex:$width"

    companion object {
        private const val CACHE_BYTES = 40 * 1024 * 1024
        private const val MAX_RENDER_WIDTH = 2304
        private const val MAX_RENDER_HEIGHT = 4096
    }
}
