package dev.pumpkinlabs.pulp.core.data.data

import android.content.Context
import android.database.Cursor
import android.graphics.Bitmap
import android.net.Uri
import android.os.StatFs
import android.provider.OpenableColumns
import androidx.room.withTransaction
import dev.pumpkinlabs.pulp.core.common.backup.Hashing
import dev.pumpkinlabs.pulp.core.common.model.CollectionSummary
import dev.pumpkinlabs.pulp.core.common.model.DocumentMode
import dev.pumpkinlabs.pulp.core.common.model.DocumentSummary
import dev.pumpkinlabs.pulp.core.common.model.PageSizePt
import dev.pumpkinlabs.pulp.core.common.model.ReadingStatus
import dev.pumpkinlabs.pulp.core.common.reader.DocumentFormats
import dev.pumpkinlabs.pulp.core.common.reader.ImportFormat
import dev.pumpkinlabs.pulp.core.data.db.CollectionEntity
import dev.pumpkinlabs.pulp.core.data.db.DocumentEntity
import dev.pumpkinlabs.pulp.core.data.db.PulpDatabase
import dev.pumpkinlabs.pulp.core.data.util.FileUtils
import dev.pumpkinlabs.pulp.core.pdf.editor.DocumentImportConverter
import dev.pumpkinlabs.pulp.core.pdf.engine.PdfEngine
import dev.pumpkinlabs.pulp.core.pdf.engine.PdfOpenException
import dev.pumpkinlabs.pulp.core.pdf.engine.PdfSession
import dev.pumpkinlabs.pulp.core.pdf.engine.PdfSource
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.util.UUID

class DocumentImportException(
    message: String,
    val openErrorKind: dev.pumpkinlabs.pulp.core.common.model.OpenErrorKind? = null,
    cause: Throwable? = null,
) : Exception(message, cause)

class StorageLimitException(message: String) : Exception(message)

class DocumentRepository(
    private val appContext: Context,
    private val database: PulpDatabase,
    private val engine: PdfEngine,
    private val annotationStore: AnnotationStore,
) {
    private val documentsDir = File(appContext.filesDir, "library").apply { mkdirs() }
    private val coversDir = File(appContext.filesDir, "covers").apply { mkdirs() }
    private val drafts = DraftStore(appContext)
    private val converter = DocumentImportConverter()
    private val prefetchScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val prefetchLock = Any()
    private val prefetchedSessions = HashMap<String, Deferred<PdfSession?>>()

    fun observeActive(): Flow<List<DocumentSummary>> =
        database.documentDao().observeActive().map { list -> list.map { it.toSummary() } }.flowOn(Dispatchers.Default)

    fun observeRecent(): Flow<List<DocumentSummary>> =
        database.documentDao().observeActive().map { list ->
            list.map { it.toSummary() }
                .filter { it.lastOpenedAt != null }
                .sortedByDescending { it.lastOpenedAt ?: 0L }
                .take(100)
        }.flowOn(Dispatchers.Default)

    fun observeDeleted(): Flow<List<DocumentSummary>> =
        database.documentDao().observeDeleted().map { list -> list.map { it.toSummary() } }.flowOn(Dispatchers.Default)

    fun observeDocument(id: String): Flow<DocumentSummary?> =
        database.documentDao().observe(id).map { it?.toSummary() }.flowOn(Dispatchers.Default)

    fun observeCollections(): Flow<List<CollectionSummary>> =
        combine(database.collectionDao().observeAll(), database.documentDao().observeActive()) { collections, docs ->
            val counts = docs.filter { it.collectionId != null }.groupingBy { it.collectionId!! }.eachCount()
            collections.map { it.toSummary(counts[it.id] ?: 0) }
        }.flowOn(Dispatchers.Default)

    suspend fun getDocument(id: String): DocumentSummary? =
        withContext(Dispatchers.IO) { database.documentDao().get(id)?.toSummary() }

    fun coverFile(coverFile: String?): File? {
        if (coverFile.isNullOrBlank()) return null
        return FileUtils.safeResolve(coversDir, coverFile)?.takeIf { it.exists() }
    }

    fun managedFile(document: DocumentSummary): File? {
        val path = document.localPath ?: return null
        return File(path).takeIf { it.exists() }
    }

    fun resolveSource(document: DocumentSummary): PdfSource {
        if (document.mode == DocumentMode.MANAGED) {
            val path = document.localPath ?: document.uri.removePrefix("file://")
            return PdfSource.LocalFile(File(path))
        }
        return PdfSource.ContentUri(document.uri)
    }

    /**
     * Imports a PDF from a Storage Access Framework URI (or file URI). In REFERENCE mode Pulp
     * keeps a persisted read permission and reads the file in place. In MANAGED mode the file is
     * copied atomically into Pulp's private library.
     */
    suspend fun importFromUri(
        uri: Uri,
        mode: DocumentMode = DocumentMode.REFERENCE,
        password: String? = null,
        displayNameOverride: String? = null,
    ): DocumentSummary = withContext(Dispatchers.IO) {
        val resolver = appContext.contentResolver
        val isContent = uri.scheme == "content"
        if (isContent) {
            try {
                resolver.takePersistableUriPermission(uri, android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION)
            } catch (_: SecurityException) {
                // Some providers only grant a transient read permission. The import below still
                // validates whether access is usable; otherwise a clear error is returned.
            }
        }
        val (displayNameRaw, sizeFromProvider) = queryNameAndSize(uri)
        val displayName = (displayNameOverride ?: displayNameRaw ?: "document").substringAfterLast('/').take(240)
        val id = UUID.randomUUID().toString()
        val now = System.currentTimeMillis()
        val originalMime = runCatching { resolver.getType(uri) }.getOrNull()
        // Read a small header so mislabeled or extension-less provider URIs are classified by
        // their actual bytes instead of being trusted blindly.
        val header = sniffHeader(uri, isContent)
        val format = DocumentFormats.detect(displayName, originalMime, header)
        if (format == ImportFormat.UNSUPPORTED) {
            throw DocumentImportException("Unsupported file type. Pulp supports PDF, TXT, Markdown, HTML, EPUB, DOCX, images and CBZ comics.")
        }
        val converted = format != ImportFormat.PDF
        val actualMode = if (converted) DocumentMode.MANAGED else mode
        var managedFile: File? = null
        var coverFile: File? = null
        var session: PdfSession? = null
        try {
            val source: PdfSource
            val sizeBytes: Long
            if (converted) {
                checkFreeSpace(sizeFromProvider)
                val file = File(documentsDir, "$id.pdf")
                try {
                    FileUtils.atomicWriteStream(file, fsync = true) { output ->
                        openImportInput(uri, isContent).use { input ->
                            when (format) {
                                ImportFormat.TEXT -> converter.writeTextPdf(converter.readText(input), markdown = false, out = output)
                                ImportFormat.MARKDOWN -> converter.writeTextPdf(converter.readText(input), markdown = true, out = output)
                                ImportFormat.HTML -> converter.writeHtmlPdf(converter.readText(input), output)
                                ImportFormat.EPUB -> converter.writeEpubPdf(input, output)
                                ImportFormat.DOCX -> converter.writeDocxPdf(input, output)
                                ImportFormat.IMAGE -> converter.writeSingleImagePdf(input, output)
                                ImportFormat.COMIC_ARCHIVE -> converter.writeComicArchivePdf(input, output)
                                ImportFormat.PDF, ImportFormat.UNSUPPORTED -> throw IllegalArgumentException("Unsupported file type")
                            }
                        }
                    }
                } catch (e: IOException) {
                    throw DocumentImportException(
                        e.message?.takeIf { it.isNotBlank() } ?: "The document could not be converted",
                        cause = e,
                    )
                } catch (e: IllegalArgumentException) {
                    throw DocumentImportException(
                        e.message?.takeIf { it.isNotBlank() } ?: "The document could not be converted",
                        cause = e,
                    )
                }
                managedFile = file
                source = PdfSource.LocalFile(file)
                sizeBytes = file.length()
            } else if (actualMode == DocumentMode.MANAGED) {
                checkFreeSpace(sizeFromProvider)
                val file = File(documentsDir, "$id.pdf")
                var copied = 0L
                FileUtils.atomicWriteStream(file, fsync = true) { output ->
                    openImportInput(uri, isContent).use { input -> copied = FileUtils.copyStream(input, output) }
                }
                managedFile = file
                source = PdfSource.LocalFile(file)
                sizeBytes = copied
            } else {
                if (!isContent && uri.scheme == "file") {
                    val f = File(uri.path ?: throw DocumentImportException("Invalid file location"))
                    if (!f.exists()) throw DocumentImportException("The file no longer exists")
                    source = PdfSource.LocalFile(f)
                    sizeBytes = f.length()
                } else {
                    source = PdfSource.ContentUri(uri.toString())
                    sizeBytes = sizeFromProvider.coerceAtLeast(0)
                }
            }

            val opened = try {
                engine.open(source, if (converted) null else password)
            } catch (e: PdfOpenException) {
                throw DocumentImportException(e.message, e.kind, e)
            }
            session = opened
            val metadata = opened.metadata
            val pageSizes: List<PageSizePt> = opened.pageSizesPt
            val pageCount = opened.pageCount

            // Duplicate detection uses the content hash when available.
            val sha256: String? = when (source) {
                is PdfSource.LocalFile -> FileUtils.sha256File(source.file)
                is PdfSource.ContentUri -> try {
                    resolver.openInputStream(uri)?.use { input -> FileUtils.sha256Stream(input, MAX_HASH_BYTES) }
                } catch (_: IOException) {
                    null
                }
                is PdfSource.Bytes -> Hashing.sha256Hex(source.bytes)
            }
            if (sha256 != null) {
                val existing = database.documentDao().findByHash(sha256, sizeBytes)
                if (existing != null) {
                    opened.close()
                    session = null
                    managedFile?.delete()
                    managedFile = null
                    return@withContext existing.toSummary()
                }
            } else if (actualMode == DocumentMode.REFERENCE) {
                val existing = database.documentDao().getActive().firstOrNull { it.mode == DocumentMode.REFERENCE.name && it.uri == uri.toString() }
                if (existing != null) {
                    opened.close()
                    session = null
                    return@withContext existing.toSummary()
                }
            }

            // Cover thumbnail from page 1 (width 360 px, aspect preserved).
            val coverRel: String? = try {
                val firstSize = pageSizes.firstOrNull() ?: PageSizePt(595f, 842f)
                val w = 360
                val h = ((w.toFloat() * firstSize.height / firstSize.width).toInt()).coerceIn(80, 720)
                val bitmap: Bitmap? = opened.renderPage(0, w, h)
                if (bitmap != null) {
                    try {
                        val out = java.io.ByteArrayOutputStream()
                        if (bitmap.compress(Bitmap.CompressFormat.PNG, 92, out)) {
                            val name = "cover_$id.png"
                            val target = File(coversDir, name)
                            FileUtils.atomicWrite(target, out.toByteArray(), fsync = true)
                            coverFile = target
                            name
                        } else null
                    } finally {
                        bitmap.recycle()
                    }
                } else null
            } catch (e: Exception) {
                null
            }
            opened.close()
            session = null

            val cleanedName = DocumentFormats.titleFromFileName(displayName)
            val title = if (converted) cleanedName else metadata.title.trim().takeIf { it.isNotEmpty() && it.length <= 180 } ?: cleanedName
            val entity = DocumentEntity(
                id = id,
                title = title,
                author = metadata.author.take(200),
                subject = metadata.subject.take(500),
                uri = if (actualMode == DocumentMode.MANAGED) (managedFile?.toURI()?.toString() ?: uri.toString()) else uri.toString(),
                mode = actualMode.name,
                localPath = managedFile?.absolutePath,
                mimeType = DocumentFormats.mimeFor(format, originalMime),
                sizeBytes = sizeBytes,
                pageCount = pageCount,
                addedAt = now,
                lastOpenedAt = null,
                lastModifiedAt = now,
                coverFile = coverRel,
                sha256 = sha256,
                isEncrypted = if (converted) false else password != null,
            )
            database.documentDao().upsert(entity)
            entity.toSummary()
        } catch (e: DocumentImportException) {
            cleanupFailedImport(managedFile, coverFile)
            throw e
        } catch (e: StorageLimitException) {
            cleanupFailedImport(managedFile, coverFile)
            throw e
        } catch (e: PdfOpenException) {
            cleanupFailedImport(managedFile, coverFile)
            throw DocumentImportException(e.message, e.kind, e)
        } catch (e: IOException) {
            cleanupFailedImport(managedFile, coverFile)
            throw DocumentImportException("The document could not be imported: ${e.message ?: "storage error"}", cause = e)
        } catch (e: SecurityException) {
            cleanupFailedImport(managedFile, coverFile)
            throw DocumentImportException("Pulp does not have permission to read the selected document")
        } finally {
            runCatching { session?.close() }
        }
    }

    private fun checkFreeSpace(sizeFromProvider: Long) {
        val available = runCatching { StatFs(appContext.filesDir.path).availableBytes }.getOrDefault(Long.MAX_VALUE)
        val required = if (sizeFromProvider > 0) sizeFromProvider + 24L * 1024L * 1024L else 24L * 1024L * 1024L
        if (available < required || (sizeFromProvider > 0 && available < (sizeFromProvider * 1.2).toLong())) {
            throw StorageLimitException("Not enough free storage for a managed copy (${FileUtils.formatBytes(sizeFromProvider)} needed)")
        }
    }

    private fun openImportInput(uri: Uri, isContent: Boolean): java.io.InputStream =
        (if (isContent) appContext.contentResolver.openInputStream(uri) else File(uri.path ?: throw IOException("Invalid file location")).inputStream())
            ?: throw IOException("The document could not be read")

    private fun sniffHeader(uri: Uri, isContent: Boolean): ByteArray? = try {
        openImportInput(uri, isContent).use { input ->
            val buffer = ByteArray(16)
            val read = input.read(buffer)
            if (read > 0) buffer.copyOf(read) else null
        }
    } catch (_: Exception) {
        null
    }

    private fun cleanupFailedImport(managed: File?, cover: File?) {
        runCatching { managed?.delete() }
        runCatching { cover?.delete() }
    }

    private fun queryNameAndSize(uri: Uri): Pair<String?, Long> {
        if (uri.scheme == "file") {
            val f = File(uri.path ?: return null to 0L)
            return f.name to f.length()
        }
        var name: String? = null
        var size = 0L
        try {
            appContext.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE), null, null, null)?.use { c: Cursor ->
                if (c.moveToFirst()) {
                    val nameIdx = c.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                    val sizeIdx = c.getColumnIndex(OpenableColumns.SIZE)
                    if (nameIdx >= 0 && !c.isNull(nameIdx)) name = c.getString(nameIdx)
                    if (sizeIdx >= 0 && !c.isNull(sizeIdx)) size = c.getLong(sizeIdx).coerceAtLeast(0L)
                }
            }
        } catch (_: Exception) {
            // Provider may not support metadata queries; callers fall back gracefully.
        }
        return name to size
    }

    /**
     * Starts opening a non-encrypted document on an IO thread ahead of navigation so the native
     * PDFium open overlaps with Compose navigation/ViewModel creation. Consumed once by
     * [openSession]; expires automatically if never used.
     */
    fun prefetchSession(documentId: String) {
        if (documentId.isBlank()) return
        synchronized(prefetchLock) {
            if (prefetchedSessions.containsKey(documentId)) return
            // Keep the prefetch map tiny; never cancel an in-flight native open (its session would
            // have to be closed on completion), simply skip additional prefetches.
            if (prefetchedSessions.size >= 2) return
            val deferred = prefetchScope.async(start = CoroutineStart.LAZY) {
                val doc = getDocument(documentId) ?: return@async null
                if (doc.deletedAt != null || doc.isEncrypted) return@async null
                try {
                    engine.open(resolveSource(doc), null)
                } catch (e: CancellationException) {
                    throw e
                } catch (_: Exception) {
                    null
                }
            }
            prefetchedSessions[documentId] = deferred
            deferred.invokeOnCompletion { cause ->
                if (cause != null) {
                    synchronized(prefetchLock) {
                        if (prefetchedSessions[documentId] === deferred) prefetchedSessions.remove(documentId)
                    }
                }
            }
            deferred.start()
            // Expire unused prefetched sessions to avoid holding a native document indefinitely.
            // Identity check ensures an old expiry task can never evict a newer prefetch.
            prefetchScope.launch {
                delay(20_000)
                val stale = synchronized(prefetchLock) {
                    if (prefetchedSessions[documentId] !== deferred) return@launch
                    prefetchedSessions.remove(documentId)
                    deferred
                }
                runCatching { stale.await()?.close() }
            }
        }
    }

    suspend fun openSession(documentId: String, password: String? = null): PdfSession {
        val doc = getDocument(documentId) ?: throw PdfOpenException(dev.pumpkinlabs.pulp.core.common.model.OpenErrorKind.NOT_FOUND, "Document not found")
        if (doc.deletedAt != null) throw PdfOpenException(dev.pumpkinlabs.pulp.core.common.model.OpenErrorKind.NOT_FOUND, "This document is in Recently deleted")
        val prefetched = synchronized(prefetchLock) { prefetchedSessions.remove(documentId) }
        if (prefetched != null) {
            val ready = try {
                prefetched.await()
            } catch (e: CancellationException) {
                // If the opener is cancelled while awaiting, close the eventual prefetched session
                // off-thread rather than leaking a native document.
                prefetchScope.launch { runCatching { prefetched.await()?.close() } }
                throw e
            } catch (_: Exception) {
                null
            }
            if (ready != null) {
                if (password == null && !doc.isEncrypted) {
                    database.documentDao().touchOpened(documentId, System.currentTimeMillis())
                    return ready
                }
                // A password was requested or the document changed to encrypted: never reuse a
                // prefetched unencrypted session.
                withContext(Dispatchers.IO) { runCatching { ready.close() } }
            }
        }
        val session = engine.open(resolveSource(doc), password)
        database.documentDao().touchOpened(documentId, System.currentTimeMillis())
        return session
    }

    suspend fun getDocumentEntity(id: String): DocumentEntity? = database.documentDao().get(id)

    suspend fun saveProgress(documentId: String, pageIndex: Int, pageFraction: Float, progress: Float) = withContext(Dispatchers.IO) {
        val doc = database.documentDao().get(documentId) ?: return@withContext
        val safeProgress = progress.coerceIn(0f, 1f)
        val status = when {
            safeProgress >= 0.995f -> ReadingStatus.FINISHED
            pageIndex > 0 || doc.readingProgress > 0f || safeProgress > 0f -> ReadingStatus.IN_PROGRESS
            else -> ReadingStatus.UNREAD
        }
        database.documentDao().updateProgress(
            id = documentId,
            page = pageIndex.coerceIn(0, (doc.pageCount - 1).coerceAtLeast(0)),
            fraction = pageFraction.coerceIn(0f, 1f),
            progress = safeProgress,
            status = status.name,
            openedAt = System.currentTimeMillis(),
        )
    }

    suspend fun touchOpened(documentId: String) = withContext(Dispatchers.IO) {
        database.documentDao().touchOpened(documentId, System.currentTimeMillis())
    }

    suspend fun setFavorite(documentId: String, favorite: Boolean) = withContext(Dispatchers.IO) {
        database.documentDao().setFavorite(documentId, favorite, System.currentTimeMillis())
    }

    suspend fun renameDocument(documentId: String, newTitle: String) = withContext(Dispatchers.IO) {
        val title = newTitle.trim().take(200)
        require(title.isNotEmpty()) { "Title cannot be empty" }
        database.documentDao().setTitle(documentId, title, System.currentTimeMillis())
    }

    suspend fun moveToCollection(documentId: String, collectionId: String?) = withContext(Dispatchers.IO) {
        database.documentDao().setCollection(documentId, collectionId, System.currentTimeMillis())
    }

    suspend fun addTag(documentId: String, tag: String) = withContext(Dispatchers.IO) {
        val clean = tag.trim().take(30)
        if (clean.isEmpty()) return@withContext
        val doc = database.documentDao().get(documentId) ?: return@withContext
        val tags = decodeTags(doc.tagsJson)
        if (clean in tags || tags.size >= 30) return@withContext
        database.documentDao().setTags(documentId, encodeTags(tags + clean), System.currentTimeMillis())
    }

    suspend fun removeTag(documentId: String, tag: String) = withContext(Dispatchers.IO) {
        val doc = database.documentDao().get(documentId) ?: return@withContext
        val tags = decodeTags(doc.tagsJson) - tag
        database.documentDao().setTags(documentId, encodeTags(tags), System.currentTimeMillis())
    }

    suspend fun setStructureFlags(documentId: String, hasForms: Boolean, hasSignatures: Boolean) = withContext(Dispatchers.IO) {
        database.documentDao().setStructureFlags(documentId, hasForms, hasSignatures)
    }

    suspend fun refreshCover(documentId: String) = withContext(Dispatchers.IO) {
        val doc = database.documentDao().get(documentId) ?: return@withContext
        val opened = openSession(documentId)
        opened.use { session ->
            val firstSize = session.pageSizesPt.firstOrNull() ?: PageSizePt(595f, 842f)
            val w = 360
            val h = (w.toFloat() * firstSize.height / firstSize.width).toInt().coerceIn(80, 720)
            val bitmap = session.renderPage(0, w, h) ?: return@use
            try {
                val out = java.io.ByteArrayOutputStream()
                if (bitmap.compress(Bitmap.CompressFormat.PNG, 92, out)) {
                    val name = "cover_${doc.id}.png"
                    val target = File(coversDir, name)
                    FileUtils.atomicWrite(target, out.toByteArray(), fsync = true)
                    database.documentDao().setCover(doc.id, name)
                }
            } finally {
                bitmap.recycle()
            }
        }
    }

    suspend fun deleteDocument(documentId: String) = withContext(Dispatchers.IO) {
        database.documentDao().softDelete(documentId, System.currentTimeMillis())
    }

    suspend fun restoreDocument(documentId: String) = withContext(Dispatchers.IO) {
        database.documentDao().restore(documentId, System.currentTimeMillis())
    }

    /**
     * Permanently removes a trashed document and all Pulp-owned data. External reference PDFs are
     * never touched; a managed copy is deleted only when it is inside Pulp's private library folder.
     */
    suspend fun purgeDocument(documentId: String) = withContext(Dispatchers.IO) {
        val doc = database.documentDao().get(documentId) ?: return@withContext
        annotationStore.deleteForDocument(documentId)
        drafts.delete(documentId)
        doc.coverFile?.let { FileUtils.safeResolve(coversDir, it)?.delete() }
        if (doc.mode == DocumentMode.MANAGED.name && doc.localPath != null) {
            val managed = File(doc.localPath).canonicalFile
            val libraryCanonical = documentsDir.canonicalFile
            if (managed.path.startsWith(libraryCanonical.path + File.separator)) {
                runCatching { managed.delete() }
            }
        }
        database.withTransaction {
            database.maintenanceDao().deleteNotesForDocument(documentId)
            database.maintenanceDao().deleteFlashcardsForDocument(documentId)
            database.maintenanceDao().deleteBookmarksForDocument(documentId)
            database.maintenanceDao().deleteSnippetsForDocument(documentId)
            database.studyDao().deleteOcrForDocument(documentId)
            database.documentDao().delete(documentId)
        }
    }

    suspend fun emptyTrash() = withContext(Dispatchers.IO) {
        val deleted = database.documentDao().getAll().filter { it.deletedAt != null }
        for (doc in deleted) purgeDocument(doc.id)
    }

    // Collections
    suspend fun createCollection(name: String, colorArgb: Long = 0xFFD96B1F): CollectionSummary = withContext(Dispatchers.IO) {
        val clean = name.trim().take(60)
        if (clean.isEmpty()) throw IllegalArgumentException("Collection name cannot be empty")
        val existing = database.collectionDao().getAll()
        if (existing.any { it.name.equals(clean, ignoreCase = true) }) throw IllegalArgumentException("A collection with this name already exists")
        val entity = CollectionEntity(
            id = UUID.randomUUID().toString(),
            name = clean,
            colorArgb = colorArgb,
            createdAt = System.currentTimeMillis(),
            sortOrder = (existing.maxOfOrNull { it.sortOrder } ?: 0) + 1,
        )
        database.collectionDao().upsert(entity)
        entity.toSummary()
    }

    suspend fun updateCollection(id: String, name: String, colorArgb: Long) = withContext(Dispatchers.IO) {
        val clean = name.trim().take(60)
        if (clean.isEmpty()) throw IllegalArgumentException("Collection name cannot be empty")
        val others = database.collectionDao().getAll().filter { it.id != id }
        if (others.any { it.name.equals(clean, ignoreCase = true) }) throw IllegalArgumentException("A collection with this name already exists")
        database.collectionDao().update(id, clean, colorArgb)
    }

    suspend fun deleteCollection(id: String) = withContext(Dispatchers.IO) {
        database.withTransaction {
            database.collectionDao().detachDocuments(id)
            database.collectionDao().delete(id)
        }
    }

    companion object {
        private const val MAX_HASH_BYTES = 256L * 1024L * 1024L
    }
}
