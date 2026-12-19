package dev.pumpkinlabs.pulp.feature.reader.render

import android.app.ActivityManager
import android.content.ComponentCallbacks2
import android.content.Context
import android.content.res.Configuration
import android.graphics.Bitmap
import android.util.LruCache
import dev.pumpkinlabs.pulp.core.common.reader.DetailTarget
import dev.pumpkinlabs.pulp.core.common.reader.LodDirectory
import dev.pumpkinlabs.pulp.core.common.reader.PageRenderConfig
import dev.pumpkinlabs.pulp.core.common.reader.PageRenderPlanner
import dev.pumpkinlabs.pulp.core.common.reader.PixelSize
import dev.pumpkinlabs.pulp.core.common.reader.RenderKeys
import dev.pumpkinlabs.pulp.core.common.reader.RenderTier
import dev.pumpkinlabs.pulp.core.common.reader.TileSpec
import dev.pumpkinlabs.pulp.core.pdf.engine.PdfSession
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlin.math.sqrt

/**
 * Generation-scoped, memory-aware bitmap cache and asynchronous render scheduler.
 *
 * Guarantees:
 *  - The view always draws the best previously cached bitmap (exact bucket -> larger full bucket ->
 *    smaller full bucket -> preview) while a sharper bucket renders. A zoom change never clears a
 *    page just because a new resolution is requested.
 *  - Cache keys include generation, page, pixel dimensions, page-point clip bounds and rotation.
 *  - Job bookkeeping is identity-based; a stale job can never remove/replace a newer job's entry.
 *  - Results are only committed if their generation/session still matches and the key is still active.
 *  - Cancellation/OOM/native failures back off exponentially instead of retrying every frame; a
 *    failed tile leaves the page preview/full fallback visible.
 *  - `release()`/`load()` can be called repeatedly: a detached view that is reattached gets a fresh
 *    coroutine scope and generation instead of remaining permanently blank.
 */
class PageRenderManager(context: Context) : ComponentCallbacks2 {
    private val appContext = context.applicationContext

    private val memoryClassMb = (appContext.getSystemService(Context.ACTIVITY_SERVICE) as? ActivityManager)?.memoryClass ?: 128
    // Give the tile cache enough headroom to keep every visible high-zoom tile resident at once;
    // an undersized tile cache causes LRU thrashing during zoom and leaves blurry/missing tiles.
    private val totalCacheBytes: Int = (memoryClassMb * 1024L * 1024L * 0.30f).toInt().coerceIn(24 * 1024 * 1024, 96 * 1024 * 1024)
    private val pageCacheMax: Int = (totalCacheBytes * 0.32f).toInt().coerceAtLeast(8 * 1024 * 1024)
    private val tileCacheMax: Int = (totalCacheBytes - pageCacheMax).coerceAtLeast(8 * 1024 * 1024)
    private val perPageBudgetPx: Int = ((pageCacheMax / 3) / 4).coerceIn(900_000, 4_000_000)

    private val maxTileEdge: Int = sqrt((tileCacheMax / 3).coerceAtLeast(256 * 256 * 4).toDouble() / 4.0).toInt()
    private val tileLadder: List<Int> = listOf(
        128, 160, 192, 224, 256, 320, 384, 448, 512, 640, 768, 896, 1024, 1280, 1536,
    )
        .filter { it <= maxTileEdge }
        .ifEmpty { listOf(256, 320, 384) }
    val config: PageRenderConfig = PageRenderConfig(tilePixelLadder = tileLadder)

    private val directory = LodDirectory()

    private val pageCache = object : LruCache<String, Bitmap>(pageCacheMax) {
        override fun sizeOf(key: String, value: Bitmap): Int = value.byteCount.coerceAtLeast(1)
        override fun entryRemoved(evicted: Boolean, key: String, oldValue: Bitmap, newValue: Bitmap?) {
            if (newValue == null) directory.remove(key)
        }
    }
    private val tileCache = object : LruCache<String, Bitmap>(tileCacheMax) {
        override fun sizeOf(key: String, value: Bitmap): Int = value.byteCount.coerceAtLeast(1)
    }

    private var scope = createScope()
    private val jobs = HashMap<String, Job>()
    private var activeKeys: Set<String> = emptySet()
    private val failures = HashMap<String, Failure>()
    private val rotations = HashMap<Int, Int>()
    private val rotationJobs = HashSet<Int>()
    private var session: PdfSession? = null
    private var readyCallback: (() -> Unit)? = null
    private var released = false
    private var callbacksRegistered = false
    private var generationCounter = 0L
    private var generation = 0L

    private data class Failure(val attempts: Int, val retryAt: Long)

    init {
        registerCallbacks()
    }

    private fun createScope(): CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    private fun registerCallbacks() {
        if (!callbacksRegistered) {
            runCatching { appContext.registerComponentCallbacks(this) }
            callbacksRegistered = true
        }
    }

    private fun unregisterCallbacks() {
        if (callbacksRegistered) {
            runCatching { appContext.unregisterComponentCallbacks(this) }
            callbacksRegistered = false
        }
    }

    // ---------------------------------------------------------------------------------------
    // Lifecycle / generation
    // ---------------------------------------------------------------------------------------

    fun load(newSession: PdfSession?, onReady: () -> Unit) {
        cancelAllJobs()
        scope.cancel()
        scope = createScope()
        released = false
        registerCallbacks()
        pageCache.evictAll()
        tileCache.evictAll()
        directory.clear()
        rotations.clear()
        rotationJobs.clear()
        failures.clear()
        activeKeys = emptySet()
        session = newSession
        readyCallback = onReady
        generation = ++generationCounter
        if (newSession != null) onReady()
    }

    private fun bumpGeneration() {
        cancelAllJobs()
        pageCache.evictAll()
        tileCache.evictAll()
        directory.clear()
        failures.clear()
        rotationJobs.clear()
        activeKeys = emptySet()
        generation = ++generationCounter
    }

    fun clearAll() {
        if (released) return
        bumpGeneration()
        readyCallback?.invoke()
    }

    fun release() {
        released = true
        cancelAllJobs()
        pageCache.evictAll()
        tileCache.evictAll()
        directory.clear()
        failures.clear()
        rotationJobs.clear()
        rotations.clear()
        scope.cancel()
        unregisterCallbacks()
        session = null
        readyCallback = null
        activeKeys = emptySet()
    }

    val memoryBudgetBytes: Int get() = totalCacheBytes
    val perPagePixelBudget: Int get() = perPageBudgetPx

    // ---------------------------------------------------------------------------------------
    // Lazy per-page metadata (no eager all-page scan)
    // ---------------------------------------------------------------------------------------

    /** Returns the intrinsic PDF page rotation once loaded, or null while still pending. */
    fun rotationFor(pageIndex: Int): Int? = rotations[pageIndex]

    fun requestRotation(pageIndex: Int) {
        val s = session ?: return
        if (released || rotations.containsKey(pageIndex) || pageIndex in rotationJobs) return
        val gen = generation
        rotationJobs.add(pageIndex)
        scope.launch {
            try {
                val r = s.pageRotation(pageIndex)
                if (!released && session === s && gen == generation) {
                    rotations[pageIndex] = r.coerceIn(0, 3)
                    readyCallback?.invoke()
                }
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                if (!released && session === s && gen == generation) {
                    // Treat metadata failure as unrotated; tile requests still validate against the
                    // engine and back off if rendering fails.
                    rotations[pageIndex] = 0
                }
            } finally {
                if (gen == generation) rotationJobs.remove(pageIndex)
            }
        }
    }

    // ---------------------------------------------------------------------------------------
    // Planner facade
    // ---------------------------------------------------------------------------------------

    fun previewSize(baseWidthPt: Float, baseHeightPt: Float): PixelSize =
        PageRenderPlanner.previewSize(baseWidthPt, baseHeightPt, config)

    fun detailTarget(
        desiredWidthPx: Float,
        desiredHeightPx: Float,
        baseWidthPt: Float,
        baseHeightPt: Float,
    ): DetailTarget = PageRenderPlanner.detailTarget(
        desiredWidthPx, desiredHeightPx, baseWidthPt, baseHeightPt, perPageBudgetPx, config,
    )

    fun tileGrid(baseWidthPt: Float, baseHeightPt: Float, pixelsPerPoint: Float) =
        PageRenderPlanner.tileGrid(baseWidthPt, baseHeightPt, pixelsPerPoint, config)

    // ---------------------------------------------------------------------------------------
    // Cache resolution
    // ---------------------------------------------------------------------------------------

    data class ResolvedBitmap(
        val bitmap: Bitmap?,
        val entry: LodDirectory.Entry?,
        val needsTarget: Boolean,
    )

    /** Chooses the best cached bitmap without ever requiring an exact target bucket to exist. */
    fun resolve(pageIndex: Int, targetWidthPx: Int, targetHeightPx: Int): ResolvedBitmap {
        var resolution = directory.resolve(pageIndex, targetWidthPx, targetHeightPx)
        var guard = 0
        while (resolution.entry != null && pageCache.get(resolution.entry!!.key) == null && guard++ < 4) {
            directory.remove(resolution.entry!!.key)
            resolution = directory.resolve(pageIndex, targetWidthPx, targetHeightPx)
        }
        if (resolution.entry == null) return ResolvedBitmap(null, null, needsTarget = true)
        val bitmap = pageCache.get(resolution.entry!!.key)
        if (bitmap == null) {
            directory.remove(resolution.entry!!.key)
            return ResolvedBitmap(null, null, needsTarget = true)
        }
        return ResolvedBitmap(bitmap, resolution.entry, resolution.needsTarget)
    }

    fun getTile(key: String): Bitmap? = tileCache.get(key)

    fun tileKey(pageIndex: Int, tile: TileSpec): String = RenderKeys.tile(
        generation = generation,
        pageIndex = pageIndex,
        column = tile.column,
        row = tile.row,
        clipLeftPt = tile.pageClipLeft,
        clipTopPt = tile.pageClipTop,
        clipRightPt = tile.pageClipRight,
        clipBottomPt = tile.pageClipBottom,
        pixelWidth = tile.pixelWidth,
        pixelHeight = tile.pixelHeight,
        rotationQuarterTurns = 0,
    )

    fun previewKey(pageIndex: Int, size: PixelSize): String = RenderKeys.preview(generation, pageIndex, size)
    fun fullKey(pageIndex: Int, size: PixelSize): String = RenderKeys.full(generation, pageIndex, size)

    // ---------------------------------------------------------------------------------------
    // Requests
    // ---------------------------------------------------------------------------------------

    fun ensurePreview(pageIndex: Int, baseWidthPt: Float, baseHeightPt: Float): String {
        val size = previewSize(baseWidthPt, baseHeightPt)
        val key = previewKey(pageIndex, size)
        if (released || pageCache.get(key) != null) return key
        requestPageRender(
            key = key,
            pageIndex = pageIndex,
            size = size,
            tier = RenderTier.PREVIEW,
        )
        return key
    }

    fun ensureFullPage(pageIndex: Int, size: PixelSize): String {
        val key = fullKey(pageIndex, size)
        if (released || pageCache.get(key) != null) return key
        requestPageRender(
            key = key,
            pageIndex = pageIndex,
            size = size,
            tier = RenderTier.FULL,
        )
        return key
    }

    fun ensureTile(pageIndex: Int, tile: TileSpec): String {
        val key = tileKey(pageIndex, tile)
        if (released || tileCache.get(key) != null) return key
        val s = session ?: return key
        if (isBackingOff(key) || jobs.containsKey(key)) return key
        val gen = generation
        val job = scope.launch(start = CoroutineStart.LAZY) {
            val self = kotlin.coroutines.coroutineContext[Job]
            try {
                if (released || session !== s || gen != generation) return@launch
                val bmp = s.renderTile(
                    pageIndex,
                    tile.pageClipLeft,
                    tile.pageClipTop,
                    tile.pageClipRight,
                    tile.pageClipBottom,
                    tile.pixelWidth,
                    tile.pixelHeight,
                )
                if (bmp == null) {
                    markFailure(key)
                } else if (released || session !== s || gen != generation || !activeKeys.contains(key)) {
                    if (!bmp.isRecycled) bmp.recycle()
                } else {
                    failures.remove(key)
                    tileCache.put(key, bmp)
                    if (!released) readyCallback?.invoke()
                }
            } catch (e: CancellationException) {
                throw e
            } catch (_: Throwable) {
                markFailure(key)
            } finally {
                if (jobs[key] === self) jobs.remove(key)
            }
        }
        jobs[key] = job
        job.start()
        return key
    }

    /**
     * Called after the frame's ensure* calls with the keys the current frame actually needs.
     * Cancels jobs for pages/tiles that scrolled out or were superseded by a new zoom bucket.
     */
    fun commitActive(keys: Set<String>) {
        activeKeys = keys
        if (jobs.isEmpty()) return
        val stale = jobs.keys.filter { it !in keys }
        for (key in stale) {
            jobs.remove(key)?.cancel()
        }
    }

    private fun requestPageRender(key: String, pageIndex: Int, size: PixelSize, tier: RenderTier) {
        if (released || jobs.containsKey(key) || isBackingOff(key)) return
        val s = session ?: return
        if (size.pixels > MAX_PAGE_RENDER_PIXELS) return
        val gen = generation
        val job = scope.launch(start = CoroutineStart.LAZY) {
            val self = kotlin.coroutines.coroutineContext[Job]
            try {
                if (released || session !== s || gen != generation) return@launch
                val bmp = s.renderPage(pageIndex, size.width, size.height)
                if (bmp == null) {
                    markFailure(key)
                } else if (released || session !== s || gen != generation || !activeKeys.contains(key)) {
                    if (!bmp.isRecycled) bmp.recycle()
                } else {
                    failures.remove(key)
                    pageCache.put(key, bmp)
                    directory.record(
                        LodDirectory.Entry(
                            key = key,
                            pageIndex = pageIndex,
                            widthPx = size.width,
                            heightPx = size.height,
                            tier = tier,
                        ),
                    )
                    if (!released) readyCallback?.invoke()
                }
            } catch (e: CancellationException) {
                throw e
            } catch (_: Throwable) {
                markFailure(key)
            } finally {
                if (jobs[key] === self) jobs.remove(key)
            }
        }
        jobs[key] = job
        job.start()
    }

    private fun isBackingOff(key: String): Boolean {
        val f = failures[key] ?: return false
        return SystemClockNow() < f.retryAt
    }

    private fun markFailure(key: String) {
        val previous = failures[key]?.attempts ?: 0
        val attempts = (previous + 1).coerceAtMost(5)
        val delayMs = (750L shl (attempts - 1)).coerceAtMost(8_000L)
        failures[key] = Failure(attempts, SystemClockNow() + delayMs)
        if (released) return
        val gen = generation
        scope.launch {
            delay(delayMs)
            if (!released && gen == generation && failures[key]?.attempts == attempts) {
                failures.remove(key)
                if (activeKeys.contains(key)) readyCallback?.invoke()
            }
        }
    }

    private fun SystemClockNow(): Long = System.currentTimeMillis()

    private fun cancelAllJobs() {
        jobs.values.forEach { it.cancel() }
        jobs.clear()
        activeKeys = emptySet()
    }

    // ---------------------------------------------------------------------------------------
    // Memory pressure
    // ---------------------------------------------------------------------------------------

    override fun onTrimMemory(level: Int) {
        if (released) return
        when {
            level >= ComponentCallbacks2.TRIM_MEMORY_COMPLETE -> {
                cancelAllJobs()
                tileCache.evictAll()
                pageCache.evictAll()
                directory.clear()
                failures.clear()
            }
            level >= ComponentCallbacks2.TRIM_MEMORY_MODERATE -> {
                cancelAllJobs()
                tileCache.evictAll()
                pageCache.trimToSize((pageCacheMax * 0.4f).toInt())
            }
            level >= ComponentCallbacks2.TRIM_MEMORY_BACKGROUND || level == ComponentCallbacks2.TRIM_MEMORY_UI_HIDDEN -> {
                // Preserve recent page previews/full buckets in case the app resumes quickly, but
                // cancel background work and drop the largest tile cache.
                cancelAllJobs()
                tileCache.evictAll()
                pageCache.trimToSize((pageCacheMax * 0.65f).toInt())
            }
            level >= ComponentCallbacks2.TRIM_MEMORY_RUNNING_CRITICAL -> {
                tileCache.evictAll()
                pageCache.trimToSize((pageCacheMax * 0.3f).toInt())
            }
            level >= ComponentCallbacks2.TRIM_MEMORY_RUNNING_LOW -> {
                tileCache.trimToSize((tileCacheMax * 0.5f).toInt())
            }
        }
        readyCallback?.invoke()
    }

    override fun onLowMemory() {
        if (released) return
        tileCache.evictAll()
        pageCache.trimToSize((pageCacheMax * 0.3f).toInt())
        readyCallback?.invoke()
    }

    override fun onConfigurationChanged(newConfig: Configuration) = Unit

    companion object {
        private const val MAX_PAGE_RENDER_PIXELS = 24_000_000L
    }
}

object PdfRenderLimits {
    const val MAX_PIXELS: Long = 24_000_000L
}
