package dev.pumpkinlabs.pulp.feature.studio.backup

import android.app.Application
import android.net.Uri
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import dev.pumpkinlabs.pulp.core.common.backup.BackupCryptoException
import dev.pumpkinlabs.pulp.core.common.backup.BackupPreview
import dev.pumpkinlabs.pulp.core.common.backup.RestoreSelection
import dev.pumpkinlabs.pulp.core.common.model.AppPreferences
import dev.pumpkinlabs.pulp.core.data.PulpGraph
import dev.pumpkinlabs.pulp.core.data.backup.BackupScheduler
import dev.pumpkinlabs.pulp.core.data.data.BackupException
import dev.pumpkinlabs.pulp.core.data.data.BackupPasswordRequiredException
import dev.pumpkinlabs.pulp.core.data.data.InternalSnapshotInfo
import dev.pumpkinlabs.pulp.core.data.data.RestoreResult
import dev.pumpkinlabs.pulp.core.data.db.BackupHistoryEntity
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

data class RestorePreviewState(
    val file: File,
    val deleteOnDismiss: Boolean,
    val preview: BackupPreview? = null,
    val needsPassphrase: Boolean = false,
    val wrongPassphrase: Boolean = false,
    val encrypted: Boolean = false,
    val error: String? = null,
)

data class StorageCategory(val label: String, val bytes: Long)

data class BackupUiState(
    val preferences: AppPreferences = AppPreferences(),
    val snapshots: List<InternalSnapshotInfo> = emptyList(),
    val storageCategories: List<StorageCategory> = emptyList(),
    val storageTotal: Long = 0,
    val busy: Boolean = false,
    val operation: String = "",
    val message: String? = null,
    val error: String? = null,
    val restorePreview: RestorePreviewState? = null,
    val restoreResult: RestoreResult? = null,
)

class BackupViewModel(application: Application) : AndroidViewModel(application) {
    private val graph = PulpGraph.get(application)
    private val _state = MutableStateFlow(BackupUiState())
    val state: StateFlow<BackupUiState> = _state.asStateFlow()

    val history: StateFlow<List<BackupHistoryEntity>> = graph.database.studyDao().observeBackupHistory()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    private var restorePassphrase: String? = null

    init {
        viewModelScope.launch {
            graph.settings.preferences.collect { prefs -> _state.update { it.copy(preferences = prefs) } }
        }
        refreshStorage()
    }

    fun refreshStorage() {
        viewModelScope.launch {
            val result = withContext(Dispatchers.IO) {
                val files = getApplication<Application>().filesDir
                val dbFile = getApplication<Application>().getDatabasePath("pulp.db")
                val dbDir = dbFile.parentFile
                val categories = listOf(
                    StorageCategory("Managed PDF copies", dirSize(File(files, "library"))),
                    StorageCategory("Annotations", dirSize(File(files, "annotations"))),
                    StorageCategory("Covers", dirSize(File(files, "covers"))),
                    StorageCategory("Internal recovery snapshots", dirSize(File(files, "recovery"))),
                    StorageCategory("Crash-recovery drafts", dirSize(File(files, "drafts"))),
                    StorageCategory("OCR language data", dirSize(File(files, "tesseract"))),
                    StorageCategory("Database", dirSize(dbDir)),
                ).filter { it.bytes > 0 }
                categories
            }
            val snapshots = withContext(Dispatchers.IO) { graph.backup.internalSnapshotFiles() }
            _state.update { it.copy(storageCategories = result, storageTotal = result.sumOf { c -> c.bytes }, snapshots = snapshots) }
        }
    }

    private fun dirSize(dir: File?): Long {
        if (dir == null || !dir.exists()) return 0L
        return dir.walkTopDown().filter { it.isFile }.sumOf { it.length() }
    }

    fun createInternalSnapshot() {
        if (_state.value.busy) return
        viewModelScope.launch {
            _state.update { it.copy(busy = true, operation = "Creating recovery snapshot…", error = null, message = null) }
            try {
                withContext(Dispatchers.IO) { graph.backup.createInternalSnapshot() }
                _state.update { it.copy(busy = false, operation = "", message = "Recovery snapshot created") }
                refreshStorage()
            } catch (e: Exception) {
                _state.update { it.copy(busy = false, operation = "", error = e.message ?: "Could not create snapshot") }
            }
        }
    }

    fun createManualBackup(uri: Uri, passphrase: String, includeDocuments: Boolean, note: String) {
        if (_state.value.busy) return
        viewModelScope.launch {
            _state.update { it.copy(busy = true, operation = "Creating backup…", error = null, message = null) }
            try {
                val pass = passphrase.takeIf { it.isNotBlank() }?.toCharArray()
                if (pass != null && pass.size < 8) throw BackupException("Passphrase must be at least 8 characters")
                val entry = withContext(Dispatchers.IO) { graph.backup.writeManualBackupToUri(uri, pass, includeDocuments, note) }
                graph.settings.update { it.copy(lastBackupAt = entry.createdAt) }
                _state.update { it.copy(busy = false, operation = "", message = "Backup created and verified") }
                refreshStorage()
            } catch (e: Exception) {
                _state.update { it.copy(busy = false, operation = "", error = e.message ?: "Backup failed") }
            }
        }
    }

    fun chooseBackupFolder(uri: Uri) {
        viewModelScope.launch {
            try {
                getApplication<Application>().contentResolver.takePersistableUriPermission(
                    uri,
                    android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION or android.content.Intent.FLAG_GRANT_WRITE_URI_PERMISSION,
                )
            } catch (_: SecurityException) { }
            graph.settings.update { it.copy(backupFolderUri = uri.toString()) }
            BackupScheduler.apply(getApplication(), _state.value.preferences.backupFrequency)
        }
    }

    fun clearBackupFolder() {
        viewModelScope.launch {
            graph.settings.update { it.copy(backupFolderUri = null) }
            BackupScheduler.apply(getApplication(), _state.value.preferences.backupFrequency)
        }
    }

    fun setFrequency(frequency: String) {
        viewModelScope.launch {
            graph.settings.update { it.copy(backupFrequency = frequency) }
            BackupScheduler.apply(getApplication(), frequency)
        }
    }

    fun setRetention(retention: Int) {
        viewModelScope.launch { graph.settings.update { it.copy(backupRetention = retention.coerceIn(1, 20)) } }
    }

    fun setIncludeDocuments(include: Boolean) {
        viewModelScope.launch { graph.settings.update { it.copy(backupIncludeDocuments = include) } }
    }

    fun setBackupEncrypt(enabled: Boolean) {
        viewModelScope.launch { graph.settings.update { it.copy(backupEncrypt = enabled) } }
    }

    // ---------------------------------------------------------------------------------------
    // Restore
    // ---------------------------------------------------------------------------------------

    fun startRestoreFromUri(uri: Uri) {
        if (_state.value.busy) return
        viewModelScope.launch {
            _state.update { it.copy(busy = true, operation = "Reading backup…", error = null, message = null) }
            try {
                val file = withContext(Dispatchers.IO) { graph.backup.copyUriToCache(uri) }
                inspectFile(file, deleteOnDismiss = true)
            } catch (e: Exception) {
                _state.update { it.copy(busy = false, operation = "", error = e.message ?: "The backup could not be opened") }
            }
        }
    }

    fun startRestoreFromSnapshot(snapshot: InternalSnapshotInfo) {
        if (_state.value.busy) return
        viewModelScope.launch {
            _state.update { it.copy(busy = true, operation = "Reading snapshot…", error = null, message = null) }
            inspectFile(snapshot.file, deleteOnDismiss = false)
        }
    }

    private suspend fun inspectFile(file: File, deleteOnDismiss: Boolean) {
        try {
            val preview = withContext(Dispatchers.IO) { graph.backup.inspectPackage(file, null) }
            restorePassphrase = null
            _state.update {
                it.copy(
                    busy = false, operation = "",
                    restorePreview = RestorePreviewState(file = file, deleteOnDismiss = deleteOnDismiss, preview = preview, encrypted = false),
                )
            }
        } catch (e: BackupPasswordRequiredException) {
            _state.update {
                it.copy(
                    busy = false, operation = "",
                    restorePreview = RestorePreviewState(file = file, deleteOnDismiss = deleteOnDismiss, needsPassphrase = true, encrypted = true),
                )
            }
        } catch (e: Exception) {
            if (deleteOnDismiss) graph.backup.deleteTemp(file)
            _state.update { it.copy(busy = false, operation = "", error = e.message ?: "This file is not a valid Pulp backup") }
        }
    }

    fun submitRestorePassphrase(passphrase: String) {
        val preview = _state.value.restorePreview ?: return
        viewModelScope.launch {
            _state.update { it.copy(busy = true, operation = "Decrypting backup…") }
            try {
                val result = withContext(Dispatchers.IO) { graph.backup.inspectPackage(preview.file, passphrase.toCharArray()) }
                restorePassphrase = passphrase
                _state.update {
                    it.copy(
                        busy = false, operation = "",
                        restorePreview = preview.copy(preview = result, needsPassphrase = false, wrongPassphrase = false, error = null),
                    )
                }
            } catch (e: BackupCryptoException) {
                _state.update {
                    it.copy(
                        busy = false, operation = "",
                        restorePreview = preview.copy(needsPassphrase = true, wrongPassphrase = true, error = null),
                    )
                }
            } catch (e: Exception) {
                _state.update { it.copy(busy = false, operation = "", error = e.message ?: "Could not read backup") }
            }
        }
    }

    fun dismissRestorePreview() {
        val p = _state.value.restorePreview
        if (p != null && p.deleteOnDismiss) graph.backup.deleteTemp(p.file)
        restorePassphrase = null
        _state.update { it.copy(restorePreview = null) }
    }

    fun performRestore(selection: RestoreSelection, replaceExisting: Boolean) {
        val p = _state.value.restorePreview ?: return
        val preview = p.preview ?: return
        if (!preview.valid) {
            _state.update { it.copy(error = "Backup verification failed: ${preview.verificationErrors.firstOrNull() ?: "invalid package"}") }
            return
        }
        if (_state.value.busy) return
        viewModelScope.launch {
            _state.update { it.copy(busy = true, operation = "Restoring backup…") }
            try {
                val pass = restorePassphrase?.toCharArray()
                val result = withContext(Dispatchers.IO) {
                    graph.backup.restorePackage(p.file, pass, selection, replaceExisting) { }
                }
                if (p.deleteOnDismiss) graph.backup.deleteTemp(p.file)
                restorePassphrase = null
                _state.update {
                    it.copy(
                        busy = false, operation = "", restorePreview = null, restoreResult = result,
                        message = "Restore complete",
                    )
                }
                // If settings were restored, re-apply the backup schedule to WorkManager.
                runCatching {
                    val prefs = graph.settings.current()
                    BackupScheduler.apply(getApplication(), prefs.backupFrequency)
                    _state.update { state -> state.copy(preferences = prefs) }
                }
                refreshStorage()
            } catch (e: Exception) {
                _state.update { it.copy(busy = false, operation = "", error = e.message ?: "Restore failed") }
            }
        }
    }

    fun clearRestoreResult() = _state.update { it.copy(restoreResult = null) }
    fun clearMessage() = _state.update { it.copy(message = null) }
    fun clearError() = _state.update { it.copy(error = null) }

    override fun onCleared() {
        _state.value.restorePreview?.let { p -> if (p.deleteOnDismiss) graph.backup.deleteTemp(p.file) }
        super.onCleared()
    }
}
