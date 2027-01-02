package dev.pumpkinlabs.pulp.core.data.backup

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
import dev.pumpkinlabs.pulp.core.data.AppLanguage
import dev.pumpkinlabs.pulp.core.data.AppSettings
import dev.pumpkinlabs.pulp.core.data.PageFilterName
import dev.pumpkinlabs.pulp.core.data.ReaderThemeName
import dev.pumpkinlabs.pulp.core.data.ReflowFontName
import dev.pumpkinlabs.pulp.core.data.SettingsStore
import dev.pumpkinlabs.pulp.core.data.db.AnnotationEntity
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
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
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
    private val settings: SettingsStore,
    private val appVersion: String,
) {
    private val tmpDir = File(appContext.cacheDir, "backup-tmp").apply { mkdirs() }
    private val recoveryDir = File(appContext.filesDir, "recovery").apply { mkdirs() }
    private val libraryDir = File(appContext.filesDir, "library").apply { mkdirs() }
    private val coversDir = File(appContext.filesDir, "covers").apply { mkdirs() }
    private val annotationDir = File(appContext.filesDir, "annotations").apply { mkdirs() }
    /** Serializes manual/scheduled backups and restores so snapshots/history cannot race. */
    private val ioMutex = Mutex()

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
        val payloadBase = annotationDir
        val snapshotDir = File(tmpDir, "payload-snapshot-${UUID.randomUUID()}").apply { mkdirs() }
        val payloadSnapshots = LinkedHashMap<String, File>()
        val annotationRecords = run {
            val records = database.annotationDao().getAll()
                .filter { it.documentId in activeIds }
                .map { a ->
                    AnnotationBackupRecord(
                        id = a.id, documentId = a.documentId, pageIndex = a.pageIndex, type = a.type, text = a.text,
                        colorArgb = a.colorArgb, boundsLeft = a.boundsLeft, boundsTop = a.boundsTop,
                        boundsRight = a.boundsRight, boundsBottom = a.boundsBottom, zIndex = a.zIndex,
                        payloadFile = a.payloadFile, payloadSha256 = a.payloadSha256, byteSize = a.byteSize,
                        createdAt = a.createdAt, updatedAt = a.updatedAt,
                    )
                }
            for (record in records) {
                if (payloadSnapshots.containsKey(record.payloadFile)) continue
                val file = FileUtils.safeResolve(payloadBase, record.payloadFile) ?: continue
                if (!file.exists()) continue
                val copy = FileUtils.safeResolve(snapshotDir, record.payloadFile) ?: continue
                copy.parentFile?.mkdirs()
                runCatching { file.copyTo(copy, overwrite = true) }.onSuccess { payloadSnapshots[record.payloadFile] = copy }
            }
            records
        }
        try {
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
        val currentSettings = settings.current()
        val entries = ArrayList<BackupEntryInfo>()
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
            putBytes(BackupPaths.SETTINGS_JSON, PulpJson.encodeToString(SettingsBackup.from(currentSettings)).toByteArray(Charsets.UTF_8))

            // Annotation payload files copied under the store lock above.
            for (record in annotationRecords) {
                val copy = payloadSnapshots[record.payloadFile] ?: continue
                val entryName = BackupPaths.ANNOTATION_FILES + record.payloadFile
                if (entries.any { it.path == entryName }) continue
                entries.add(putFileStream(zip, entryName, copy))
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
        } finally {
            runCatching { snapshotDir.deleteRecursively() }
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
        if (manifest.entries.size > 100_000) errors.add("Backup contains too many entries")
        val seen = HashSet<String>()
        var totalSize = 0L
        ZipFile(zipFile).use { zip ->
            // Reject any entry not covered by the authenticated manifest (unlisted payloads,
            // duplicate JSON files, zip-bomb padding, etc.).
            val declared = manifest.entries.mapTo(HashSet()) { it.path }
            declared.add(BackupManifest.MANIFEST_PATH)
            val zipEntries = zip.entries().toList()
            if (zipEntries.size > 100_001) errors.add("Backup archive contains too many files")
            for (ze in zipEntries) {
                if (ze.isDirectory) continue
                if (ze.name !in declared) errors.add("Unexpected entry ${ze.name}")
            }
            for (entry in manifest.entries) {
                if (!seen.add(entry.path)) {
                    errors.add("Duplicate entry ${entry.path}")
                    continue
                }
                if (entry.path.startsWith("/") || entry.path.contains("..") || entry.path.contains('\\')) {
                    errors.add("Unsafe entry path ${entry.path}")
                    continue
                }
                if (entry.path == BackupManifest.MANIFEST_PATH) {
                    errors.add("Manifest cannot list itself")
                    continue
                }
                if (!Hashing.isHexSha256(entry.sha256)) {
                    errors.add("Invalid checksum format for ${entry.path}")
                    continue
                }
                if (entry.sizeBytes < 0) {
                    errors.add("Invalid size for ${entry.path}")
                    continue
                }
                totalSize += entry.sizeBytes
                if (totalSize > MAX_RESTORE_BYTES) {
                    errors.add("Backup expands beyond the 4 GB safety limit")
                    break
                }
                val ze = zip.getEntry(entry.path)
                if (ze == null || ze.isDirectory) {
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
        ioMutex.withLock { writeManualBackupToUriLocked(uri, passphrase, includeDocuments, note) }
    }

    private suspend fun writeManualBackupToUriLocked(
        uri: Uri,
        passphrase: CharArray?,
        includeDocuments: Boolean,
        note: String,
    ): BackupHistoryEntity {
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
            return history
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
        ioMutex.withLock { writeManualBackupToFileLocked(destination, passphrase, includeDocuments, note, kind) }
    }

    private suspend fun writeManualBackupToFileLocked(
        destination: File,
        passphrase: CharArray?,
        includeDocuments: Boolean,
        note: String,
        kind: BackupKind,
    ): BackupHistoryEntity {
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
            return history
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
        ioMutex.withLock { createInternalSnapshotLocked(kind) }
    }

    private suspend fun createInternalSnapshotLocked(
        kind: BackupKind,
        includeDocuments: Boolean = false,
    ): BackupHistoryEntity {
        recoveryDir.mkdirs()
        val stamp = System.currentTimeMillis()
        val file = File(recoveryDir, "pulp-snapshot-${stamp}.pulpbackup")
        val plain = buildPackage(includeDocuments = includeDocuments, kind = kind, encrypted = false, note = "Internal recovery snapshot", destinationHint = file.path)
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
        return history
    }

    private suspend fun pruneInternalSnapshots(retention: Int) {
        val files = internalSnapshotFiles()
        val removed = files.drop(retention)
        removed.forEach { runCatching { it.file.delete() } }
        if (removed.isNotEmpty()) {
            val removedPaths = removed.map { it.file.absolutePath }.toSet()
            runCatching {
                database.studyDao().getBackupHistory()
                    .filter { it.location in removedPaths }
                    .forEach { database.studyDao().deleteBackupHistory(it.id) }
            }
        }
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
                        // Internal snapshot already succeeded. Record the external copy failure in
                        // history so the Backup screen can report it instead of claiming success.
                        runCatching {
                            database.studyDao().upsertBackupHistory(
                                BackupHistoryEntity(
                                    id = UUID.randomUUID().toString(),
                                    fileName = name,
                                    createdAt = System.currentTimeMillis(),
                                    sizeBytes = 0L,
                                    kind = BackupKind.SCHEDULED.name,
                                    encrypted = false,
                                    verified = false,
                                    location = docFile.uri.toString(),
                                    note = "Scheduled external copy failed; internal snapshot kept",
                                ),
                            )
                        }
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
        ioMutex.withLock {
            restorePackageLocked(packageFile, passphrase, selection, replaceExisting, onProgress)
        }
    }

    private suspend fun restorePackageLocked(
        packageFile: File,
        passphrase: CharArray?,
        selection: RestoreSelection,
        replaceExisting: Boolean,
        onProgress: ((String) -> Unit)?,
    ): RestoreResult {
        val archive = openArchive(packageFile, passphrase)
        val stageDir = File(tmpDir, "restore-${UUID.randomUUID()}").apply { mkdirs() }
        try {
            if (archive.errors.isNotEmpty()) {
                throw BackupException("Backup integrity check failed: ${archive.errors.first()}")
            }
            val zip = archive.zipFile
            val manifestPaths = archive.manifest.entries.mapTo(HashSet()) { it.path }
            fun <T> readJson(path: String, deserializer: (String) -> T, fallback: T): T {
                if (path !in manifestPaths) return fallback
                val entry = zip.getEntry(path) ?: return fallback
                val text = zip.getInputStream(entry).use { String(it.readLimited(256L * 1024 * 1024), Charsets.UTF_8) }
                return runCatching { deserializer(text) }.getOrElse { throw BackupException("Backup entry $path is malformed", it) }
            }
            val documents: List<DocumentSummary> = readJson(BackupPaths.DOCUMENTS_JSON, { PulpJson.decodeFromString<List<DocumentSummary>>(it) }, emptyList())
            val collections: List<CollectionSummary> = readJson(BackupPaths.COLLECTIONS_JSON, { PulpJson.decodeFromString<List<CollectionSummary>>(it) }, emptyList())
            val annotationsBackup: AnnotationsBackup = readJson(BackupPaths.ANNOTATIONS_JSON, { PulpJson.decodeFromString<AnnotationsBackup>(it) }, AnnotationsBackup())
            val study: StudyBackup = readJson(BackupPaths.STUDY_JSON, { PulpJson.decodeFromString<StudyBackup>(it) }, StudyBackup())
            val settingsBackup: SettingsBackup? = if (BackupPaths.SETTINGS_JSON in manifestPaths) {
                readJson(BackupPaths.SETTINGS_JSON, { parseSettingsBackup(it) }, SettingsBackup())
            } else null
            val hasAnnotationsEntry = BackupPaths.ANNOTATIONS_JSON in manifestPaths
            val hasCollectionsEntry = BackupPaths.COLLECTIONS_JSON in manifestPaths
            val hasStudyEntry = BackupPaths.STUDY_JSON in manifestPaths
            val warnings = ArrayList<String>()

            val existingDocs = database.documentDao().getAll().associateBy { it.id }
            val existingIds = existingDocs.keys
            val plannedDocIds = LinkedHashSet<String>()
            plannedDocIds.addAll(existingIds)

            // ---- Stage documents and cover files before touching the database. ----
            data class StagedDoc(val entity: dev.pumpkinlabs.pulp.core.data.db.DocumentEntity, val stagedPdf: File?, val finalPdf: File?, val stagedCover: File?, val finalCover: File?)
            val stagedDocs = ArrayList<StagedDoc>()
            if (selection.documents && documents.isNotEmpty()) {
                onProgress?.invoke("Validating documents…")
                for ((index, doc) in documents.withIndex()) {
                    if (!isSafeId(doc.id)) {
                        warnings.add("A document entry with an unsafe identifier was skipped")
                        continue
                    }
                    val existing = existingDocs[doc.id]
                    var restoredDoc = doc
                    var stagedPdf: File? = null
                    var finalPdf: File? = null
                    if (doc.mode == DocumentMode.MANAGED) {
                        val entryName = BackupPaths.DOCUMENT_FILES + doc.id + ".pdf"
                        val entry = zip.getEntry(entryName)
                        if (entry != null && selection.includeDocumentFiles) {
                            val target = File(libraryDir, "${Hashing.sha256Hex(doc.id).take(40)}.pdf")
                            val stage = File(stageDir, "doc-$index.pdf")
                            extractZipEntryAtomically(zip, entry, stage)
                            stagedPdf = stage
                            finalPdf = target
                            restoredDoc = doc.copy(localPath = target.absolutePath, uri = target.toURI().toString(), coverFile = doc.coverFile)
                        } else if (existing != null && existing.localPath != null && File(existing.localPath).exists()) {
                            restoredDoc = doc.copy(localPath = existing.localPath, uri = existing.uri)
                        } else {
                            warnings.add("Managed document \"${doc.title}\" was restored without its PDF file. Re-import the original file if needed.")
                        }
                    }
                    var stagedCover: File? = null
                    var finalCover: File? = null
                    val coverEntry = zip.getEntry(BackupPaths.COVER_FILES + doc.id + ".png")
                    var coverName = doc.coverFile?.takeIf { isSafeCoverName(it) }
                    if (coverEntry != null) {
                        val safeCoverName = "cover_${Hashing.sha256Hex(doc.id).take(32)}.png"
                        val target = File(coversDir, safeCoverName)
                        val stage = File(stageDir, "cover-$index.png")
                        extractZipEntryAtomically(zip, coverEntry, stage)
                        stagedCover = stage
                        finalCover = target
                        coverName = safeCoverName
                    }
                    plannedDocIds.add(doc.id)
                    stagedDocs.add(StagedDoc(restoredDoc.copy(coverFile = coverName).toEntity(), stagedPdf, finalPdf, stagedCover, finalCover))
                }
            }

            // ---- Safety snapshot before any destructive change. ----
            if (replaceExisting) {
                onProgress?.invoke("Creating safety snapshot…")
                try {
                    createInternalSnapshotLocked(BackupKind.INTERNAL_RECOVERY, includeDocuments = true)
                } catch (e: Exception) {
                    throw BackupException("Could not create a safety snapshot before restore; no changes were made.", e)
                }
            }

            // ---- Apply destructive clearing only for selected categories that actually contain backup data. ----
            if (replaceExisting) {
                onProgress?.invoke("Clearing existing data…")
                if (selection.documents && stagedDocs.isNotEmpty()) {
                    database.documentDao().deleteAll()
                }
                if (selection.collections && hasCollectionsEntry) database.collectionDao().deleteAll()
                if (selection.annotations && hasAnnotationsEntry) database.annotationDao().deleteAll()
                if (selection.study && hasStudyEntry) {
                    database.withTransaction {
                        database.studyDao().deleteAllNotes()
                        database.studyDao().deleteAllFlashcards()
                        database.studyDao().deleteAllBookmarks()
                        database.studyDao().deleteAllSnippets()
                        database.studyDao().deleteAllSessions()
                        database.studyDao().deleteAllOcrPages()
                    }
                }
            }

            // ---- Commit staged files and database rows. ----
            for (staged in stagedDocs) {
                staged.stagedPdf?.let { src -> staged.finalPdf?.let { dst -> dst.parentFile?.mkdirs(); FileUtils.replaceAtomically(src, dst) } }
                staged.stagedCover?.let { src -> staged.finalCover?.let { dst -> dst.parentFile?.mkdirs(); FileUtils.replaceAtomically(src, dst) } }
            }
            var restoredCollections = 0
            if (selection.collections && collections.isNotEmpty()) {
                database.collectionDao().upsertAll(collections.map { CollectionEntityFactory.from(it) })
                restoredCollections = collections.size
            }
            var restoredDocs = 0
            if (selection.documents && stagedDocs.isNotEmpty()) {
                database.documentDao().upsertAll(stagedDocs.map { it.entity })
                restoredDocs = stagedDocs.size
            }
            // Planned docs actually present after the document step.
            val knownDocs = when {
                selection.documents && replaceExisting && stagedDocs.isNotEmpty() -> stagedDocs.map { it.entity.id }.toSet()
                else -> database.documentDao().getAll().map { it.id }.toSet()
            }

            var restoredAnnotations = 0
            if (selection.annotations) {
                onProgress?.invoke("Restoring annotations…")
                val entities = ArrayList<AnnotationEntity>()
                for (record in annotationsBackup.annotations) {
                    if (record.documentId !in knownDocs) continue
                    if (!isSafeId(record.id) || !isSafePayloadName(record.payloadFile)) {
                        warnings.add("An annotation with an unsafe identifier was skipped")
                        continue
                    }
                    val entry = zip.getEntry(BackupPaths.ANNOTATION_FILES + record.payloadFile)
                    if (entry == null) {
                        warnings.add("Annotation payload ${record.payloadFile} is missing")
                        continue
                    }
                    val bytes = runCatching { zip.getInputStream(entry).use { it.readLimited(64L * 1024L * 1024L) } }.getOrNull()
                    if (bytes == null) {
                        warnings.add("Annotation payload ${record.payloadFile} could not be read")
                        continue
                    }
                    val sha = Hashing.sha256Hex(bytes)
                    if (record.payloadSha256.isNotBlank() && record.payloadSha256 != sha) {
                        warnings.add("Annotation payload ${record.payloadFile} failed its checksum")
                        continue
                    }
                    val target = FileUtils.safeResolve(annotationDir, record.payloadFile) ?: continue
                    target.parentFile?.mkdirs()
                    FileUtils.atomicWrite(target, bytes, fsync = true)
                    entities.add(
                        AnnotationEntity(
                            id = record.id, documentId = record.documentId, pageIndex = record.pageIndex,
                            type = record.type, text = record.text, colorArgb = record.colorArgb,
                            boundsLeft = record.boundsLeft, boundsTop = record.boundsTop,
                            boundsRight = record.boundsRight, boundsBottom = record.boundsBottom,
                            zIndex = record.zIndex, payloadFile = record.payloadFile, payloadSha256 = sha,
                            byteSize = bytes.size.toLong(), createdAt = record.createdAt, updatedAt = record.updatedAt,
                        ),
                    )
                }
                if (entities.isNotEmpty()) {
                    database.annotationDao().upsertAll(entities)
                    restoredAnnotations = entities.size
                }
            }

            var restoredNotes = 0
            var restoredCards = 0
            var restoredBookmarks = 0
            var restoredOcr = 0
            if (selection.study) {
                onProgress?.invoke("Restoring study data…")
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

            var settingsRestored = false
            if (selection.settings && settingsBackup != null) {
                applySettings(settingsBackup)
                settingsRestored = true
            }
            if (replaceExisting && selection.documents && stagedDocs.isNotEmpty()) {
                // Remove unreferenced managed files/covers left behind by a replaced library.
                runCatching {
                    val livePaths = database.documentDao().getAll().mapNotNull { it.localPath }.map { File(it).canonicalPath }.toSet()
                    val liveCovers = database.documentDao().getAll().mapNotNull { it.coverFile }.toSet()
                    libraryDir.listFiles()?.forEach { f ->
                        if (f.isFile && f.canonicalPath !in livePaths) f.delete()
                    }
                    coversDir.listFiles()?.forEach { f ->
                        if (f.isFile && f.name !in liveCovers) f.delete()
                    }
                }
            }
            return RestoreResult(
                documents = restoredDocs,
                annotations = restoredAnnotations,
                notes = restoredNotes,
                flashcards = restoredCards,
                bookmarks = restoredBookmarks,
                ocrPages = restoredOcr,
                settingsRestored = settingsRestored,
                warnings = warnings,
            )
        } catch (e: BackupException) {
            throw e
        } catch (e: Exception) {
            val suffix = if (replaceExisting) " A safety snapshot is available in Backup & Restore → Internal snapshots." else ""
            throw BackupException("Restore failed: ${e.message ?: "unknown error"}.$suffix", e)
        } finally {
            archive.close()
            runCatching { stageDir.deleteRecursively() }
        }
    }

    private fun isSafeId(id: String): Boolean = id.length in 1..80 && id.all { it.isLetterOrDigit() || it == '-' || it == '_' }
    private fun isSafePayloadName(name: String): Boolean =
        name.length in 1..120 && name.all { it.isLetterOrDigit() || it == '-' || it == '_' || it == '.' } && !name.contains("..")

    private suspend fun applySettings(sb: SettingsBackup) {
        settings.setLanguage(AppLanguage.fromTag(sb.language))
        settings.setDark(sb.dark)
        settings.setReaderTheme(ReaderThemeName.fromKey(sb.readerTheme))
        settings.setPageFilter(PageFilterName.fromKey(sb.pageFilter))
        settings.setPagedMode(sb.pagedMode)
        settings.setReflowFontScale(sb.reflowFontScale)
        settings.setReflowFont(ReflowFontName.fromKey(sb.reflowFont))
        settings.setComicRtl(sb.comicRtl)
        settings.setBackupFrequency(sb.backupFrequency)
        settings.setBackupFolderUri(sb.backupFolderUri)
        settings.setBackupEncrypt(sb.backupEncrypt)
        settings.setBackupIncludeDocuments(sb.backupIncludeDocuments)
        settings.setBackupRetention(sb.backupRetention)
    }

    private fun parseSettingsBackup(json: String): SettingsBackup {
        if (json.contains("\"languageTag\"")) {
            val legacy = runCatching { PulpJson.decodeFromString<AppPreferences>(json) }.getOrNull()
            if (legacy != null) {
                return SettingsBackup(
                    language = if (legacy.languageTag == "en") "en" else "fa",
                    dark = legacy.themeMode == "dark" || legacy.amoledDark,
                    readerTheme = legacy.reader.readingTheme.name,
                    pageFilter = legacy.reader.pageFilter,
                    backupFrequency = legacy.backupFrequency,
                    backupFolderUri = legacy.backupFolderUri.orEmpty(),
                    backupEncrypt = legacy.backupEncrypt,
                    backupIncludeDocuments = legacy.backupIncludeDocuments,
                    backupRetention = legacy.backupRetention,
                )
            }
        }
        return runCatching { PulpJson.decodeFromString<SettingsBackup>(json) }.getOrDefault(SettingsBackup())
    }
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
