package dev.pumpkinlabs.pulp.feature.reader.render

import android.app.ActivityManager
import android.content.ComponentCallbacks2
import android.content.Context
import android.content.res.Configuration
import android.graphics.Bitmap
import android.util.LruCache
import dev.pumpkinlabs.pulp.core.common.reader.TileSpec
import dev.pumpkinlabs.pulp.core.pdf.engine.PdfSession
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlin.math.ceil
import kotlin.math.roundToInt
import kotlin.math.sqrt

/**
 * Bounded, memory-class-aware bitmap cache and asynchronous render scheduler. Full pages are
 * rendered at quantized resolution buckets; when the viewport zoom exceeds the per-page pixel
 * budget, a low-resolution page preview is shown and visible high-resolution tiles refine it.
 * Jobs for pages/tiles that are no longer requested are cancelled. Bitmaps are never recycled from
 * inside the cache eviction callback (a bitmap may still be referenced by an in-flight draw).
 */
class PageRenderManager(context: Context) : ComponentCallbacks2 {
    private val appContext = context.applicationContext
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var session: PdfSession? = null
    private val pageRotations = HashMap<Int, Int>()

    private val memoryClassMb = (appContext.getSystemService(Context.ACTIVITY_SERVICE) as? ActivityManager)?.memoryClass ?: 128
    private val maxCacheBytes: Int = (memoryClassMb * 1024L * 1024L * 0.24f).toInt().coerceIn(16 * 1024 * 1024, 96 * 1024 * 1024)
    private val perPageBudgetPx: Int = (maxCacheBytes / 10L).coerceIn(1_200_000L, 6_000_000L).toInt()

    private val pageCache = object : LruCache<String, Bitmap>(maxCacheBytes) {
        override fun sizeOf(key: String, value: Bitmap): Int = value.byteCount.coerceAtLeast(1)
    }
    private val tileCache = object : LruCache<String, Bitmap>((maxCacheBytes * 0.6f).toInt().coerceAtLeast(8 * 1024 * 1024)) {
        override fun sizeOf(key: String, value: Bitmap): Int = value.byteCount.coerceAtLeast(1)
    }

    private val jobs = HashMap<String, Job>()
    private var activeKeys: Set<String> = emptySet()
    private var readyCallback: (() -> Unit)? = null
    private var released = false

    init {
        runCatching { appContext.registerComponentCallbacks(this) }
    }

    fun load(newSession: PdfSession?, onReady: () -> Unit) {
        cancelAllJobs()
        pageCache.evictAll()
        tileCache.evictAll()
        pageRotations.clear()
        session = newSession
        readyCallback = onReady
        if (newSession != null) {
            scope.launch {
                for (i in 0 until newSession.pageCount) {
                    val r = runCatching { newSession.pageRotation(i) }.getOrDefault(0)
                    pageRotations[i] = r
                }
                if (!released && session === newSession) onReady()
            }
        }
    }

    val memoryBudgetBytes: Int get() = maxCacheBytes
    val perPagePixelBudget: Int get() = perPageBudgetPx

    fun rotationFor(pageIndex: Int): Int = pageRotations[pageIndex] ?: 0
    fun rotationsReady(pageIndex: Int): Boolean = pageRotations.containsKey(pageIndex)

    /** Quantized full-page dimensions for the desired on-screen size. */
    fun fullPageDimensions(desiredW: Float, desiredH: Float, baseW: Float, baseH: Float, allowOverBudget: Boolean): Pair<Int, Int> {
        val maxDim = 4096f
        var w = desiredW.coerceAtLeast(64f)
        var h = w * (baseH / baseW).coerceAtLeast(0.01f)
        val area = w * h
        if (!allowOverBudget && area > perPageBudgetPx) {
            val k = sqrt(perPageBudgetPx / area)
            w *= k
            h *= k
        }
        val longSide = maxOf(w, h)
        if (longSide > maxDim) {
            val k = maxDim / longSide
            w *= k
            h *= k
        }
        val qw = (ceil(w / 32f) * 32f).roundToInt().coerceAtLeast(32)
        val qh = (qw * (baseH / baseW)).roundToInt().coerceAtLeast(32)
        // Keep aspect ratio by deriving height from width; ensure under engine limits.
        if (qw.toLong() * qh.toLong() > 24_000_000L) {
            val k = sqrt(24_000_000.0 / (qw.toDouble() * qh))
            val rw = (qw * k).toInt().coerceAtLeast(32)
            return rw to (rw * (baseH / baseW)).roundToInt().coerceAtLeast(32)
        }
        return qw to qh
    }

    fun fullKey(pageIndex: Int, w: Int, h: Int) = "f:$pageIndex:$w:$h"

    fun getFullPage(pageIndex: Int, w: Int, h: Int): Bitmap? = pageCache.get(fullKey(pageIndex, w, h))

    fun ensureFullPage(pageIndex: Int, w: Int, h: Int, allowOverBudget: Boolean = false) {
        val key = fullKey(pageIndex, w, h)
        if (pageCache.get(key) != null || jobs.containsKey(key)) return
        val s = session ?: return
        if (w.toLong() * h.toLong() > PdfRenderLimits.MAX_PIXELS) return
        val job = scope.launch {
            try {
                val bmp = s.renderPage(pageIndex, w, h)
                if (bmp != null) {
                    if (released || session !== s) bmp.recycle() else pageCache.put(key, bmp)
                }
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
            } catch (_: OutOfMemoryError) {
            } finally {
                jobs.remove(key)
                if (!released && activeKeys.contains(key)) readyCallback?.invoke()
            }
        }
        jobs[key] = job
    }

    fun tileKey(pageIndex: Int, tile: TileSpec): String =
        "t:$pageIndex:${tile.column}:${tile.row}:${"%.2f".format(tile.pageClipLeft)}:${"%.2f".format(tile.pageClipTop)}:${tile.pixelWidth}:${tile.pixelHeight}"

    fun getTile(pageIndex: Int, tile: TileSpec): Bitmap? = tileCache.get(tileKey(pageIndex, tile))

    fun ensureTile(pageIndex: Int, tile: TileSpec) {
        val key = tileKey(pageIndex, tile)
        if (tileCache.get(key) != null || jobs.containsKey(key)) return
        val s = session ?: return
        val job = scope.launch {
            try {
                val bmp = s.renderTile(
                    pageIndex, tile.pageClipLeft, tile.pageClipTop, tile.pageClipRight, tile.pageClipBottom,
                    tile.pixelWidth, tile.pixelHeight,
                )
                if (bmp != null) {
                    if (released || session !== s) bmp.recycle() else tileCache.put(key, bmp)
                }
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
            } catch (_: OutOfMemoryError) {
            } finally {
                jobs.remove(key)
                if (!released && activeKeys.contains(key)) readyCallback?.invoke()
            }
        }
        jobs[key] = job
    }

    /**
     * Declares the set of render keys needed for the current frame. Must be called after the
     * frame's ensure* calls; cancels jobs that are no longer needed.
     */
    fun commitActive(keys: Set<String>) {
        activeKeys = keys
        val stale = jobs.keys.filter { it !in keys }
        for (key in stale) {
            jobs.remove(key)?.cancel()
        }
    }

    private fun cancelAllJobs() {
        jobs.values.forEach { it.cancel() }
        jobs.clear()
        activeKeys = emptySet()
    }

    fun clearAll() {
        pageCache.evictAll()
        tileCache.evictAll()
        readyCallback?.invoke()
    }

    fun release() {
        released = true
        cancelAllJobs()
        pageCache.evictAll()
        tileCache.evictAll()
        scope.cancel()
        runCatching { appContext.unregisterComponentCallbacks(this) }
        session = null
        readyCallback = null
    }

    override fun onTrimMemory(level: Int) {
        when {
            level >= ComponentCallbacks2.TRIM_MEMORY_COMPLETE || level >= ComponentCallbacks2.TRIM_MEMORY_UI_HIDDEN -> {
                tileCache.evictAll()
                pageCache.evictAll()
            }
            level >= ComponentCallbacks2.TRIM_MEMORY_MODERATE -> {
                tileCache.trimToSize(tileCache.maxSize() / 3)
                pageCache.trimToSize(pageCache.maxSize() / 2)
            }
            level >= ComponentCallbacks2.TRIM_MEMORY_RUNNING_LOW -> {
                tileCache.trimToSize(tileCache.maxSize() / 2)
            }
        }
        readyCallback?.invoke()
    }

    override fun onLowMemory() {
        tileCache.evictAll()
        pageCache.trimToSize(pageCache.maxSize() / 3)
        readyCallback?.invoke()
    }

    override fun onConfigurationChanged(newConfig: Configuration) = Unit
}

object PdfRenderLimits {
    const val MAX_PIXELS: Long = 24_000_000L
}
