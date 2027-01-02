package dev.pumpkinlabs.pulp.core.data

import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.provider.OpenableColumns
import dev.pumpkinlabs.pulp.core.common.backup.Hashing
import dev.pumpkinlabs.pulp.core.common.model.BookmarkKind
import dev.pumpkinlabs.pulp.core.common.model.DocumentMode
import dev.pumpkinlabs.pulp.core.common.model.DocumentSummary
import dev.pumpkinlabs.pulp.core.common.model.OpenErrorKind
import dev.pumpkinlabs.pulp.core.common.model.PageSizePt
import dev.pumpkinlabs.pulp.core.common.model.ReadingStatus
import dev.pumpkinlabs.pulp.core.data.db.BookmarkEntity
import dev.pumpkinlabs.pulp.core.data.db.FlashcardEntity
import dev.pumpkinlabs.pulp.core.data.db.NoteEntity
import dev.pumpkinlabs.pulp.core.data.db.StudySessionEntity
import dev.pumpkinlabs.pulp.core.data.db.DocumentEntity
import dev.pumpkinlabs.pulp.core.data.db.PulpDatabase
import dev.pumpkinlabs.pulp.core.data.util.FileUtils
import dev.pumpkinlabs.pulp.core.pdf.engine.PdfEngine
import dev.pumpkinlabs.pulp.core.pdf.engine.PdfOpenException
import dev.pumpkinlabs.pulp.core.pdf.engine.PdfSession
import dev.pumpkinlabs.pulp.core.pdf.engine.PdfSource
import dev.pumpkinlabs.pulp.core.rust.FormatInfo
import dev.pumpkinlabs.pulp.core.rust.PulpCore
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.IOException
import java.util.UUID

/** Result of adding a file to the library. */
sealed interface ImportOutcome {
    /** The file was imported (or was already in the library). */
    data class Imported(val document: DocumentSummary) : ImportOutcome

    /** The Rust sniffer recognised the format but it is not openable in this build (or at all). */
    data class Rejected(val format: FormatInfo) : ImportOutcome

    /** Reading or storing the file failed; [reason] is a machine key the UI localises. */
    data class Failed(val reason: String, val detail: String? = null) : ImportOutcome
}

/** Result of opening a document, including the password gate. */
sealed interface OpenOutcome {
    data class Opened(val session: PdfSession) : OpenOutcome
    data class PasswordRequired(val wrongAttempt: Boolean) : OpenOutcome
    data class Failed(val reason: String, val detail: String? = null) : OpenOutcome
}

/**
 * The library store for Pulp v2. Keeps the 0.6 Room schema and file layout intact so installing
 * over 0.6 preserves every document, cover, annotation and bookmark, while all format decisions
 * go through the Rust core's `sniffFormat`.
 */
class PulpStore(
    private val appContext: Context,
    private val database: PulpDatabase,
    private val engine: PdfEngine,
) {
    private val documentsDir = File(appContext.filesDir, "library").apply { mkdirs() }
    private val coversDir = File(appContext.filesDir, "covers").apply { mkdirs() }

    fun observeActive(): Flow<List<DocumentSummary>> =
        database.documentDao().observeActive().map { list -> list.map { it.toSummary() } }.flowOn(Dispatchers.Default)

    fun observeDocument(id: String): Flow<DocumentSummary?> =
        database.documentDao().observe(id).map { it?.toSummary() }.flowOn(Dispatchers.Default)

    fun observeBookmarks(documentId: String): Flow<List<BookmarkEntity>> =
        database.studyDao().observeBookmarks(documentId)

    suspend fun getDocument(id: String): DocumentSummary? =
        withContext(Dispatchers.IO) { database.documentDao().get(id)?.toSummary() }

    fun coverFile(coverName: String?): File? {
        if (coverName.isNullOrBlank()) return null
        return FileUtils.safeResolve(coversDir, coverName)?.takeIf { it.exists() }
    }

    fun resolveSource(document: DocumentSummary): PdfSource {
        val path = document.localPath
        if (!path.isNullOrBlank()) {
            val file = File(path)
            if (file.exists()) return PdfSource.LocalFile(file)
        }
        if (document.mode == DocumentMode.MANAGED) {
            val fromUri = document.uri.removePrefix("file://")
            if (fromUri.isNotBlank() && File(fromUri).exists()) return PdfSource.LocalFile(File(fromUri))
        }
        return PdfSource.ContentUri(document.uri)
    }

    suspend fun openSession(document: DocumentSummary, password: String? = null): OpenOutcome =
        withContext(Dispatchers.IO) {
            try {
                OpenOutcome.Opened(engine.open(resolveSource(document), password))
            } catch (e: PdfOpenException) {
                when (e.kind) {
                    OpenErrorKind.PASSWORD_REQUIRED -> OpenOutcome.PasswordRequired(wrongAttempt = false)
                    OpenErrorKind.INVALID_PASSWORD -> OpenOutcome.PasswordRequired(wrongAttempt = true)
                    OpenErrorKind.TOO_LARGE -> OpenOutcome.Failed("too_large", e.message)
                    OpenErrorKind.NOT_FOUND -> OpenOutcome.Failed("not_found", e.message)
                    OpenErrorKind.CORRUPT -> OpenOutcome.Failed("corrupt", e.message)
                    else -> OpenOutcome.Failed("open_failed", e.message)
                }
            } catch (e: Exception) {
                OpenOutcome.Failed("open_failed", e.message)
            }
        }

    /**
     * Imports a file chosen through the system picker (or sent by VIEW/SEND).
     * The file's content is sniffed by the Rust core before any copy happens.
     */
    suspend fun importFromUri(uri: Uri): ImportOutcome = withContext(Dispatchers.IO) {
        val resolver = appContext.contentResolver
        val isContent = uri.scheme == "content"
        if (isContent) {
            runCatching { resolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION) }
        }
        val (nameRaw, _) = queryNameAndSize(uri)
        val name = (nameRaw ?: "document.pdf").substringAfterLast('/').take(240)
        val mime = runCatching { resolver.getType(uri) }.getOrNull()
        val header = try {
            openInput(uri, isContent)?.use { input -> ByteArray(4096).let { buf -> val n = input.read(buf); if (n > 0) buf.copyOf(n) else ByteArray(0) } }
        } catch (_: Exception) {
            null
        } ?: ByteArray(0)
        val info = PulpCore.sniff(header, name, mime)
        if (!info.availableNow) {
            return@withContext ImportOutcome.Rejected(info)
        }
        val id = UUID.randomUUID().toString()
        val target = File(documentsDir, "$id.${ReflowFormats.extensionFor(info.id, info.extension)}")
        try {
            FileUtils.atomicWriteStream(target, fsync = true) { out ->
                val input = openInput(uri, isContent) ?: throw IOException("The file could not be read")
                input.use { FileUtils.copyStream(it, out) }
            }
        } catch (e: Exception) {
            runCatching { target.delete() }
            return@withContext ImportOutcome.Failed("storage", e.message)
        }
        finishImport(id, target, name, uri.toString(), info)
    }

    /** Imports a document from memory (used by the debug-only sample seeding). */
    suspend fun importFromBytes(name: String, bytes: ByteArray): ImportOutcome = withContext(Dispatchers.IO) {
        val info = PulpCore.sniff(bytes.copyOf(minOf(bytes.size, 4096)), name, null)
        if (!info.availableNow) return@withContext ImportOutcome.Rejected(info)
        val id = UUID.randomUUID().toString()
        val target = File(documentsDir, "$id.${ReflowFormats.extensionFor(info.id, info.extension)}")
        try {
            FileUtils.atomicWrite(target, bytes, fsync = true)
        } catch (e: Exception) {
            runCatching { target.delete() }
            return@withContext ImportOutcome.Failed("storage", e.message)
        }
        finishImport(id, target, name, "pulp://samples/$name", info)
    }

    /** Reads the stored bytes of a managed document (used by the reflow extractor). */
    suspend fun readBytes(document: DocumentSummary): ByteArray? = withContext(Dispatchers.IO) {
        val path = document.localPath ?: return@withContext null
        runCatching { File(path).readBytes() }.getOrNull()
    }

    private suspend fun finishImport(
        id: String,
        file: File,
        displayName: String,
        uriString: String,
        info: FormatInfo,
    ): ImportOutcome {
        val sizeBytes = file.length()
        val sha256 = FileUtils.sha256File(file)
        if (sha256 != null) {
            val existing = database.documentDao().findByHash(sha256, sizeBytes)
            if (existing != null) {
                runCatching { file.delete() }
                return ImportOutcome.Imported(existing.toSummary())
            }
        }
        var pageCount = 0
        var coverName: String? = null
        var title = titleFromFileName(displayName)
        var author = ""
        var subject = ""
        var encrypted = false
        if (info.id == "pdf") {
            var session: PdfSession? = null
            try {
                try {
                    val opened = engine.open(PdfSource.LocalFile(file), null)
                    session = opened
                    pageCount = opened.pageCount
                    val meta = opened.metadata
                    if (meta.title.isNotBlank() && meta.title.length <= 180) title = meta.title.trim()
                    author = meta.author.take(200)
                    subject = meta.subject.take(500)
                    coverName = renderCover(id, opened)
                } catch (e: PdfOpenException) {
                    when (e.kind) {
                        OpenErrorKind.PASSWORD_REQUIRED -> {
                            encrypted = true
                        }
                        OpenErrorKind.TOO_LARGE -> {
                            runCatching { file.delete() }
                            return ImportOutcome.Failed("too_large", e.message)
                        }
                        else -> {
                            runCatching { file.delete() }
                            return ImportOutcome.Failed("corrupt", e.message)
                        }
                    }
                }
            } finally {
                runCatching { session?.close() }
            }
        } else {
            val bytes = runCatching { file.readBytes() }.getOrNull()
            if (bytes == null) {
                runCatching { file.delete() }
                return ImportOutcome.Failed("corrupt", "The file could not be read")
            }
            when (ReflowFormats.kindFor(ReflowFormats.mimeFor(info.id))) {
                DocumentKind.SHEET -> {
                    val doc = PulpCore.extractSheet(bytes, info.id, displayName).getOrElse { error ->
                        runCatching { file.delete() }
                        return ImportOutcome.Failed("corrupt", error.message)
                    }
                    if (doc.title.isNotBlank()) title = doc.title.trim().take(180)
                    pageCount = doc.sheets.size
                }
                DocumentKind.SLIDES -> {
                    val deck = PulpCore.extractSlides(bytes, info.id, displayName).getOrElse { error ->
                        runCatching { file.delete() }
                        return ImportOutcome.Failed("corrupt", error.message)
                    }
                    if (deck.title.isNotBlank()) title = deck.title.trim().take(180)
                    author = deck.author.take(200)
                    pageCount = deck.slides.size
                }
                DocumentKind.IMAGE -> {
                    val bounds = imageBounds(bytes)
                    if (bounds == null) {
                        runCatching { file.delete() }
                        return ImportOutcome.Failed("corrupt", "The image could not be decoded")
                    }
                    pageCount = 1
                    coverName = renderImageCover(id, bytes, bounds.first, bounds.second)
                }
                DocumentKind.COMIC -> {
                    val listing = PulpCore.listArchive(bytes, info.id).getOrElse { error ->
                        runCatching { file.delete() }
                        return ImportOutcome.Failed(archiveErrorCode(error), error.message)
                    }
                    val pages = listing.entries.filter { !it.isDir && ReflowFormats.isImageName(it.name) }
                    if (pages.isEmpty()) {
                        runCatching { file.delete() }
                        return ImportOutcome.Failed("corrupt", "The comic has no image pages")
                    }
                    pageCount = pages.size
                    coverName = renderComicCover(id, bytes, info.id, pages.first().index.toInt())
                }
                DocumentKind.ARCHIVE -> {
                    val listing = PulpCore.listArchive(bytes, info.id).getOrElse { error ->
                        runCatching { file.delete() }
                        return ImportOutcome.Failed(archiveErrorCode(error), error.message)
                    }
                    pageCount = listing.entries.count { !it.isDir }
                }
                DocumentKind.MEDIA -> {
                    val retriever = MediaMetadataRetriever()
                    try {
                        retriever.setDataSource(file.absolutePath)
                        val durationMs = retriever
                            .extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)
                            ?.toLongOrNull() ?: 0L
                        pageCount = (durationMs / 1000L).toInt().coerceAtLeast(0)
                        val metaTitle = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_TITLE)
                        if (!metaTitle.isNullOrBlank() && metaTitle.length <= 180) title = metaTitle.trim()
                        val artist = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_ARTIST)
                        if (!artist.isNullOrBlank()) author = artist.take(200)
                    } catch (_: Exception) {
                        pageCount = 0
                    } finally {
                        runCatching { retriever.release() }
                    }
                }
                DocumentKind.SUBTITLE -> {
                    val track = PulpCore.parseSubtitle(bytes, info.id).getOrElse { error ->
                        runCatching { file.delete() }
                        return ImportOutcome.Failed("corrupt", error.message)
                    }
                    pageCount = track.cues.size
                }
                DocumentKind.CODE -> {
                    if (bytes.size > 8 * 1024 * 1024) {
                        runCatching { file.delete() }
                        return ImportOutcome.Failed("too_large", "The text file is larger than 8 MB")
                    }
                    pageCount = bytes.count { it == '\n'.code.toByte() } + 1
                }
                else -> {
                    val doc = PulpCore.extractReflow(bytes, info.id, displayName).getOrElse { error ->
                        runCatching { file.delete() }
                        return ImportOutcome.Failed("corrupt", error.message)
                    }
                    if (doc.title.isNotBlank()) title = doc.title.trim().take(180)
                    author = doc.author.take(200)
                    pageCount = doc.chapters.size
                    coverName = renderReflowCover(id, doc)
                }
            }
        }
        val now = System.currentTimeMillis()
        val entity = DocumentEntity(
            id = id,
            title = title,
            author = author,
            subject = subject,
            uri = file.toURI().toString(),
            mode = DocumentMode.MANAGED.name,
            localPath = file.absolutePath,
            mimeType = ReflowFormats.mimeFor(info.id),
            sizeBytes = sizeBytes,
            pageCount = pageCount,
            addedAt = now,
            lastOpenedAt = null,
            lastModifiedAt = now,
            coverFile = coverName,
            sha256 = sha256,
            readingStatus = ReadingStatus.UNREAD.name,
            isEncrypted = encrypted,
        )
        database.documentDao().upsert(entity)
        return ImportOutcome.Imported(entity.toSummary())
    }

    private fun archiveErrorCode(error: Throwable): String {
        val message = error.message.orEmpty()
        return when {
            message.contains("password", ignoreCase = true) -> "encrypted"
            message.contains("unsafe", ignoreCase = true) -> "unsafe"
            message.contains("safety limit", ignoreCase = true) -> "too_large"
            else -> "corrupt"
        }
    }

    private fun imageBounds(bytes: ByteArray): Pair<Int, Int>? {
        val options = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        runCatching { BitmapFactory.decodeByteArray(bytes, 0, bytes.size, options) }
        val width = options.outWidth
        val height = options.outHeight
        return if (width > 0 && height > 0) width to height else null
    }

    private fun decodeSampled(bytes: ByteArray, reqWidth: Int, reqHeight: Int): Bitmap? {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
        var sample = 1
        while (bounds.outWidth / (sample * 2) >= reqWidth && bounds.outHeight / (sample * 2) >= reqHeight) {
            sample *= 2
        }
        val options = BitmapFactory.Options().apply { inSampleSize = sample }
        return runCatching { BitmapFactory.decodeByteArray(bytes, 0, bytes.size, options) }.getOrNull()
    }

    private fun writeCover(id: String, bitmap: Bitmap): String? {
        val out = ByteArrayOutputStream()
        val format = if (bitmap.hasAlpha()) Bitmap.CompressFormat.PNG else Bitmap.CompressFormat.JPEG
        val quality = if (format == Bitmap.CompressFormat.PNG) 92 else 86
        if (!bitmap.compress(format, quality, out)) return null
        val name = if (format == Bitmap.CompressFormat.PNG) "cover_$id.png" else "cover_$id.jpg"
        FileUtils.atomicWrite(File(coversDir, name), out.toByteArray(), fsync = true)
        return name
    }

    private fun renderImageCover(id: String, bytes: ByteArray, width: Int, height: Int): String? {
        val targetWidth = 360
        val targetHeight = ((targetWidth.toFloat() * height / width).toInt()).coerceIn(80, 720)
        val bitmap = decodeSampled(bytes, targetWidth, targetHeight) ?: return null
        return try {
            writeCover(id, bitmap)
        } catch (_: Exception) {
            null
        } finally {
            if (!bitmap.isRecycled) bitmap.recycle()
        }
    }

    private fun renderComicCover(id: String, bytes: ByteArray, formatId: String, firstPage: Int): String? {
        val page = PulpCore.extractArchiveEntry(bytes, formatId, firstPage).getOrNull() ?: return null
        val bounds = imageBounds(page) ?: return null
        return renderImageCover(id, page, bounds.first, bounds.second)
    }

    /** Uses the first embedded image of a reflowable book as its library cover when decodable. */
    private fun renderReflowCover(id: String, doc: dev.pumpkinlabs.pulp.core.rust.ReflowDocument): String? {
        val image = doc.images.firstOrNull { ReflowFormats.coverExtensionFor(it.mime) != null } ?: return null
        val ext = ReflowFormats.coverExtensionFor(image.mime) ?: return null
        return try {
            val name = "cover_$id.$ext"
            FileUtils.atomicWrite(File(coversDir, name), image.data, fsync = true)
            name
        } catch (_: Exception) {
            null
        }
    }

    private fun renderCover(id: String, session: PdfSession): String? {
        val first: PageSizePt = session.pageSizesPt.firstOrNull() ?: return null
        val width = 360
        val height = ((width.toFloat() * first.height / first.width).toInt()).coerceIn(80, 720)
        val bitmap: Bitmap = try {
            kotlinx.coroutines.runBlocking { session.renderPage(0, width, height) }
        } catch (_: Exception) {
            null
        } ?: return null
        return try {
            val out = ByteArrayOutputStream()
            if (!bitmap.compress(Bitmap.CompressFormat.PNG, 92, out)) return null
            val name = "cover_$id.png"
            FileUtils.atomicWrite(File(coversDir, name), out.toByteArray(), fsync = true)
            name
        } catch (_: Exception) {
            null
        } finally {
            if (!bitmap.isRecycled) bitmap.recycle()
        }
    }

    suspend fun saveProgress(documentId: String, pageIndex: Int, pageFraction: Float, progress: Float) =
        withContext(Dispatchers.IO) {
            val now = System.currentTimeMillis()
            val status = when {
                progress >= 0.995f -> ReadingStatus.FINISHED.name
                progress > 0f -> ReadingStatus.IN_PROGRESS.name
                else -> ReadingStatus.UNREAD.name
            }
            database.documentDao().updateProgress(
                id = documentId,
                page = pageIndex.coerceAtLeast(0),
                fraction = pageFraction.coerceIn(0f, 1f),
                progress = progress.coerceIn(0f, 1f),
                status = status,
                openedAt = now,
            )
        }

    suspend fun touchOpened(documentId: String) = withContext(Dispatchers.IO) {
        database.documentDao().touchOpened(documentId, System.currentTimeMillis())
    }

    suspend fun setFavorite(documentId: String, favorite: Boolean) = withContext(Dispatchers.IO) {
        database.documentDao().setFavorite(documentId, favorite, System.currentTimeMillis())
    }

    suspend fun deleteDocument(documentId: String) = withContext(Dispatchers.IO) {
        database.documentDao().softDelete(documentId, System.currentTimeMillis())
    }

    suspend fun restoreDocument(documentId: String) = withContext(Dispatchers.IO) {
        database.documentDao().restore(documentId, System.currentTimeMillis())
    }

    /** Toggles a bookmark for [pageIndex] and returns true when it was added. */
    suspend fun toggleBookmark(documentId: String, pageIndex: Int): Boolean = withContext(Dispatchers.IO) {
        val dao = database.studyDao()
        val existing = dao.getBookmarks(documentId).firstOrNull { it.pageIndex == pageIndex && it.kind == BookmarkKind.BOOKMARK.name }
        if (existing != null) {
            dao.deleteBookmark(existing.id)
            false
        } else {
            dao.upsertBookmark(
                BookmarkEntity(
                    id = UUID.randomUUID().toString(),
                    documentId = documentId,
                    pageIndex = pageIndex,
                    label = "",
                    kind = BookmarkKind.BOOKMARK.name,
                    createdAt = System.currentTimeMillis(),
                ),
            )
            true
        }
    }

    fun observeNotes(documentId: String?): Flow<List<NoteEntity>> =
        if (documentId == null) {
            database.studyDao().observeAllNotes()
        } else {
            database.studyDao().observeNotesForDocument(documentId)
        }

    fun observeFlashcards(documentId: String?): Flow<List<FlashcardEntity>> =
        if (documentId == null) {
            database.studyDao().observeAllFlashcards()
        } else {
            database.studyDao().observeFlashcardsForDocument(documentId)
        }

    fun observeStudySessions(): Flow<List<StudySessionEntity>> = database.studyDao().observeRecentSessions()

    suspend fun saveNote(note: NoteEntity) = withContext(Dispatchers.IO) { database.studyDao().upsertNote(note) }

    suspend fun deleteNote(id: String) = withContext(Dispatchers.IO) { database.studyDao().deleteNote(id) }

    suspend fun saveFlashcard(card: FlashcardEntity) = withContext(Dispatchers.IO) {
        database.studyDao().upsertFlashcard(card)
    }

    suspend fun deleteFlashcard(id: String) = withContext(Dispatchers.IO) { database.studyDao().deleteFlashcard(id) }

    suspend fun allNotes(): List<NoteEntity> = withContext(Dispatchers.IO) { database.studyDao().getAllNotes() }

    suspend fun allFlashcards(): List<FlashcardEntity> =
        withContext(Dispatchers.IO) { database.studyDao().getAllFlashcards() }

    /** Starts a study session row and returns its id so the screen can close it when it leaves. */
    suspend fun startStudySession(documentId: String?): String = withContext(Dispatchers.IO) {
        val id = UUID.randomUUID().toString()
        database.studyDao().upsertSession(
            StudySessionEntity(id = id, documentId = documentId, startedAt = System.currentTimeMillis()),
        )
        id
    }

    /** Closes a study session, storing its wall-clock duration in seconds. */
    suspend fun endStudySession(id: String, pagesVisited: Int = 0) = withContext(Dispatchers.IO) {
        val dao = database.studyDao()
        val session = dao.getSession(id) ?: return@withContext
        val now = System.currentTimeMillis()
        dao.upsertSession(
            session.copy(
                endedAt = now,
                durationSeconds = ((now - session.startedAt) / 1000L).coerceAtLeast(0),
                pagesVisited = pagesVisited,
            ),
        )
    }

    /** Finds a sidecar subtitle document whose base name matches [document], for media playback. */
    suspend fun findSidecarSubtitle(document: DocumentSummary): DocumentSummary? = withContext(Dispatchers.IO) {
        val base = document.title.substringBeforeLast('.').trim().lowercase()
        if (base.isBlank()) return@withContext null
        database.documentDao().getActive()
            .map { it.toSummary() }
            .filter { it.id != document.id && ReflowFormats.kindFor(it.mimeType) == DocumentKind.SUBTITLE }
            .firstOrNull { candidate ->
                val other = candidate.title.substringBeforeLast('.').trim().lowercase()
                other == base ||
                    other.startsWith("$base.") ||
                    other.startsWith("$base ") ||
                    other.startsWith("$base-") ||
                    other.startsWith("${base}_") ||
                    other.endsWith(" $base")
            }
    }

    /** Toggles a timed bookmark at [seconds] for a media document and returns true when added. */
    suspend fun toggleMediaBookmark(documentId: String, seconds: Int): Boolean = withContext(Dispatchers.IO) {
        val dao = database.studyDao()
        val existing = dao.getBookmarks(documentId).firstOrNull { it.pageIndex == seconds && it.kind == MEDIA_BOOKMARK_KIND }
        if (existing != null) {
            dao.deleteBookmark(existing.id)
            false
        } else {
            dao.upsertBookmark(
                BookmarkEntity(
                    id = UUID.randomUUID().toString(),
                    documentId = documentId,
                    pageIndex = seconds.coerceAtLeast(0),
                    label = "",
                    kind = MEDIA_BOOKMARK_KIND,
                    createdAt = System.currentTimeMillis(),
                ),
            )
            true
        }
    }

    /** Fills in metadata for an encrypted document once the user supplies its password. */
    suspend fun updateAfterUnlock(documentId: String, session: PdfSession) = withContext(Dispatchers.IO) {
        val dao = database.documentDao()
        val entity = dao.get(documentId) ?: return@withContext
        val meta = session.metadata
        val cover = if (entity.coverFile == null) runCatching { renderCover(documentId, session) }.getOrNull() else entity.coverFile
        val title = meta.title.trim().takeIf { it.isNotEmpty() && it.length <= 180 } ?: entity.title
        dao.upsert(
            entity.copy(
                title = title,
                author = meta.author.take(200),
                pageCount = session.pageCount,
                coverFile = cover,
                isEncrypted = true,
                lastModifiedAt = System.currentTimeMillis(),
            ),
        )
    }

    private fun queryNameAndSize(uri: Uri): Pair<String?, Long> {
        var name: String? = null
        var size = 0L
        runCatching {
            appContext.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE), null, null, null)?.use { cursor ->
                if (cursor.moveToFirst()) {
                    val nameIdx = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                    val sizeIdx = cursor.getColumnIndex(OpenableColumns.SIZE)
                    if (nameIdx >= 0) name = cursor.getString(nameIdx)
                    if (sizeIdx >= 0 && !cursor.isNull(sizeIdx)) size = cursor.getLong(sizeIdx)
                }
            }
        }
        return name to size
    }

    private fun openInput(uri: Uri, isContent: Boolean): java.io.InputStream? =
        if (isContent) appContext.contentResolver.openInputStream(uri)
        else uri.path?.let { File(it).inputStream() }

    companion object {
        /** Bookmark kind stored for timed media bookmarks (schema stays a plain string). */
        const val MEDIA_BOOKMARK_KIND = "MEDIA"

        /** "The Art of Reading.pdf" → "The Art of Reading"; underscores/dashes become spaces. */
        fun titleFromFileName(displayName: String): String {
            val base = displayName.substringAfterLast('/').substringAfterLast('\\')
            val withoutExt = if (base.startsWith(".")) "" else base.substringBeforeLast('.', base)
            val cleaned = withoutExt.replace('_', ' ').replace(Regex("\\s+"), " ").trim()
            return cleaned.ifBlank { "Untitled" }.take(180)
        }
    }
}

private fun DocumentEntity.toSummary(): DocumentSummary = DocumentSummary(
    id = id,
    title = title,
    author = author,
    subject = subject,
    uri = uri,
    mode = runCatching { DocumentMode.valueOf(mode) }.getOrDefault(DocumentMode.REFERENCE),
    localPath = localPath,
    mimeType = mimeType,
    sizeBytes = sizeBytes,
    pageCount = pageCount,
    addedAt = addedAt,
    lastOpenedAt = lastOpenedAt,
    lastModifiedAt = lastModifiedAt,
    lastPage = lastPage,
    lastPageFraction = lastPageFraction,
    readingProgress = readingProgress,
    favorite = favorite,
    collectionId = collectionId,
    tags = emptyList(),
    coverFile = coverFile,
    sha256 = sha256,
    readingStatus = runCatching { ReadingStatus.valueOf(readingStatus) }.getOrDefault(ReadingStatus.UNREAD),
    deletedAt = deletedAt,
    isEncrypted = isEncrypted,
    hasSignatures = hasSignatures,
    hasForms = hasForms,
)

/** SHA-256 helpers shared with the annotation store. */
internal fun sha256Hex(bytes: ByteArray): String = Hashing.sha256Hex(bytes)

internal fun sha256Hex(text: String): String = Hashing.sha256Hex(text)
