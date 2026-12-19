package dev.pumpkinlabs.pulp.core.data.data

import android.content.Context
import androidx.room.withTransaction
import dev.pumpkinlabs.pulp.core.common.annotation.AnnotationCodecException
import dev.pumpkinlabs.pulp.core.common.annotation.AnnotationMutation
import dev.pumpkinlabs.pulp.core.common.annotation.AnnotationPayloadCodec
import dev.pumpkinlabs.pulp.core.common.backup.Hashing
import dev.pumpkinlabs.pulp.core.common.model.Annotation
import dev.pumpkinlabs.pulp.core.common.model.AnnotationSummary
import dev.pumpkinlabs.pulp.core.data.db.AnnotationEntity
import dev.pumpkinlabs.pulp.core.data.db.PulpDatabase
import dev.pumpkinlabs.pulp.core.data.util.FileUtils
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.util.UUID

data class AnnotationLoadResult(
    val annotations: List<Annotation>,
    val corruptIds: List<String> = emptyList(),
)

data class AnnotationSaveReceipt(
    val savedAt: Long,
    val upsertedCount: Int,
    val removedCount: Int,
)

/**
 * Durable annotation persistence.
 *
 * Payloads are stored in separate checksummed files under filesDir/annotations. Every write is
 * versioned: a new payload file is fsynced and atomically renamed first, then the Room row is
 * updated in a transaction to reference it, and only afterwards is the old payload removed. A
 * crash at any point leaves either the old or the new complete annotation, never a torn write.
 */
class AnnotationStore(
    context: Context,
    private val database: PulpDatabase,
) {
    private val baseDir = File(context.filesDir, "annotations")
    private val writeMutex = Mutex()

    /** Runs a critical section under the store's write mutex (used for consistent backup snapshots). */
    suspend fun <T> withExclusive(block: suspend () -> T): T = writeMutex.withLock { block() }

    fun observeSummaries(documentId: String): Flow<List<AnnotationSummary>> =
        database.annotationDao().observeForDocument(documentId).map { list -> list.map { it.toSummary() } }.flowOn(Dispatchers.Default)

    fun observeAllHighlights(): Flow<List<AnnotationSummary>> =
        database.annotationDao().observeAll().map { list ->
            list.map { it.toSummary() }.filter {
                it.type == dev.pumpkinlabs.pulp.core.common.model.AnnotationType.HIGHLIGHT_TEXT ||
                    it.type == dev.pumpkinlabs.pulp.core.common.model.AnnotationType.HIGHLIGHT_FREEFORM
            }
        }.flowOn(Dispatchers.Default)

    /** Deletes one annotation's row and payload (used from the study dashboard). */
    suspend fun deleteAnnotation(id: String) = withContext(Dispatchers.IO) {
        writeMutex.withLock {
            val entity = database.annotationDao().get(id) ?: return@withLock
            database.annotationDao().deleteIds(listOf(id))
            val file = FileUtils.safeResolve(baseDir, entity.payloadFile)
            file?.let { runCatching { it.delete() } }
        }
    }

    suspend fun loadAll(documentId: String): AnnotationLoadResult = withContext(Dispatchers.IO) {
        writeMutex.withLock {
            val entities = database.annotationDao().getForDocument(documentId)
            val annotations = ArrayList<Annotation>(entities.size)
            val corrupt = ArrayList<String>()
            for (entity in entities) {
                val annotation = readEntityPayload(entity)
                if (annotation == null) corrupt.add(entity.id) else annotations.add(annotation)
            }
            AnnotationLoadResult(annotations, corrupt)
        }
    }

    suspend fun loadOne(id: String): Annotation? = withContext(Dispatchers.IO) {
        writeMutex.withLock {
            val entity = database.annotationDao().get(id) ?: return@withLock null
            readEntityPayload(entity)
        }
    }

    private fun readEntityPayload(entity: AnnotationEntity): Annotation? {
        val file = FileUtils.safeResolve(baseDir, entity.payloadFile) ?: return null
        if (!file.exists() || file.length() > MAX_PAYLOAD_BYTES) return null
        return try {
            val bytes = file.readBytes()
            if (Hashing.sha256Hex(bytes) != entity.payloadSha256) return null
            val annotation = AnnotationPayloadCodec.decode(bytes)
            if (annotation.id != entity.id || annotation.documentId != entity.documentId) return null
            annotation
        } catch (e: IOException) {
            null
        } catch (e: AnnotationCodecException) {
            null
        }
    }

    suspend fun saveMutation(documentId: String, mutation: AnnotationMutation): AnnotationSaveReceipt =
        persist(documentId, mutation.removedIds, mutation.upserted)

    suspend fun persist(documentId: String, removedIds: Set<String>, upserted: List<Annotation>): AnnotationSaveReceipt =
        writeMutex.withLock {
            withContext(Dispatchers.IO) {
                val dao = database.annotationDao()
                val previous = HashMap<String, AnnotationEntity>()
                for (a in upserted) {
                    if (a.documentId != documentId) throw IllegalArgumentException("Annotation belongs to another document")
                    if (a.id.isBlank()) throw IllegalArgumentException("Annotation id is blank")
                    dao.get(a.id)?.let { previous[a.id] = it }
                }
                for (id in removedIds) {
                    if (id.isBlank()) continue
                    dao.get(id)?.let { previous.putIfAbsent(id, it) }
                }

                val stamp = UUID.randomUUID().toString().take(8)
                val writtenFiles = ArrayList<File>()
                val newEntities = ArrayList<AnnotationEntity>()
                val folder = Hashing.sha256Hex(documentId).take(32)
                try {
                    for ((index, annotation) in upserted.withIndex()) {
                        val bytes = AnnotationPayloadCodec.encode(annotation)
                        val relative = "$folder/a_${Hashing.sha256Hex(annotation.id).take(32)}-$stamp-$index.plp"
                        val target = FileUtils.safeResolve(baseDir, relative)
                            ?: throw IOException("Invalid annotation payload path")
                        // Atomic payload write: temp file -> fsync -> rename.
                        target.parentFile?.mkdirs()
                        val tmp = File(target.parentFile, target.name + ".tmp")
                        FileOutputStream(tmp).use { out ->
                            out.write(bytes)
                            out.flush()
                            out.fd.sync()
                        }
                        if (!tmp.renameTo(target)) {
                            tmp.delete()
                            throw IOException("Could not finalize annotation payload")
                        }
                        writtenFiles.add(target)
                        val b = annotation.bounds
                        newEntities.add(
                            AnnotationEntity(
                                id = annotation.id,
                                documentId = annotation.documentId,
                                pageIndex = annotation.pageIndex,
                                type = annotation.type.name,
                                text = annotation.text.take(20_000),
                                colorArgb = annotation.style.colorArgb,
                                boundsLeft = b.left,
                                boundsTop = b.top,
                                boundsRight = b.right,
                                boundsBottom = b.bottom,
                                zIndex = annotation.zIndex,
                                payloadFile = relative,
                                payloadSha256 = Hashing.sha256Hex(bytes),
                                byteSize = bytes.size.toLong(),
                                createdAt = annotation.createdAt,
                                updatedAt = annotation.updatedAt,
                            ),
                        )
                    }

                    database.withTransaction {
                        if (removedIds.isNotEmpty()) dao.deleteIds(removedIds.toList())
                        if (newEntities.isNotEmpty()) dao.upsertAll(newEntities)
                    }
                } catch (e: Exception) {
                    // DB transaction failed (or a payload write failed): remove the new orphan files.
                    writtenFiles.forEach { runCatching { it.delete() } }
                    throw if (e is IOException) e else IOException("Could not save annotations: ${e.message}", e)
                }

                // Cleanup happens only after the DB commit succeeded.
                val newPaths = newEntities.map { it.payloadFile }.toSet()
                for ((id, old) in previous) {
                    if (id in removedIds || old.payloadFile !in newPaths) {
                        val oldFile = FileUtils.safeResolve(baseDir, old.payloadFile)
                        if (oldFile != null) runCatching { oldFile.delete() }
                    }
                }
                AnnotationSaveReceipt(System.currentTimeMillis(), newEntities.size, removedIds.size)
            }
        }

    /**
     * Saves a full snapshot by diffing against stored metadata; used for resync after queue
     * failures. Corrupt payload rows are never silently included in `removedIds`: they stay
     * untouched until the user explicitly acknowledges them via [dropCorrupt].
     */
    suspend fun diffSnapshot(documentId: String, desired: List<Annotation>): AnnotationMutation = withContext(Dispatchers.IO) {
        writeMutex.withLock {
            val existing = database.annotationDao().getForDocument(documentId)
            val existingById = existing.associateBy { it.id }
            val desiredById = desired.associateBy { it.id }
            val removed = existing.filter { entity ->
                entity.id !in desiredById && readEntityPayload(entity) != null
            }.map { it.id }.toSet()
            val upserted = desired.filter { annotation ->
                val entity = existingById[annotation.id]
                entity == null || readEntityPayload(entity) != annotation
            }
            AnnotationMutation(removedIds = removed, upserted = upserted)
        }
    }

    /**
     * Recovery merge: writes only new or newer annotations from a merged draft/DB snapshot and
     * never deletes existing rows. This makes crash-recovery idempotent and prevents a stale draft
     * from removing annotations that were committed to the database after the draft checkpoint.
     */
    suspend fun mergeRecovery(documentId: String, merged: List<Annotation>): AnnotationMutation = withContext(Dispatchers.IO) {
        writeMutex.withLock {
            val existing = database.annotationDao().getForDocument(documentId)
            val existingById = existing.associateBy { it.id }
            val upserted = merged.filter { annotation ->
                if (annotation.documentId != documentId) return@filter false
                val entity = existingById[annotation.id]
                entity == null || readEntityPayload(entity) != annotation
            }
            AnnotationMutation(removedIds = emptySet(), upserted = upserted)
        }
    }

    suspend fun deleteForDocument(documentId: String) = withContext(Dispatchers.IO) {
        writeMutex.withLock {
            withContext(Dispatchers.IO) {
                database.annotationDao().deleteForDocument(documentId)
                val folder = FileUtils.safeResolve(baseDir, Hashing.sha256Hex(documentId).take(32))
                folder?.deleteRecursively()
                Unit
            }
        }
    }

    suspend fun deleteAll() = withContext(Dispatchers.IO) {
        writeMutex.withLock {
            withContext(Dispatchers.IO) {
                database.annotationDao().deleteAll()
                baseDir.deleteRecursively()
                Unit
            }
        }
    }

    /** Removes only the DB rows for corrupt payloads after the user acknowledges the loss. */
    suspend fun dropCorrupt(documentId: String, ids: List<String>) = withContext(Dispatchers.IO) {
        if (ids.isEmpty()) return@withContext
        writeMutex.withLock {
            val dao = database.annotationDao()
            for (id in ids) {
                val entity = dao.get(id) ?: continue
                if (entity.documentId != documentId) continue
                val file = FileUtils.safeResolve(baseDir, entity.payloadFile)
                dao.deleteIds(listOf(id))
                file?.let { runCatching { it.delete() } }
            }
        }
    }

    /** Deletes orphaned payload files that are not referenced by any DB row (safe housekeeping). */
    suspend fun cleanupOrphans() = withContext(Dispatchers.IO) {
        writeMutex.withLock {
            withContext(Dispatchers.IO) {
                val referenced = database.annotationDao().getAll().map { it.payloadFile }.toSet()
                baseDir.walkTopDown().filter { it.isFile && it.name.endsWith(".plp") }.forEach { file ->
                    val rel = file.relativeTo(baseDir).path
                    if (rel !in referenced) runCatching { file.delete() }
                }
                // Leftover temp files from interrupted writes.
                baseDir.walkTopDown().filter { it.isFile && it.name.endsWith(".tmp") }.forEach { runCatching { it.delete() } }
            }
        }
    }

    /** Copies the current payload files into an export directory for backup (returns relative -> file). */
    suspend fun snapshotPayloadFiles(): Map<String, File> = withContext(Dispatchers.IO) {
        writeMutex.withLock {
            val result = LinkedHashMap<String, File>()
            for (e in database.annotationDao().getAll()) {
                val f = FileUtils.safeResolve(baseDir, e.payloadFile)
                if (f != null && f.exists()) result[e.payloadFile] = f
            }
            result
        }
    }

    suspend fun payloadBaseDir(): File = baseDir

    companion object {
        private const val MAX_PAYLOAD_BYTES = 64L * 1024L * 1024L
    }
}
