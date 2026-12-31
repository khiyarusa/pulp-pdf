package dev.pumpkinlabs.pulp

import android.content.Intent
import androidx.activity.ComponentActivity
import androidx.lifecycle.lifecycleScope
import dev.pumpkinlabs.pulp.core.common.EvidenceFlags
import dev.pumpkinlabs.pulp.core.data.AppLanguage
import dev.pumpkinlabs.pulp.core.data.PulpGraph
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Debug-only hooks used by the CI evidence job to capture real screenshots on a clean emulator:
 * seed the bundled sample PDFs through the real import path and preselect the UI language.
 * This object does not exist in release builds (see src/release).
 */
object DebugEvidence {
    fun applyLaunchExtras(activity: ComponentActivity, intent: Intent?) {
        if (intent == null) return
        val language = intent.getStringExtra("pulp.debug.lang")
        val seed = intent.getBooleanExtra("pulp.debug.seed", false)
        EvidenceFlags.pinReaderChrome = intent.getBooleanExtra("pulp.debug.pinChrome", false)
        if (language == null && !seed) return
        val graph = PulpGraph.get(activity)
        activity.lifecycleScope.launch {
            if (language != null) {
                graph.settings.setLanguage(AppLanguage.fromTag(language))
            }
            if (seed) {
                val names = withContext(Dispatchers.IO) {
                    runCatching { activity.assets.list("samples")?.sorted().orEmpty() }.getOrDefault(emptyList())
                }
                for (name in names) {
                    val bytes = withContext(Dispatchers.IO) {
                        runCatching { activity.assets.open("samples/$name").use { it.readBytes() } }.getOrNull()
                    } ?: continue
                    graph.store.importFromBytes(name, bytes)
                }
            }
        }
    }
}
