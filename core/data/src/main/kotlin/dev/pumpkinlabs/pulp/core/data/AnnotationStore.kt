package dev.pumpkinlabs.pulp.core.data

import android.content.Context
import androidx.room.withTransaction
import dev.pumpkinlabs.pulp.core.data.db.AnnotationEntity
import dev.pumpkinlabs.pulp.core.data.db.PulpDatabase
import dev.pumpkinlabs.pulp.core.data.util.FileUtils
import dev.pumpkinlabs.pulp.core.rust.AnnotationRecord
import dev.pumpkinlabs.pulp.core.rust.PulpCore
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File
import java.io.IOException
import java.util.UUID

/**
 * Durable annotation persistence on top of the Rust codec.
 *
 * Payload files live in the same `filesDir/annotations` layout as 0.6 so existing PLPA v1
 * payloads keep working. New payloads are written as PLPA v2 by the Rust core, checksummed with
 * SHA-256 in the row, and written atomically (temp file → fsync → rename) before the Room row is
 * updated. Rows whose payload is missing, truncated or corrupt are reported, never silently
 * deleted.
 */
class AnnotationStore(context: Context, private val database: PulpDatabase) {
    private val baseDir = File(context.filesDir, "annotations")
    private val writeMutex = Mutex()

    data class LoadResult(
        val annotations: List<AnnotationRecord>,
        val corruptCount: Int,
    )

    suspend fun loadForDocument(documentId: String): LoadResult = withContext(Dispatchers.IO) {
        writeMutex.withLock {
            val entities = database.annotationDao().getForDocument(documentId)
            val annotations = ArrayList<AnnotationRecord>(entities.size)
            var corrupt = 0
            for (entity in entities) {
                val record = readEntity(entity)
                if (record == null) corrupt++ else annotations.add(record)
            }
            LoadResult(annotations.sortedWith(compareBy({ it.pageIndex }, { it.zIndex }, { it.createdAt })), corrupt)
        }
    }

    private fun readEntity(entity: AnnotationEntity): AnnotationRecord? {
        val file = FileUtils.safeResolve(baseDir, entity.payloadFile) ?: return null
        if (!file.exists() || file.length() > MAX_PAYLOAD_BYTES) return null
        return try {
            val bytes = file.readBytes()
            if (sha256Hex(bytes) != entity.payloadSha256) return null
            val record = PulpCore.decodeAnnotation(bytes)
            if (record.id != entity.id || record.documentId != entity.documentId) null else record
        } catch (_: Exception) {
            null
        }
    }

    /** Encodes and persists [record]; returns false when encoding or storage failed. */
    suspend fun save(record: AnnotationRecord): Boolean = withContext(Dispatchers.IO) {
        writeMutex.withLock {
            val bytes = try {
                PulpCore.encodeAnnotation(record)
            } catch (_: Exception) {
                return@withLock false
            }
            val folder = sha256Hex(record.documentId).take(32)
            val stamp = UUID.randomUUID().toString().take(8)
            val relative = "$folder/a_${sha256Hex(record.id).take(32)}-$stamp-0.plp"
            val target = FileUtils.safeResolve(baseDir, relative) ?: return@withLock false
            val bounds = PulpCore.annotationBounds(record.points, record.rects)
            val entity = AnnotationEntity(
                id = record.id,
                documentId = record.documentId,
                pageIndex = record.pageIndex,
                type = TYPE_NAMES.getOrElse(record.typeOrdinal) { "INK" },
                text = record.text.take(20_000),
                colorArgb = record.style.colorArgb,
                boundsLeft = bounds.left,
                boundsTop = bounds.top,
                boundsRight = bounds.right,
                boundsBottom = bounds.bottom,
                zIndex = record.zIndex,
                payloadFile = relative,
                payloadSha256 = sha256Hex(bytes),
                byteSize = bytes.size.toLong(),
                createdAt = record.createdAt,
                updatedAt = record.updatedAt,
            )
            val previous = database.annotationDao().get(record.id)
            try {
                FileUtils.atomicWrite(target, bytes, fsync = true)
                database.withTransaction { database.annotationDao().upsert(entity) }
            } catch (_: Exception) {
                runCatching { target.delete() }
                return@withLock false
            }
            if (previous != null && previous.payloadFile != relative) {
                FileUtils.safeResolve(baseDir, previous.payloadFile)?.let { runCatching { it.delete() } }
            }
            true
        }
    }

    suspend fun delete(id: String) = withContext(Dispatchers.IO) {
        writeMutex.withLock {
            val entity = database.annotationDao().get(id) ?: return@withLock
            database.annotationDao().deleteIds(listOf(id))
            FileUtils.safeResolve(baseDir, entity.payloadFile)?.let { runCatching { it.delete() } }
        }
    }

    suspend fun deleteForDocument(documentId: String) = withContext(Dispatchers.IO) {
        writeMutex.withLock {
            database.annotationDao().deleteForDocument(documentId)
            FileUtils.safeResolve(baseDir, sha256Hex(documentId).take(32))?.let { runCatching { it.deleteRecursively() } }
        }
    }

    companion object {
        private const val MAX_PAYLOAD_BYTES = 64L * 1024L * 1024L

        /** `AnnotationType` ordinals from the 0.6 model (kept stable for migration). */
        val TYPE_NAMES = listOf(
            "INK", "HIGHLIGHT_TEXT", "HIGHLIGHT_FREEFORM", "SPRAY", "LINE", "ARROW", "RECTANGLE",
            "ROUNDED_RECTANGLE", "CIRCLE", "ELLIPSE", "TRIANGLE", "POLYGON", "STICKY_NOTE",
            "TEXT_BOX", "IMAGE", "SIGNATURE", "STAMP",
        )
    }
}
