package dev.pumpkinlabs.pulp.core.data.data

import android.content.Context
import dev.pumpkinlabs.pulp.core.common.annotation.AnnotationDraft
import dev.pumpkinlabs.pulp.core.common.annotation.AnnotationDraftCodec
import dev.pumpkinlabs.pulp.core.common.annotation.DraftCodecException
import dev.pumpkinlabs.pulp.core.common.backup.Hashing
import dev.pumpkinlabs.pulp.core.data.util.FileUtils
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

class DraftStore(context: Context) {
    private val dir = File(context.filesDir, "drafts")

    private fun fileFor(documentId: String): File = File(dir, Hashing.sha256Hex(documentId).take(40) + ".pldraft")

    fun exists(documentId: String): Boolean = fileFor(documentId).exists()

    suspend fun save(draft: AnnotationDraft): Boolean = withContext(Dispatchers.IO) {
        try {
            val bytes = AnnotationDraftCodec.encode(draft)
            FileUtils.atomicWrite(fileFor(draft.documentId), bytes, fsync = true)
            true
        } catch (e: Exception) {
            false
        }
    }

    /** Returns null when no draft exists. Throws [DraftCodecException] for a damaged draft. */
    suspend fun load(documentId: String): AnnotationDraft? = withContext(Dispatchers.IO) {
        val file = fileFor(documentId)
        if (!file.exists()) return@withContext null
        val bytes = file.readBytes()
        val draft = AnnotationDraftCodec.decode(bytes)
        if (draft.documentId != documentId) throw DraftCodecException("Draft belongs to another document")
        draft
    }

    suspend fun delete(documentId: String) = withContext(Dispatchers.IO) {
        runCatching { fileFor(documentId).delete() }
        Unit
    }

    suspend fun listDraftFiles(): List<File> = withContext(Dispatchers.IO) {
        dir.listFiles()?.filter { it.extension == "pldraft" } ?: emptyList()
    }

    suspend fun deleteAll() = withContext(Dispatchers.IO) {
        dir.listFiles()?.forEach { runCatching { it.delete() } }
        Unit
    }
}
