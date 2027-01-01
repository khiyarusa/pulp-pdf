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
        val graph = PulpGraph.get(this)
        Thread({
            runCatching {
                graph.database.openHelper.writableDatabase
                kotlinx.coroutines.runBlocking { graph.store.observeActive().first() }
            }
        }, "pulp-library-warmup").apply {
            priority = Thread.NORM_PRIORITY - 1
            isDaemon = true
        }.start()
    }
}
