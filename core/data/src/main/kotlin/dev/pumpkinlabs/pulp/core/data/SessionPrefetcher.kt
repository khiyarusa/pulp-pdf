package dev.pumpkinlabs.pulp.core.data

import android.os.SystemClock
import android.util.Log
import dev.pumpkinlabs.pulp.core.common.model.DocumentSummary
import dev.pumpkinlabs.pulp.core.pdf.engine.PdfEngine
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * Starts opening a document the moment it is tapped in the library so the native PDF open overlaps
 * the library→reader transition. Only one session is kept warm; stale sessions are closed.
 */
class SessionPrefetcher(
    private val store: PulpStore,
    private val engine: PdfEngine,
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    private class Entry(val documentId: String, val startedAt: Long, val deferred: Deferred<OpenOutcome>)

    private var current: Entry? = null

    @Synchronized
    fun prefetch(document: DocumentSummary) {
        if (current?.documentId == document.id) return
        current?.let { old ->
            scope.launch { closeIfOpened(old.deferred) }
        }
        val deferred = scope.async { store.openSession(document, null) }
        current = Entry(document.id, SystemClock.uptimeMillis(), deferred)
        Log.i("PulpOpen", "prefetch_started_ms=${SystemClock.uptimeMillis() - android.os.Process.getStartUptimeMillis()}")
        // If the reader never picks the session up (e.g. a retained reader screen), close it.
        scope.launch {
            delay(MAX_AGE_MS)
            expire(document.id, deferred)
        }
    }

    @Synchronized
    private fun expire(documentId: String, deferred: Deferred<OpenOutcome>) {
        val entry = current ?: return
        if (entry.documentId == documentId && entry.deferred === deferred) {
            current = null
            scope.launch { closeIfOpened(deferred) }
        }
    }

    /** Hands the prefetched open to the reader view model, if it is for this document and fresh. */
    @Synchronized
    fun take(documentId: String): Deferred<OpenOutcome>? {
        val entry = current ?: return null
        if (entry.documentId != documentId) return null
        current = null
        if (SystemClock.uptimeMillis() - entry.startedAt > MAX_AGE_MS) {
            scope.launch { closeIfOpened(entry.deferred) }
            return null
        }
        return entry.deferred
    }

    private suspend fun closeIfOpened(deferred: Deferred<OpenOutcome>) {
        val outcome = runCatching { deferred.await() }.getOrNull()
        if (outcome is OpenOutcome.Opened) {
            runCatching { outcome.session.close() }
        }
    }

    companion object {
        private const val MAX_AGE_MS = 15_000L
    }
}
