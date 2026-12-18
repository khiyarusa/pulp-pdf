package dev.pumpkinlabs.pulp.core.data.data

import android.content.Context
import android.net.Uri
import androidx.documentfile.provider.DocumentFile
import androidx.room.withTransaction
import dev.pumpkinlabs.pulp.core.common.backup.BackupCrypto
import dev.pumpkinlabs.pulp.core.common.backup.BackupCryptoException
import dev.pumpkinlabs.pulp.core.common.backup.BackupEntryInfo
import dev.pumpkinlabs.pulp.core.common.backup.BackupKind
import dev.pumpkinlabs.pulp.core.common.backup.BackupManifest
import dev.pumpkinlabs.pulp.core.common.backup.BackupPaths
import dev.pumpkinlabs.pulp.core.common.backup.BackupPreview
import dev.pumpkinlabs.pulp.core.common.backup.BackupVerifier
import dev.pumpkinlabs.pulp.core.common.backup.Hashing
import dev.pumpkinlabs.pulp.core.common.backup.PulpJson
import dev.pumpkinlabs.pulp.core.common.backup.RestoreSelection
import dev.pumpkinlabs.pulp.core.common.backup.toJson
import dev.pumpkinlabs.pulp.core.common.model.AppPreferences
import dev.pumpkinlabs.pulp.core.common.model.CollectionSummary
import dev.pumpkinlabs.pulp.core.common.model.DocumentMode
import dev.pumpkinlabs.pulp.core.common.model.DocumentSummary
import dev.pumpkinlabs.pulp.core.data.db.BackupHistoryEntity
import dev.pumpkinlabs.pulp.core.data.db.BookmarkEntity
import dev.pumpkinlabs.pulp.core.data.db.FlashcardEntity
import dev.pumpkinlabs.pulp.core.data.db.NoteEntity
import dev.pumpkinlabs.pulp.core.data.db.OcrPageEntity
import dev.pumpkinlabs.pulp.core.data.db.PulpDatabase
import dev.pumpkinlabs.pulp.core.data.db.StudySessionEntity
import dev.pumpkinlabs.pulp.core.data.db.TextSnippetEntity
import dev.pumpkinlabs.pulp.core.data.util.FileUtils
import dev.pumpkinlabs.pulp.core.pdf.engine.PdfSource
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.encodeToString
import java.io.BufferedInputStream
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.IOException
import java.io.InputStream
import java.security.MessageDigest
import java.util.UUID
import java.util.zip.ZipEntry
import java.util.zip.ZipFile
import java.util.zip.ZipOutputStream

class BackupException(message: String, cause: Throwable? = null) : Exception(message, cause)
class BackupPasswordRequiredException : Exception("This backup is encrypted. Enter its passphrase to continue.")

data class RestoreResult(
    val documents: Int = 0,
    val annotations: Int = 0,
    val notes: Int = 0,
    val flashcards: Int = 0,
    val bookmarks: Int = 0,
    val ocrPages: Int = 0,
    val settingsRestored: Boolean = false,
    val warnings: List<String> = emptyList(),
)

data class InternalSnapshotInfo(
    val file: File,
    val name: String,
    val sizeBytes: Long,
    val modifiedAt: Long,
)

/**
 * Local-only backup and restore engine.
 *
 * Package layout: a ZIP containing manifest.json (format version, counts, SHA-256 and size of
 * every entry), JSON metadata, checksummed annotation payload files, optional covers, and
 * optionally managed PDF copies. Optional package encryption is PBKDF2-HMAC-SHA256 + AES-256-GCM.
 * All files are built in temporary files and verified before being copied to the destination.
 */
class BackupManager(
    private val appContext: Context,
    private val database: PulpDatabase,
    private val annotationStore: AnnotationStore,
    private val settings: SettingsRepository,
    private val appVersion: String,
) {
    private val tmpDir = File(appContext.cacheDir, "backup-tmp").apply { mkdirs() }
    private val recoveryDir = File(appContext.filesDir, "recovery").apply { mkdirs() }
    private val libraryDir = File(appContext.filesDir, "library").apply { mkdirs() }
    private val coversDir = File(appContext.filesDir, "covers").apply { mkdirs() }

    // ---------------------------------------------------------------------------------------
    // Creating backups
    // ---------------------------------------------------------------------------------------

    /** Builds a verified package in a temporary file. Caller must delete the returned file. */
    private suspend fun buildPackage(
        includeDocuments: Boolean,
        kind: BackupKind,
        encrypted: Boolean,
        note: String,
        destinationHint: String,
    ): File = withContext(Dispatchers.IO) {
        val plainZip = File.createTempFile("pulp-plain-", ".zip", tmpDir)
        val manifest: BackupManifest
        try {
            manifest = buildPlainZip(plainZip, includeDocuments, kind, encrypted, note)
            val errors = verifyZip(plainZip, manifest)
            if (errors.isNotEmpty()) {
                throw BackupException("Backup verification failed: ${errors.first()}")
            }
        } catch (e: Exception) {
            plainZip.delete()
            throw e
        }
        plainZip
    }

    private suspend fun buildPlainZip(
        target: File,
        includeDocuments: Boolean,
        kind: BackupKind,
        encrypted: Boolean,
        note: String,
    ): BackupManifest {
        val docDao = database.documentDao()
        val activeDocs = docDao.getActive().map { it.toSummary() }
        val activeIds = activeDocs.map { it.id }.toSet()
        val collections = database.collectionDao().getAll().map { it.toSummary() }
        val annotationRecords = database.annotationDao().getAll()
            .filter { it.documentId in activeIds }
            .map { a ->
                AnnotationBackupRecord(
                    id = a.id, documentId = a.documentId, pageIndex = a.pageIndex, type = a.type, text = a.text,
                    colorArgb = a.colorArgb, zIndex = a.zIndex, payloadFile = a.payloadFile,
                    createdAt = a.createdAt, updatedAt = a.updatedAt,
                )
            }
        val study = StudyBackup(
            notes = database.studyDao().getAllNotes().map { it.toModel() },
            flashcards = database.studyDao().getAllFlashcards().map { it.toModel() },
            bookmarks = database.studyDao().getAllBookmarks().filter { it.documentId in activeIds }.map { it.toModel() },
            snippets = database.studyDao().getAllSnippets().filter { it.documentId in activeIds }.map { it.toModel() },
            sessions = database.studyDao().getAllSessions().map { it.toModel() },
            ocrPages = database.studyDao().getAllOcrPages().filter { it.documentId in activeIds }.map {
                OcrBackupRecord(it.documentId, it.pageIndex, it.language, it.text, it.wordsJson, it.meanConfidence, it.recognizedAt)
            },
        )
        val prefs = settings.current()
        val entries = ArrayList<BackupEntryInfo>()
        val payloadBase = annotationStore.payloadBaseDir()
        var includedDocFiles = 0
        ZipOutputStream(FileOutputStream(target).buffered(128 * 1024)).use { zip ->
            fun putBytes(name: String, bytes: ByteArray) {
                val info = BackupEntryInfo(name, bytes.size.toLong(), Hashing.sha256Hex(bytes))
                zip.putNextEntry(ZipEntry(name))
                zip.write(bytes)
                zip.closeEntry()
                entries.add(info)
            }
            putBytes(BackupPaths.DOCUMENTS_JSON, PulpJson.encodeToString(activeDocs).toByteArray(Charsets.UTF_8))
            putBytes(BackupPaths.COLLECTIONS_JSON, PulpJson.encodeToString(collections).toByteArray(Charsets.UTF_8))
            putBytes(BackupPaths.ANNOTATIONS_JSON, PulpJson.encodeToString(AnnotationsBackup(annotationRecords)).toByteArray(Charsets.UTF_8))
            putBytes(BackupPaths.STUDY_JSON, PulpJson.encodeToString(study).toByteArray(Charsets.UTF_8))
            putBytes(BackupPaths.SETTINGS_JSON, PulpJson.encodeToString(prefs).toByteArray(Charsets.UTF_8))

            // Annotation payload files (only for active documents and existing files).
            val validPayload = annotationRecords.map { it.payloadFile }.toSet()
            for (record in annotationRecords) {
                val file = FileUtils.safeResolve(payloadBase, record.payloadFile) ?: continue
                if (!file.exists() || record.payloadFile !in validPayload) continue
                val entryName = BackupPaths.ANNOTATION_FILES + record.payloadFile
                if (entries.any { it.path == entryName }) continue
                entries.add(putFileStream(zip, entryName, file))
            }

            // Covers (small PNG thumbnails).
            for (doc in activeDocs) {
                val cover = doc.coverFile?.let { FileUtils.safeResolve(coversDir, it) }
                if (cover != null && cover.exists()) {
                    val entryName = BackupPaths.COVER_FILES + doc.id + ".png"
                    entries.add(putFileStream(zip, entryName, cover))
                }
            }

            // Optional managed PDF files.
            if (includeDocuments) {
                for (doc in activeDocs) {
                    if (doc.mode != DocumentMode.MANAGED) continue
                    val file = doc.localPath?.let { File(it) }
                    if (file == null || !file.exists()) continue
                    val entryName = BackupPaths.DOCUMENT_FILES + doc.id + ".pdf"
                    entries.add(putFileStream(zip, entryName, file))
                    includedDocFiles++
                }
            }

            val manifest = BackupManifest(
                formatVersion = BackupManifest.CURRENT_FORMAT_VERSION,
                appVersion = appVersion,
                createdAtEpochMs = System.currentTimeMillis(),
                databaseSchemaVersion = PulpDatabase.SCHEMA_VERSION,
                kind = kind,
                encrypted = encrypted,
                includesDocuments = includeDocuments && includedDocFiles > 0,
                documentCount = activeDocs.size,
                annotationCount = annotationRecords.size,
                noteCount = study.notes.size,
                flashcardCount = study.flashcards.size,
                bookmarkCount = study.bookmarks.size,
                entries = entries,
                note = note.take(300),
            )
            zip.putNextEntry(ZipEntry(BackupManifest.MANIFEST_PATH))
            zip.write(manifest.toJson().toByteArray(Charsets.UTF_8))
            zip.closeEntry()
            return manifest
        }
    }

    private fun putFileStream(zip: ZipOutputStream, name: String, file: File): BackupEntryInfo {
        val digest = MessageDigest.getInstance("SHA-256")
        var size = 0L
        zip.putNextEntry(ZipEntry(name))
        FileInputStream(file).use { input ->
            val buf = ByteArray(128 * 1024)
            while (true) {
                val n = input.read(buf)
                if (n < 0) break
                zip.write(buf, 0, n)
                digest.update(buf, 0, n)
                size += n
            }
        }
        zip.closeEntry()
        return BackupEntryInfo(name, size, Hashing.toHex(digest.digest()))
    }

    private fun readManifest(zip: ZipFile): BackupManifest {
        val entry = zip.getEntry(BackupManifest.MANIFEST_PATH) ?: throw BackupException("Backup manifest is missing")
        val bytes = zip.getInputStream(entry).use { it.readLimited(2 * 1024 * 1024) }
        return runCatching { parseManifest(String(bytes, Charsets.UTF_8)) }
            .getOrElse { throw BackupException("Backup manifest is malformed", it) }
    }

    private fun parseManifest(json: String): BackupManifest = PulpJson.decodeFromString(json)

    /** Streaming verification of every manifest entry against the ZIP. */
    private fun verifyZip(zipFile: File, manifest: BackupManifest): List<String> {
        val errors = ArrayList<String>()
        if (manifest.formatVersion != BackupManifest.CURRENT_FORMAT_VERSION) errors.add("Unsupported backup format version ${manifest.formatVersion}")
        if (manifest.entries.isEmpty()) errors.add("Backup contains no entries")
        val seen = HashSet<String>()
        var totalSize = 0L
        ZipFile(zipFile).use { zip ->
            for (entry in manifest.entries) {
                if (!seen.add(entry.path)) {
                    errors.add("Duplicate entry ${entry.path}")
                    continue
                }
                if (entry.path.startsWith("/") || entry.path.contains("..") || entry.path.contains('\\')) {
                    errors.add("Unsafe entry path ${entry.path}")
                    continue
                }
                if (!Hashing.isHexSha256(entry.sha256)) {
                    errors.add("Invalid checksum format for ${entry.path}")
                    continue
                }
                totalSize += entry.sizeBytes
                if (totalSize > MAX_RESTORE_BYTES) {
                    errors.add("Backup expands beyond the 4 GB safety limit")
                    break
                }
                val ze = zip.getEntry(entry.path)
                if (ze == null) {
                    errors.add("Missing entry ${entry.path}")
                    continue
                }
                val digest = MessageDigest.getInstance("SHA-256")
                var size = 0L
                try {
                    zip.getInputStream(ze).use { input ->
                        val buf = ByteArray(128 * 1024)
                        while (true) {
                            val n = input.read(buf)
                            if (n < 0) break
                            size += n
                            if (size > entry.sizeBytes + 1 || size > MAX_RESTORE_BYTES) throw IOException("entry larger than declared")
                            digest.update(buf, 0, n)
                        }
                    }
                } catch (e: IOException) {
                    errors.add("Could not read ${entry.path}")
                    continue
                }
                if (size != entry.sizeBytes) errors.add("Size mismatch for ${entry.path}")
                if (Hashing.toHex(digest.digest()) != entry.sha256) errors.add("Checksum mismatch for ${entry.path}")
            }
        }
        return errors
    }

    /** Creates a manual backup and writes it to a user-selected SAF document URI. */
    suspend fun writeManualBackupToUri(
        uri: Uri,
        passphrase: CharArray?,
        includeDocuments: Boolean,
        note: String = "",
    ): BackupHistoryEntity = withContext(Dispatchers.IO) {
        val plain = buildPackage(includeDocuments, BackupKind.MANUAL, encrypted = passphrase != null, note = note, destinationHint = uri.toString())
        var encryptedFile: File? = null
        val finalFile: File
        try {
            finalFile = if (passphrase != null) {
                val enc = File.createTempFile("pulp-enc-", ".pulpbackup", tmpDir)
                encryptedFile = enc
                FileInputStream(plain).use { input ->
                    FileOutputStream(enc).use { out ->
                        BackupCrypto.encryptStreaming(input, out, passphrase)
                    }
                }
                enc
            } else plain
            val out = appContext.contentResolver.openOutputStream(uri, "wt") ?: throw BackupException("The destination file could not be opened")
            out.use { output ->
                FileInputStream(finalFile).use { input -> FileUtils.copyStream(input, output) }
                output.flush()
            }
            val now = System.currentTimeMillis()
            val history = BackupHistoryEntity(
                id = UUID.randomUUID().toString(),
                fileName = uri.lastPathSegment?.substringAfterLast('/') ?: "pulp-backup.pulpbackup",
                createdAt = now,
                sizeBytes = finalFile.length(),
                kind = BackupKind.MANUAL.name,
                encrypted = passphrase != null,
                verified = true,
                location = uri.toString(),
                note = note,
            )
            database.studyDao().upsertBackupHistory(history)
            history
        } finally {
            plain.delete()
            encryptedFile?.delete()
            passphrase?.fill('\u0000')
        }
    }

    /** Builds, verifies and atomically saves a manual backup to a local file (used by tests/tools). */
    suspend fun writeManualBackupToFile(
        destination: File,
        passphrase: CharArray?,
        includeDocuments: Boolean,
        note: String = "",
        kind: BackupKind = BackupKind.MANUAL,
    ): BackupHistoryEntity = withContext(Dispatchers.IO) {
        val plain = buildPackage(includeDocuments, kind, encrypted = passphrase != null, note = note, destinationHint = destination.path)
        var encryptedFile: File? = null
        try {
            destination.parentFile?.mkdirs()
            if (passphrase != null) {
                val enc = File.createTempFile("pulp-enc-", ".pulpbackup", tmpDir)
                encryptedFile = enc
                FileInputStream(plain).use { input ->
                    FileOutputStream(enc).use { out -> BackupCrypto.encryptStreaming(input, out, passphrase) }
                }
                FileUtils.atomicWriteStream(destination, fsync = true) { out -> FileInputStream(enc).use { FileUtils.copyStream(it, out) } }
            } else {
                FileUtils.atomicWriteStream(destination, fsync = true) { out -> FileInputStream(plain).use { FileUtils.copyStream(it, out) } }
            }
            val history = BackupHistoryEntity(
                id = UUID.randomUUID().toString(),
                fileName = destination.name,
                createdAt = System.currentTimeMillis(),
                sizeBytes = destination.length(),
                kind = kind.name,
                encrypted = passphrase != null,
                verified = true,
                location = destination.absolutePath,
                note = note,
            )
            database.studyDao().upsertBackupHistory(history)
            history
        } finally {
            plain.delete()
            encryptedFile?.delete()
            passphrase?.fill('\u0000')
        }
    }

    // ---------------------------------------------------------------------------------------
    // Internal recovery snapshots
    // ---------------------------------------------------------------------------------------

    suspend fun createInternalSnapshot(kind: BackupKind = BackupKind.INTERNAL_RECOVERY): BackupHistoryEntity = withContext(Dispatchers.IO) {
        recoveryDir.mkdirs()
        val stamp = System.currentTimeMillis()
        val file = File(recoveryDir, "pulp-snapshot-${stamp}.pulpbackup")
        val plain = buildPackage(includeDocuments = false, kind = kind, encrypted = false, note = "Internal recovery snapshot", destinationHint = file.path)
        try {
            FileUtils.atomicWriteStream(file, fsync = true) { out -> FileInputStream(plain).use { FileUtils.copyStream(it, out) } }
        } finally {
            plain.delete()
        }
        val history = BackupHistoryEntity(
            id = UUID.randomUUID().toString(),
            fileName = file.name,
            createdAt = stamp,
            sizeBytes = file.length(),
            kind = kind.name,
            encrypted = false,
            verified = true,
            location = file.absolutePath,
            note = "Internal recovery snapshot",
        )
        database.studyDao().upsertBackupHistory(history)
        pruneInternalSnapshots(settings.current().backupRetention.coerceIn(1, 20))
        history
    }

    private fun pruneInternalSnapshots(retention: Int) {
        val files = internalSnapshotFiles()
        files.drop(retention).forEach { runCatching { it.file.delete() } }
    }

    fun internalSnapshotFiles(): List<InternalSnapshotInfo> {
        val files = recoveryDir.listFiles()?.filter { it.isFile && it.name.endsWith(".pulpbackup") } ?: emptyList()
        return files.sortedByDescending { it.lastModified() }.map { InternalSnapshotInfo(it, it.name, it.length(), it.lastModified()) }
    }

    /** Scheduled worker entry point: creates an internal snapshot and, when configured and not encrypted, an external copy. */
    suspend fun runScheduledBackup(): BackupHistoryEntity {
        val snapshot = createInternalSnapshot(BackupKind.SCHEDULED)
        val prefs = settings.current()
        val folder = prefs.backupFolderUri
        if (!folder.isNullOrBlank() && !prefs.backupEncrypt) {
            val tree = DocumentFile.fromTreeUri(appContext, Uri.parse(folder))
            if (tree != null && tree.canWrite()) {
                val name = "pulp-backup-${timestampForFile()}.pulpbackup"
                val docFile = tree.createFile("application/octet-stream", name)
                if (docFile != null) {
                    try {
                        val history = writeManualBackupToUri(docFile.uri, null, prefs.backupIncludeDocuments, note = "Scheduled backup")
                        return history
                    } catch (_: Exception) {
                        // Internal snapshot already succeeded; scheduled external failure is reported next run.
                    }
                }
            }
        }
        return snapshot
    }

    fun timestampForFile(): String {
        val now = java.util.Calendar.getInstance()
        return String.format(
            java.util.Locale.US, "%04d%02d%02d-%02d%02d%02d",
            now.get(java.util.Calendar.YEAR), now.get(java.util.Calendar.MONTH) + 1, now.get(java.util.Calendar.DAY_OF_MONTH),
            now.get(java.util.Calendar.HOUR_OF_DAY), now.get(java.util.Calendar.MINUTE), now.get(java.util.Calendar.SECOND),
        )
    }

    // ---------------------------------------------------------------------------------------
    // Inspection and restore
    // ---------------------------------------------------------------------------------------

    private class OpenedArchive(val zipFile: ZipFile, val tempDecrypted: File?, val manifest: BackupManifest, val errors: List<String>)

    private suspend fun openArchive(packageFile: File, passphrase: CharArray?): OpenedArchive = withContext(Dispatchers.IO) {
        if (!packageFile.exists()) throw BackupException("Backup file not found")
        if (packageFile.length() > MAX_PACKAGE_BYTES) throw BackupException("Backup file exceeds the 4 GB safety limit")
        val head = ByteArray(4)
        FileInputStream(packageFile).use { it.read(head) }
        val encrypted = head.size == 4 && Hashing.toHex(head) == "504c5042"
        var tempDecrypted: File? = null
        val zipFile: File = if (encrypted) {
            if (passphrase == null) throw BackupPasswordRequiredException()
            val tmp = File.createTempFile("pulp-restore-", ".zip", tmpDir)
            tempDecrypted = tmp
            try {
                FileInputStream(packageFile).use { input ->
                    FileOutputStream(tmp).use { out ->
                        BackupCrypto.decryptStreaming(input, out, passphrase.copyOf())
                    }
                }
                tmp
            } catch (e: BackupCryptoException) {
                tmp.delete()
                throw e
            } catch (e: Exception) {
                tmp.delete()
                throw BackupException("The encrypted backup could not be decrypted", e)
            }
        } else packageFile
        try {
            val zip = ZipFile(zipFile)
            val manifest = readManifest(zip)
            val errors = verifyZip(zipFile, manifest)
            OpenedArchive(zip, tempDecrypted, manifest, errors)
        } catch (e: Exception) {
            tempDecrypted?.delete()
            if (e is BackupException) throw e
            throw BackupException("This file is not a valid Pulp backup package", e)
        }
    }

    private fun OpenedArchive.close() {
        runCatching { zipFile.close() }
        tempDecrypted?.let { runCatching { it.delete() } }
    }

    suspend fun inspectPackage(packageFile: File, passphrase: CharArray?): BackupPreview = withContext(Dispatchers.IO) {
        val archive = openArchive(packageFile, passphrase)
        try {
            BackupPreview(
                manifest = archive.manifest,
                verificationErrors = archive.errors,
                compatible = archive.manifest.formatVersion == BackupManifest.CURRENT_FORMAT_VERSION,
            )
        } finally {
            archive.close()
        }
    }

    suspend fun restorePackage(
        packageFile: File,
        passphrase: CharArray?,
        selection: RestoreSelection,
        replaceExisting: Boolean = false,
        onProgress: ((String) -> Unit)? = null,
    ): RestoreResult = withContext(Dispatchers.IO) {
        val archive = openArchive(packageFile, passphrase)
        try {
            if (archive.errors.isNotEmpty()) {
                throw BackupException("Backup integrity check failed: ${archive.errors.first()}")
            }
            val zip = archive.zipFile
            fun <T> readJson(path: String, deserializer: (String) -> T, fallback: T): T {
                val entry = zip.getEntry(path) ?: return fallback
                val text = zip.getInputStream(entry).use { String(it.readLimited(256L * 1024 * 1024), Charsets.UTF_8) }
                return runCatching { deserializer(text) }.getOrElse { throw BackupException("Backup entry $path is malformed", it) }
            }
            val documents: List<DocumentSummary> = readJson(BackupPaths.DOCUMENTS_JSON, { PulpJson.decodeFromString<List<DocumentSummary>>(it) }, emptyList())
            val collections: List<CollectionSummary> = readJson(BackupPaths.COLLECTIONS_JSON, { PulpJson.decodeFromString<List<CollectionSummary>>(it) }, emptyList())
            val annotationsBackup: AnnotationsBackup = readJson(BackupPaths.ANNOTATIONS_JSON, { PulpJson.decodeFromString<AnnotationsBackup>(it) }, AnnotationsBackup())
            val study: StudyBackup = readJson(BackupPaths.STUDY_JSON, { PulpJson.decodeFromString<StudyBackup>(it) }, StudyBackup())
            val prefs: AppPreferences? = if (zip.getEntry(BackupPaths.SETTINGS_JSON) != null) {
                readJson(BackupPaths.SETTINGS_JSON, { PulpJson.decodeFromString<AppPreferences>(it) }, AppPreferences())
            } else null
            val warnings = ArrayList<String>()

            // 1. Clear selected categories for a full restore.
            if (replaceExisting) {
                onProgress?.invoke("Clearing existing data…")
                if (selection.documents) {
                    database.documentDao().deleteAll()
                    annotationStore.deleteAll()
                }
                if (selection.collections) database.collectionDao().deleteAll()
                if (selection.annotations && !selection.documents) annotationStore.deleteAll()
                if (selection.study) {
                    database.withTransaction {
                        database.studyDao().deleteAllNotes()
                        database.studyDao().deleteAllFlashcards()
                        database.studyDao().deleteAllBookmarks()
                        database.studyDao().deleteAllSnippets()
                        database.studyDao().deleteAllSessions()
                        database.studyDao().deleteAllOcrPages()
                    }
                }
                if (selection.settings) settings.replaceAll(AppPreferences())
            }

            // 2. Collections.
            var restoredCollections = 0
            if (selection.collections && collections.isNotEmpty()) {
                database.collectionDao().upsertAll(collections.map { CollectionEntityFactory.from(it) })
                restoredCollections = collections.size
            }

            // 3. Documents.
            var restoredDocs = 0
            if (selection.documents && documents.isNotEmpty()) {
                onProgress?.invoke("Restoring documents…")
                val prepared = ArrayList<dev.pumpkinlabs.pulp.core.data.db.DocumentEntity>()
                for (doc in documents) {
                    if (!isSafeId(doc.id)) {
                        warnings.add("A document entry with an unsafe identifier was skipped")
                        continue
                    }
                    val existing = database.documentDao().get(doc.id)
                    var restoredDoc = doc
                    if (doc.mode == DocumentMode.MANAGED) {
                        val entryName = BackupPaths.DOCUMENT_FILES + doc.id + ".pdf"
                        val entry = zip.getEntry(entryName)
                        if (entry != null && selection.includeDocumentFiles) {
                            // The target filename is derived from a hash of the validated id, so a
                            // crafted backup can never escape the private library directory.
                            val target = File(libraryDir, "${Hashing.sha256Hex(doc.id).take(40)}.pdf")
                            extractZipEntryAtomically(zip, entry, target)
                            restoredDoc = doc.copy(localPath = target.absolutePath, uri = target.toURI().toString(), coverFile = doc.coverFile)
                        } else if (existing != null && existing.localPath != null && File(existing.localPath).exists()) {
                            restoredDoc = doc.copy(localPath = existing.localPath, uri = existing.uri)
                        } else {
                            warnings.add("Managed document \"${doc.title}\" was restored without its PDF file. Re-import the original file if needed.")
                        }
                    }
                    // Cover restore.
                    val coverEntry = zip.getEntry(BackupPaths.COVER_FILES + doc.id + ".png")
                    var coverName = doc.coverFile?.takeIf { isSafeCoverName(it) }
                    if (coverEntry != null) {
                        val safeCoverName = "cover_${Hashing.sha256Hex(doc.id).take(32)}.png"
                        val target = File(coversDir, safeCoverName)
                        extractZipEntryAtomically(zip, coverEntry, target)
                        coverName = safeCoverName
                    }
                    prepared.add(restoredDoc.copy(coverFile = coverName).toEntity())
                }
                database.documentDao().upsertAll(prepared)
                restoredDocs = prepared.size
            }

            // 4. Annotations (payload files decoded, checksummed and stored through AnnotationStore).
            var restoredAnnotations = 0
            if (selection.annotations) {
                onProgress?.invoke("Restoring annotations…")
                val knownDocs = database.documentDao().getAll().map { it.id }.toSet()
                val grouped = LinkedHashMap<String, ArrayList<dev.pumpkinlabs.pulp.core.common.model.Annotation>>()
                for (entry in zip.entries().toList()) {
                    val name = entry.name
                    if (!name.startsWith(BackupPaths.ANNOTATION_FILES) || !name.endsWith(".plp")) continue
                    if (entry.size > 64L * 1024L * 1024L) {
                        warnings.add("An annotation payload was skipped because it exceeds the size limit")
                        continue
                    }
                    val bytes = zip.getInputStream(entry).use { it.readLimited(64L * 1024L * 1024L) }
                    val annotation = runCatching { dev.pumpkinlabs.pulp.core.common.annotation.AnnotationPayloadCodec.decode(bytes) }.getOrNull()
                    if (annotation == null) {
                        warnings.add("An annotation payload failed to decode and was skipped")
                        continue
                    }
                    if (annotation.documentId !in knownDocs) continue
                    grouped.getOrPut(annotation.documentId) { ArrayList() }.add(annotation)
                }
                for ((docId, list) in grouped) {
                    annotationStore.persist(docId, emptySet(), list)
                    restoredAnnotations += list.size
                }
            }

            // 5. Study data.
            var restoredNotes = 0
            var restoredCards = 0
            var restoredBookmarks = 0
            var restoredOcr = 0
            if (selection.study) {
                onProgress?.invoke("Restoring study data…")
                val knownDocs = database.documentDao().getAll().map { it.id }.toSet()
                database.withTransaction {
                    if (study.notes.isNotEmpty()) {
                        database.studyDao().upsertNotes(study.notes.map { n ->
                            NoteEntity(
                                id = n.id, documentId = n.documentId, pageIndex = n.pageIndex, chapter = n.chapter,
                                title = n.title, body = n.body, tagsJson = encodeTags(n.tags),
                                createdAt = n.createdAt, updatedAt = n.updatedAt,
                            )
                        })
                        restoredNotes = study.notes.size
                    }
                    if (study.flashcards.isNotEmpty()) {
                        database.studyDao().upsertFlashcards(study.flashcards.map { c ->
                            FlashcardEntity(
                                id = c.id, documentId = c.documentId, pageIndex = c.pageIndex, front = c.front, back = c.back,
                                tagsJson = encodeTags(c.tags), createdAt = c.createdAt, updatedAt = c.updatedAt,
                                dueAt = c.dueAt, intervalDays = c.intervalDays, ease = c.ease, reviews = c.reviews,
                                lapses = c.lapses, lastReviewedAt = c.lastReviewedAt,
                            )
                        })
                        restoredCards = study.flashcards.size
                    }
                    val bookmarks = study.bookmarks.filter { it.documentId in knownDocs }
                    if (bookmarks.isNotEmpty()) {
                        database.studyDao().upsertBookmarks(bookmarks.map { b ->
                            BookmarkEntity(b.id, b.documentId, b.pageIndex, b.label, b.kind.name, b.createdAt)
                        })
                        restoredBookmarks = bookmarks.size
                    }
                    if (study.snippets.isNotEmpty()) {
                        database.studyDao().upsertSnippets(study.snippets.filter { it.documentId in knownDocs }.map { s ->
                            TextSnippetEntity(s.id, s.documentId, s.pageIndex, s.text, s.createdAt)
                        })
                    }
                    if (study.sessions.isNotEmpty()) {
                        database.studyDao().upsertSessions(study.sessions.map { s ->
                            StudySessionEntity(s.id, s.documentId, s.startedAt, s.endedAt, s.durationSeconds, s.pagesVisited)
                        })
                    }
                    val ocr = study.ocrPages.filter { it.documentId in knownDocs }
                    if (ocr.isNotEmpty()) {
                        database.studyDao().upsertOcrPages(ocr.map { o ->
                            OcrPageEntity(o.documentId, o.pageIndex, o.language, o.text, o.wordsJson, o.meanConfidence, o.recognizedAt)
                        })
                        restoredOcr = ocr.size
                    }
                }
            }

            // 6. Settings.
            var settingsRestored = false
            if (selection.settings && prefs != null) {
                settings.replaceAll(prefs)
                settingsRestored = true
            }
            RestoreResult(
                documents = restoredDocs,
                annotations = restoredAnnotations,
                notes = restoredNotes,
                flashcards = restoredCards,
                bookmarks = restoredBookmarks,
                ocrPages = restoredOcr,
                settingsRestored = settingsRestored,
                warnings = warnings,
            )
        } finally {
            archive.close()
        }
    }

    private fun isSafeId(id: String): Boolean = id.length in 1..80 && id.all { it.isLetterOrDigit() || it == '-' || it == '_' }
    private fun isSafeCoverName(name: String): Boolean = name.length in 1..120 && name.all { it.isLetterOrDigit() || it == '_' || it == '-' || it == '.' } && !name.contains("..")

    private fun extractZipEntryAtomically(zip: ZipFile, entry: ZipEntry, target: File) {
        target.parentFile?.mkdirs()
        val tmp = File(target.parentFile, target.name + ".restore.tmp")
        try {
            zip.getInputStream(entry).use { input ->
                FileOutputStream(tmp).use { out ->
                    FileUtils.copyStream(input, out)
                    out.flush()
                    out.fd.sync()
                }
            }
            FileUtils.replaceAtomically(tmp, target)
        } catch (e: Exception) {
            tmp.delete()
            throw BackupException("Could not extract backup entry ${entry.name}", e)
        }
    }

    /** Copies a content URI (user-picked backup file) into a cache temp file with a size cap. */
    suspend fun copyUriToCache(uri: Uri): File = withContext(Dispatchers.IO) {
        val tmp = File.createTempFile("pulp-import-", ".pulpbackup", tmpDir)
        try {
            val input = appContext.contentResolver.openInputStream(uri) ?: throw BackupException("The selected backup could not be opened")
            input.use { inp ->
                FileOutputStream(tmp).use { out ->
                    val copied = FileUtils.copyStream(inp, out)
                    if (copied > MAX_PACKAGE_BYTES) throw BackupException("Backup file exceeds the 4 GB safety limit")
                }
            }
            tmp
        } catch (e: Exception) {
            tmp.delete()
            throw if (e is BackupException) e else BackupException("The selected backup could not be read", e)
        }
    }

    /** Deletes a temporary file returned by [buildPackage]/[copyUriToCache]. */
    fun deleteTemp(file: File) {
        runCatching { file.delete() }
    }

    private fun InputStream.readLimited(limit: Long): ByteArray {
        val out = java.io.ByteArrayOutputStream()
        val buf = ByteArray(64 * 1024)
        var total = 0L
        while (true) {
            val n = read(buf)
            if (n < 0) break
            total += n
            if (total > limit) throw IOException("Entry exceeds limit")
            out.write(buf, 0, n)
        }
        return out.toByteArray()
    }

    private object CollectionEntityFactory {
        fun from(c: CollectionSummary): dev.pumpkinlabs.pulp.core.data.db.CollectionEntity =
            dev.pumpkinlabs.pulp.core.data.db.CollectionEntity(c.id, c.name, c.colorArgb, c.createdAt)
    }

    companion object {
        const val MAX_PACKAGE_BYTES = 4L * 1024L * 1024L * 1024L
        const val MAX_RESTORE_BYTES = 4L * 1024L * 1024L * 1024L
    }
}
