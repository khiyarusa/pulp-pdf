package dev.pumpkinlabs.pulp.core.data

import android.content.Context
import android.os.SystemClock
import dev.pumpkinlabs.pulp.core.common.model.DocumentSummary
import dev.pumpkinlabs.pulp.core.data.util.FileUtils
import dev.pumpkinlabs.pulp.core.rust.PulpCore
import dev.pumpkinlabs.pulp.core.rust.SearchHitRecord
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File
import java.util.concurrent.ConcurrentHashMap

/**
 * Full-text search index over the library. The index blob lives in the app's private files
 * directory, is owned by the Rust core (`index_upsert`/`index_search`) and is rebuilt lazily for
 * documents that have not been indexed yet, with a per-search time budget so typing stays fluid.
 */
class SearchIndex(
    appContext: Context,
    private val store: PulpStore,
) {
    private val indexFile = File(appContext.filesDir, "search-index.bin")
    private val metaFile = File(appContext.filesDir, "search-index.meta")
    private val mutex = Mutex()
    private var indexBytes: ByteArray? = null
    private var indexed: MutableMap<String, Long> = mutableMapOf()
    private val failed = ConcurrentHashMap.newKeySet<String>()

    /** Loads the persisted index blob and its stamp map once. */
    private fun ensureLoaded() {
        if (indexBytes != null) return
        val bytes = runCatching { indexFile.readBytes() }.getOrNull() ?: ByteArray(0)
        val meta = runCatching {
            metaFile.readLines().mapNotNull { line ->
                val parts = line.split('\t')
                if (parts.size == 2) parts[0] to (parts[1].toLongOrNull() ?: 0L) else null
            }.toMap().toMutableMap()
        }.getOrDefault(mutableMapOf())
        if (bytes.isNotEmpty() && PulpCore.indexDocCount(bytes) == 0) {
            indexBytes = ByteArray(0)
            indexed = mutableMapOf()
            return
        }
        indexBytes = bytes
        indexed = meta
    }

    private suspend fun persist() {
        val bytes = indexBytes ?: ByteArray(0)
        val meta = indexed.entries.joinToString("\n") { "${it.key}\t${it.value}" }
        withContext(Dispatchers.IO) {
            runCatching { FileUtils.atomicWrite(indexFile, bytes, fsync = true) }
            runCatching { FileUtils.atomicWrite(metaFile, meta.toByteArray(), fsync = false) }
        }
    }

    private fun stampFor(document: DocumentSummary): Long =
        document.sizeBytes * 31 + document.pageCount * 7 + document.title.hashCode()

    /** Indexes one document (replacing its previous text) when it is new or changed. */
    suspend fun indexDocument(document: DocumentSummary) = mutex.withLock {
        ensureLoaded()
        if (indexed[document.id] == stampFor(document)) return@withLock
        if (failed.contains(document.id)) return@withLock
        if (indexOne(document)) persist()
    }

    /** Drops a deleted document from the index. */
    suspend fun remove(documentId: String) = mutex.withLock {
        ensureLoaded()
        val current = indexBytes ?: ByteArray(0)
        val updated = PulpCore.indexRemove(current, documentId)
        if (updated != null) indexBytes = updated
        indexed.remove(documentId)
        failed.remove(documentId)
        persist()
    }

    /** Number of documents stored in the persisted index. */
    suspend fun indexedCount(): Int = mutex.withLock {
        ensureLoaded()
        indexed.size
    }

    /**
     * Searches the index for [query]. Documents from [documents] that are not indexed yet are
     * indexed first within a bounded budget so the first search still feels instant.
     */
    suspend fun search(
        query: String,
        documents: List<DocumentSummary>,
        limit: Int = 60,
    ): List<SearchHitRecord> = mutex.withLock {
        ensureLoaded()
        val trimmed = query.trim()
        if (trimmed.isEmpty()) return@withLock emptyList()
        val started = SystemClock.elapsedRealtime()
        var changed = false
        val ordered = documents.sortedBy { if (ReflowFormats.kindFor(it.mimeType) == DocumentKind.PDF) 1 else 0 }
        for (document in ordered) {
            if (indexed[document.id] == stampFor(document)) continue
            if (failed.contains(document.id)) continue
            if (SystemClock.elapsedRealtime() - started > INDEX_BUDGET_MS) break
            if (indexOne(document)) changed = true
        }
        if (changed) persist()
        val bytes = indexBytes ?: ByteArray(0)
        withContext(Dispatchers.Default) { PulpCore.indexSearch(bytes, trimmed, limit) }
    }

    private suspend fun indexOne(document: DocumentSummary): Boolean {
        val pages = try {
            extractPages(document)
        } catch (cancel: CancellationException) {
            throw cancel
        } catch (_: Throwable) {
            failed.add(document.id)
            return false
        }
        val updated = PulpCore.indexUpsert(indexBytes ?: ByteArray(0), document.id, document.title, pages)
        if (updated == null) {
            failed.add(document.id)
            return false
        }
        indexBytes = updated
        indexed[document.id] = stampFor(document)
        return true
    }

    private suspend fun extractPages(document: DocumentSummary): List<String> {
        val kind = ReflowFormats.kindFor(document.mimeType)
        val formatId = ReflowFormats.formatIdFor(document.mimeType)
        return when (kind) {
            DocumentKind.PDF -> extractPdfPages(document)
            DocumentKind.REFLOW -> {
                val bytes = store.readBytes(document) ?: return emptyList()
                val extracted = withContext(Dispatchers.Default) {
                    PulpCore.extractReflow(bytes, formatId, document.title)
                }
                val reflow = extracted.getOrNull() ?: return emptyList()
                reflow.chapters.map { chapter ->
                    val blocks = chapter.blocks.mapNotNull { block ->
                        block.text.takeIf { it.isNotBlank() }
                    }
                    (listOf(chapter.title) + blocks).filter { it.isNotBlank() }.joinToString(" ")
                }
            }
            DocumentKind.SHEET -> {
                val bytes = store.readBytes(document) ?: return emptyList()
                val extracted = withContext(Dispatchers.Default) {
                    PulpCore.extractSheet(bytes, formatId, document.title)
                }
                val sheets = extracted.getOrNull()?.sheets ?: return emptyList()
                sheets.map { sheet ->
                    (listOf(sheet.name) + sheet.rows.map { row -> row.joinToString(" ") })
                        .filter { it.isNotBlank() }
                        .joinToString(" ")
                }
            }
            DocumentKind.SLIDES -> {
                val bytes = store.readBytes(document) ?: return emptyList()
                val extracted = withContext(Dispatchers.Default) {
                    PulpCore.extractSlides(bytes, formatId, document.title)
                }
                val deck = extracted.getOrNull() ?: return emptyList()
                deck.slides.map { slide ->
                    (listOf(slide.title) + slide.blocks.map { it.text })
                        .filter { it.isNotBlank() }
                        .joinToString(" ")
                }
            }
            DocumentKind.SUBTITLE -> {
                val bytes = store.readBytes(document) ?: return emptyList()
                val track = withContext(Dispatchers.Default) {
                    PulpCore.parseSubtitle(bytes, formatId).getOrNull()
                } ?: return emptyList()
                listOf(track.cues.joinToString("\n") { it.text })
            }
            DocumentKind.CODE -> {
                val bytes = store.readBytes(document) ?: return emptyList()
                if (bytes.size > MAX_TEXT_BYTES) return emptyList()
                listOf(bytes.toString(Charsets.UTF_8).removePrefix("\uFEFF"))
            }
            DocumentKind.IMAGE, DocumentKind.COMIC, DocumentKind.ARCHIVE, DocumentKind.MEDIA -> emptyList()
        }
    }

    private suspend fun extractPdfPages(document: DocumentSummary): List<String> {
        val outcome = store.openSession(document)
        val opened = outcome as? OpenOutcome.Opened ?: return emptyList()
        val session = opened.session
        try {
            val count = session.pageCount.coerceAtMost(MAX_PDF_PAGES)
            val pages = ArrayList<String>(count)
            for (index in 0 until count) {
                pages.add(runCatching { session.extractText(index) }.getOrDefault(""))
            }
            return pages
        } finally {
            runCatching { session.close() }
        }
    }

    private companion object {
        /** Wall-clock budget for indexing unindexed documents inside one search call. */
        const val INDEX_BUDGET_MS = 1_200L
        /** Upper bound on pages extracted from one PDF for the index. */
        const val MAX_PDF_PAGES = 2_000
        /** Upper bound on text bytes read from a code/text document. */
        const val MAX_TEXT_BYTES = 2 * 1024 * 1024
    }
}
