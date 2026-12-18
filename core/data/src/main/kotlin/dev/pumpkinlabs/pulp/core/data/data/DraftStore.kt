package dev.pumpkinlabs.pulp.core.data.data

import android.content.Context
import dev.pumpkinlabs.pulp.core.common.annotation.AnnotationDraft
import dev.pumpkinlabs.pulp.core.common.annotation.AnnotationDraftCodec
import dev.pumpkinlabs.pulp.core.common.annotation.DraftCodecException
import dev.pumpkinlabs.pulp.core.common.backup.Hashing
import dev.pumpkinlabs.pulp.core.data.util.FileUtils
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File
import java.io.IOException

/**
 * Crash-recovery draft store. All operations are serialized by one mutex and every write uses a
 * unique temporary file created next to the target, so a slow writer can never truncate another
 * writer's temp file or overwrite a newer draft with a stale one. Reads reject oversized files
 * before allocating memory; IO errors are left distinguishable from format corruption.
 */
class DraftStore(context: Context) {
    private val dir = File(context.filesDir, "drafts")
    private val mutex = Mutex()

    private fun fileFor(documentId: String): File = File(dir, Hashing.sha256Hex(documentId).take(40) + ".pldraft")

    fun exists(documentId: String): Boolean = fileFor(documentId).exists()

    suspend fun save(draft: AnnotationDraft): Boolean = withContext(Dispatchers.IO) {
        mutex.withLock {
            try {
                val bytes = AnnotationDraftCodec.encode(draft)
                if (bytes.size > MAX_DRAFT_BYTES) return@withLock false
                FileUtils.atomicWrite(fileFor(draft.documentId), bytes, fsync = true)
                true
            } catch (e: Exception) {
                false
            } catch (e: OutOfMemoryError) {
                false
            }
        }
    }

    /**
     * Returns null when no draft exists. Throws [DraftCodecException] for a damaged/oversized
     * draft and lets [IOException] propagate so callers can retain the file on transient reads.
     */
    suspend fun load(documentId: String): AnnotationDraft? = withContext(Dispatchers.IO) {
        mutex.withLock {
            val file = fileFor(documentId)
            if (!file.exists()) return@withLock null
            if (!file.isFile) throw IOException("Draft path is not a regular file")
            if (file.length() > MAX_DRAFT_BYTES) throw DraftCodecException("Draft exceeds size limit")
            if (file.length() <= 0L) throw DraftCodecException("Draft file is empty")
            val bytes = file.readBytes()
            if (bytes.size > MAX_DRAFT_BYTES) throw DraftCodecException("Draft exceeds size limit")
            val draft = AnnotationDraftCodec.decode(bytes)
            if (draft.documentId != documentId) throw DraftCodecException("Draft belongs to another document")
            draft
        }
    }

    suspend fun delete(documentId: String) {
        withContext(Dispatchers.IO) {
            mutex.withLock {
                val file = fileFor(documentId)
                runCatching { file.delete() }
                runCatching { File(dir, file.name + ".corrupt").delete() }
            }
        }
    }

    /** Moves a corrupt draft aside (still encrypted-at-rest by app sandbox) instead of silently losing it. */
    suspend fun quarantineCorrupt(documentId: String): Boolean = withContext(Dispatchers.IO) {
        mutex.withLock {
            val file = fileFor(documentId)
            if (!file.exists()) return@withLock false
            val target = File(dir, file.name + ".corrupt")
            runCatching {
                if (target.exists()) target.delete()
                if (file.renameTo(target)) true else {
                    file.copyTo(target, overwrite = true)
                    file.delete()
                    true
                }
            }.getOrDefault(false)
        }
    }

    suspend fun listDraftFiles(): List<File> = withContext(Dispatchers.IO) {
        mutex.withLock {
            dir.listFiles()?.filter { it.extension == "pldraft" || it.name.endsWith(".pldraft.corrupt") } ?: emptyList()
        }
    }

    suspend fun deleteAll() {
        withContext(Dispatchers.IO) {
            mutex.withLock {
                dir.listFiles()?.forEach { runCatching { it.delete() } }
            }
        }
    }

    companion object {
        const val MAX_DRAFT_BYTES = 96 * 1024 * 1024
    }
}
