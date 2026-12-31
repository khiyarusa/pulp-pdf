package dev.pumpkinlabs.pulp.feature.reader

import android.graphics.Bitmap
import android.util.LruCache
import dev.pumpkinlabs.pulp.core.common.model.PageSizePt
import dev.pumpkinlabs.pulp.core.pdf.engine.PdfSession
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/**
 * Bounded, asynchronous page bitmap cache for one open document. Bitmaps are rendered at a
 * bucketed resolution so small zoom changes reuse cached pages; memory is capped at 40 MB.
 */
class PageRenderer(
    private val session: PdfSession,
    val pageSizes: List<PageSizePt>,
) {
    private val cache = object : LruCache<String, Bitmap>(CACHE_BYTES) {
        override fun sizeOf(key: String, value: Bitmap): Int = value.byteCount.coerceAtLeast(1)
    }
    private val mutex = Mutex()
    @Volatile
    private var closed = false

    fun cached(pageIndex: Int, requestedWidthPx: Int): Bitmap? = cache.get(key(pageIndex, bucket(requestedWidthPx)))

    suspend fun render(pageIndex: Int, requestedWidthPx: Int): Bitmap? {
        if (closed || pageIndex !in pageSizes.indices) return null
        val width = bucket(requestedWidthPx)
        val cacheKey = key(pageIndex, width)
        cache.get(cacheKey)?.let { return it }
        return mutex.withLock {
            if (closed) return@withLock null
            cache.get(cacheKey)?.let { return@withLock it }
            val size = pageSizes[pageIndex]
            val height = (width.toFloat() * size.height / size.width).toInt().coerceIn(64, MAX_RENDER_HEIGHT)
            val bitmap = try {
                session.renderPage(pageIndex, width, height)
            } catch (_: Throwable) {
                null
            } ?: return@withLock null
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
        val clamped = requestedWidthPx.coerceIn(480, MAX_RENDER_WIDTH)
        return ((clamped + 127) / 128) * 128
    }

    private fun key(pageIndex: Int, width: Int): String = "$pageIndex:$width"

    companion object {
        private const val CACHE_BYTES = 40 * 1024 * 1024
        private const val MAX_RENDER_WIDTH = 2304
        private const val MAX_RENDER_HEIGHT = 4096
    }
}
