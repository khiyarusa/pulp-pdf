package dev.pumpkinlabs.pulp

import android.app.Application
import dev.pumpkinlabs.pulp.core.data.PulpGraph
import kotlinx.coroutines.flow.first

/**
 * Pulp's application entry. The dependency graph, native PDFium and the Rust core are all
 * initialised lazily on first use so cold start stays light; Room is opened on a background
 * thread right away so the library's first query overlaps activity startup.
 */
class PulpApplication : Application() {
    override fun onCreate() {
        super.onCreate()
        val t0 = android.os.SystemClock.uptimeMillis()
        val graph = PulpGraph.get(this)
        val graphMs = android.os.SystemClock.uptimeMillis() - t0
        android.util.Log.i(
            "PulpStart",
            "app_oncreate_start_ms=${t0 - android.os.Process.getStartUptimeMillis()} graph_ms=$graphMs",
        )
        Thread({
            runCatching {
                graph.database.openHelper.writableDatabase
                kotlinx.coroutines.runBlocking { graph.store.observeActive().first() }
            }
            android.util.Log.i(
                "PulpStart",
                "warmup_done_ms=${android.os.SystemClock.uptimeMillis() - android.os.Process.getStartUptimeMillis()}",
            )
        }, "pulp-library-warmup").apply {
            priority = Thread.NORM_PRIORITY - 1
            isDaemon = true
        }.start()
    }
}
