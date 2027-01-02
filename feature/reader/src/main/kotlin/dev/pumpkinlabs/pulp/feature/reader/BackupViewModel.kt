package dev.pumpkinlabs.pulp.feature.reader

import android.app.Application
import android.os.SystemClock
import android.util.Log
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import dev.pumpkinlabs.pulp.core.common.backup.BackupPreview
import dev.pumpkinlabs.pulp.core.common.backup.RestoreSelection
import dev.pumpkinlabs.pulp.core.data.AppLanguage
import dev.pumpkinlabs.pulp.core.data.PulpGraph
import dev.pumpkinlabs.pulp.core.data.ReaderThemeName
import dev.pumpkinlabs.pulp.core.data.backup.BackupException
import dev.pumpkinlabs.pulp.core.data.backup.BackupPasswordRequiredException
import dev.pumpkinlabs.pulp.core.data.backup.RestoreResult
import dev.pumpkinlabs.pulp.core.data.db.BackupHistoryEntity
import dev.pumpkinlabs.pulp.core.ui.i18n.stringsFor
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import java.io.File

data class BackupFileItem(
    val file: File,
    val name: String,
    val sizeBytes: Long,
    val modifiedAt: Long,
    val kind: String,
)

data class BackupUiState(
    val loading: Boolean = true,
    val includeDocuments: Boolean = false,
    val passphrase: String = "",
    val busy: Boolean = false,
    val status: String? = null,
    val error: String? = null,
    val lastFile: File? = null,
    val files: List<BackupFileItem> = emptyList(),
    val selectedFile: File? = null,
    val preview: BackupPreview? = null,
    val previewNeedsPassphrase: Boolean = false,
    val previewPassphrase: String = "",
    val replaceExisting: Boolean = false,
    val restoreResult: RestoreResult? = null,
    val history: List<BackupHistoryEntity> = emptyList(),
    val readingTheme: ReaderThemeName = ReaderThemeName.PAPER,
    val language: AppLanguage = AppLanguage.FA,
)

/**
 * Drives Backup & Restore: `.pulpbackup` v1 packages with SHA-256 manifest verification,
 * optional PBKDF2/AES-GCM encryption, local share-folder and internal recovery snapshots, preview
 * before restore, and a verified restore round-trip. Original documents are never modified.
 */
class BackupViewModel(application: Application) : AndroidViewModel(application) {
    private val graph = PulpGraph.get(application)
    private val _state = MutableStateFlow(BackupUiState())
    val state: StateFlow<BackupUiState> = _state.asStateFlow()

    private val strings get() = stringsFor(_state.value.language)

    init {
        viewModelScope.launch {
            graph.settings.settings.collect { settings ->
                _state.value = _state.value.copy(language = settings.language, readingTheme = settings.readerTheme)
            }
        }
        viewModelScope.launch(Dispatchers.IO) {
            refreshFiles()
            refreshHistory()
            _state.value = _state.value.copy(loading = false)
        }
    }

    fun toggleIncludeDocuments() {
        _state.value = _state.value.copy(includeDocuments = !_state.value.includeDocuments)
    }

    fun setPassphrase(value: String) {
        _state.value = _state.value.copy(passphrase = value)
    }

    fun toggleReplaceExisting() {
        _state.value = _state.value.copy(replaceExisting = !_state.value.replaceExisting)
    }

    private fun refreshFiles() {
        val shareDir = File(graph.appContext.cacheDir, "share")
        val share = shareDir.listFiles()
            ?.filter { it.isFile && it.name.startsWith("pulp-backup-") && it.name.endsWith(".pulpbackup") }
            .orEmpty()
        val internal = graph.backup.internalSnapshotFiles().map { it.file }
        val items = (share + internal)
            .distinctBy { it.absolutePath }
            .sortedByDescending { it.lastModified() }
            .map { file ->
                BackupFileItem(
                    file = file,
                    name = file.name,
                    sizeBytes = file.length(),
                    modifiedAt = file.lastModified(),
                    kind = if (file.parentFile?.name == "recovery") "INTERNAL" else "MANUAL",
                )
            }
        _state.value = _state.value.copy(files = items)
    }

    private suspend fun refreshHistory() {
        val history = runCatching { graph.database.studyDao().getBackupHistory() }.getOrDefault(emptyList())
        _state.value = _state.value.copy(history = history.take(20))
    }

    private suspend fun counts(): IntArray {
        val db = graph.database
        return intArrayOf(
            db.documentDao().getActive().size,
            db.annotationDao().getAll().size,
            db.studyDao().getAllNotes().size,
            db.studyDao().getAllFlashcards().size,
            db.studyDao().getAllBookmarks().size,
        )
    }

    fun createBackup() {
        if (_state.value.busy) return
        val includeDocs = _state.value.includeDocuments
        val passphrase = _state.value.passphrase.trim().takeIf { it.isNotEmpty() }
        if (passphrase != null && passphrase.length < 8) {
            _state.value = _state.value.copy(error = strings.backupError)
            return
        }
        _state.value = _state.value.copy(busy = true, status = null, error = null, restoreResult = null)
        viewModelScope.launch(Dispatchers.IO) {
            val started = SystemClock.uptimeMillis()
            try {
                val dir = File(graph.appContext.cacheDir, "share").apply { mkdirs() }
                val stamp = graph.backup.timestampForFile()
                var dest = File(dir, "pulp-backup-$stamp.pulpbackup")
                var suffix = 1
                while (dest.exists()) {
                    dest = File(dir, "pulp-backup-$stamp-$suffix.pulpbackup")
                    suffix++
                }
                graph.backup.writeManualBackupToFile(dest, passphrase?.toCharArray(), includeDocs, note = "manual")
                val preview = runCatching { graph.backup.inspectPackage(dest, passphrase?.toCharArray()) }.getOrNull()
                val valid = preview?.valid == true
                Log.i(
                    "PulpBackup",
                    "backup_created file=${dest.name} bytes=${dest.length()} docs=${preview?.manifest?.documentCount ?: 0} " +
                        "annotations=${preview?.manifest?.annotationCount ?: 0} notes=${preview?.manifest?.noteCount ?: 0} " +
                        "cards=${preview?.manifest?.flashcardCount ?: 0} encrypted=${passphrase != null} valid=$valid " +
                        "ms=${SystemClock.uptimeMillis() - started}",
                )
                refreshFiles()
                refreshHistory()
                _state.value = _state.value.copy(
                    busy = false,
                    status = strings.backupCreated,
                    lastFile = dest,
                    selectedFile = dest,
                    preview = preview,
                    previewNeedsPassphrase = false,
                    previewPassphrase = passphrase.orEmpty(),
                )
            } catch (e: Throwable) {
                Log.w("PulpBackup", "backup_create_failed ${e.message}")
                _state.value = _state.value.copy(busy = false, error = strings.backupError)
            }
        }
    }

    fun selectFile(file: File) {
        _state.value = _state.value.copy(
            selectedFile = file,
            preview = null,
            previewNeedsPassphrase = false,
            previewPassphrase = "",
            restoreResult = null,
            error = null,
        )
        viewModelScope.launch(Dispatchers.IO) {
            try {
                val preview = graph.backup.inspectPackage(file, null)
                Log.i(
                    "PulpBackup",
                    "backup_inspect file=${file.name} valid=${preview.valid} encrypted=${preview.manifest.encrypted} " +
                        "docs=${preview.manifest.documentCount} annotations=${preview.manifest.annotationCount}",
                )
                _state.value = _state.value.copy(preview = preview)
            } catch (e: BackupPasswordRequiredException) {
                _state.value = _state.value.copy(previewNeedsPassphrase = true)
            } catch (e: Throwable) {
                Log.w("PulpBackup", "backup_inspect_failed ${e.message}")
                _state.value = _state.value.copy(error = strings.backupError)
            }
        }
    }

    fun inspectWithPassphrase(passphrase: String) {
        val file = _state.value.selectedFile ?: return
        viewModelScope.launch(Dispatchers.IO) {
            try {
                val preview = graph.backup.inspectPackage(file, passphrase.toCharArray())
                Log.i(
                    "PulpBackup",
                    "backup_inspect file=${file.name} valid=${preview.valid} encrypted=${preview.manifest.encrypted} " +
                        "docs=${preview.manifest.documentCount} annotations=${preview.manifest.annotationCount}",
                )
                _state.value = _state.value.copy(
                    preview = preview,
                    previewNeedsPassphrase = false,
                    previewPassphrase = passphrase,
                    error = null,
                )
            } catch (e: Throwable) {
                Log.w("PulpBackup", "backup_unlock_failed ${e.message}")
                _state.value = _state.value.copy(error = strings.backupError)
            }
        }
    }

    fun restoreSelected() {
        if (_state.value.busy) return
        val file = _state.value.selectedFile ?: return
        val preview = _state.value.preview ?: return
        if (!preview.valid) return
        val passphrase = _state.value.previewPassphrase.takeIf { preview.manifest.encrypted }
        val replace = _state.value.replaceExisting
        _state.value = _state.value.copy(busy = true, status = null, error = null, restoreResult = null)
        viewModelScope.launch(Dispatchers.IO) {
            val started = SystemClock.uptimeMillis()
            try {
                val before = counts()
                val result = graph.backup.restorePackage(
                    packageFile = file,
                    passphrase = passphrase?.toCharArray(),
                    selection = RestoreSelection(),
                    replaceExisting = replace,
                )
                val after = counts()
                val roundtrip = before.contentEquals(after)
                Log.i(
                    "PulpBackup",
                    "restore_done docs=${result.documents} annotations=${result.annotations} notes=${result.notes} " +
                        "flashcards=${result.flashcards} bookmarks=${result.bookmarks} settings=${result.settingsRestored} " +
                        "warnings=${result.warnings.size} roundtrip_ok=$roundtrip ms=${SystemClock.uptimeMillis() - started}",
                )
                refreshHistory()
                _state.value = _state.value.copy(
                    busy = false,
                    status = strings.backupRestored,
                    restoreResult = result,
                )
            } catch (e: BackupException) {
                Log.w("PulpBackup", "restore_failed ${e.message}")
                _state.value = _state.value.copy(busy = false, error = strings.backupError)
            } catch (e: Throwable) {
                Log.w("PulpBackup", "restore_failed ${e.message}")
                _state.value = _state.value.copy(busy = false, error = strings.backupError)
            }
        }
    }

    companion object {
        fun factory() = viewModelFactory {
            initializer {
                val app = this[ViewModelProvider.AndroidViewModelFactory.APPLICATION_KEY] as Application
                BackupViewModel(app)
            }
        }
    }
}
