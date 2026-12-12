/*
 * aTrainingTracker (ANT+ BTLE)
 * Copyright (c) 2011 - 2026 Rainer Blind <rainer.blind@gmail.com>
 *
 * This program is free software: you can redistribute it and/or modify
 * it under the terms of the GNU General Public License as published by
 * the Free Software Foundation, either version 3 of the License, or
 * (at your option) any later version.
 */

package com.atrainingtracker.trainingtracker.migration

import android.app.Application
import android.content.Context
import android.content.SharedPreferences
import android.util.Log
import android.net.Uri
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.core.content.FileProvider
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import androidx.preference.PreferenceManager
import com.atrainingtracker.R
import com.atrainingtracker.banalservice.BSportType
import com.atrainingtracker.trainingtracker.TrainingApplication
import com.atrainingtracker.trainingtracker.cloud.googledrive.GoogleDriveAuthManager
import com.google.android.gms.maps.model.LatLng
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.security.MessageDigest
import java.util.Locale

/**
 * ViewModel managing backup creation, cloud/local synchronization, and database restores (REQ-TST-003.4).
 *
 * @param application Application context for system services and resources.
 * @param ioDispatcher Dispatcher used for background I/O operations (defaults to [Dispatchers.IO]).
 */
class BackupRestoreViewModel @JvmOverloads constructor(
    application: Application,
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO
) : AndroidViewModel(application) {

    sealed class UiState {
        object Idle : UiState()
        data class Loading(val message: String? = null) : UiState()
        data class Success(val message: String, val importedWorkoutId: Long? = null) : UiState()
        data class Error(val message: String) : UiState()
        data class Progress(val current: Int, val total: Int, val name: String) : UiState()
        data class MappingRequired(val uri: Uri, val analysis: ImportEngine.AnalysisResult) : UiState()
    }

    data class ClusterInteraction(
        val date: String,
        val start: LatLng,
        val end: LatLng,
        val apex: LatLng,
        val distance: Double,
        val bSportType: BSportType,
        val polyline: String,
        val deferred: CompletableDeferred<LegacyImportEngine.ClusterDecision>,
        val workoutName: String? = null,
        val candidateSportTypes: Set<BSportType> = emptySet(),
        val minAltPos: LatLng? = null,
        val maxAltPos: LatLng? = null
    )

    /**
     * Tracks a validated unpacked `.attbackup` staging directory produced during [analyzeImport]
     * so [performIncrementalImport] can import directly without copying or unzipping twice (`REQ-MIG-061.5`).
     */
    internal data class StagedBackupSession(
        val uriString: String,
        val archiveSha256: String,
        val stagedDir: File
    )

    private val stagingLock = Any()

    @Volatile
    private var activeStagedImport: StagedBackupSession? = null

    private fun storeActiveStagedImport(session: StagedBackupSession) {
        val previous = synchronized(stagingLock) {
            val prev = activeStagedImport
            activeStagedImport = session
            prev
        }
        if (previous != null && previous.stagedDir != session.stagedDir) {
            previous.stagedDir.deleteRecursively()
        }
    }

    private fun claimActiveStagedImport(): StagedBackupSession? {
        return synchronized(stagingLock) {
            val current = activeStagedImport
            activeStagedImport = null
            current
        }
    }

    private fun cleanupActiveStagedImport() {
        claimActiveStagedImport()?.stagedDir?.deleteRecursively()
    }

    private fun copyUriToFileWithSha256(context: Context, uri: Uri, destFile: File): String {
        val digest = MessageDigest.getInstance("SHA-256")
        val input = context.contentResolver.openInputStream(uri)
            ?: error("Unable to open backup URI: $uri")
        input.use { stream ->
            FileOutputStream(destFile).use { output ->
                val buffer = ByteArray(8192)
                var read: Int
                while (stream.read(buffer).also { read = it } != -1) {
                    digest.update(buffer, 0, read)
                    output.write(buffer, 0, read)
                }
            }
        }
        return digest.digest().joinToString("") { "%02x".format(it) }
    }

    private fun computeStreamSha256(context: Context, uri: Uri): String? {
        return try {
            val digest = MessageDigest.getInstance("SHA-256")
            val input = context.contentResolver.openInputStream(uri) ?: return null
            input.use { stream ->
                val buffer = ByteArray(8192)
                var read: Int
                while (stream.read(buffer).also { read = it } != -1) {
                    digest.update(buffer, 0, read)
                }
            }
            digest.digest().joinToString("") { "%02x".format(it) }
        } catch (ce: CancellationException) {
            throw ce
        } catch (e: Exception) {
            Log.w("BackupRestoreVM", "Unable to compute streaming SHA-256 for $uri: ${e.message}")
            null
        }
    }

    private val _uiState = MutableStateFlow<UiState>(UiState.Idle)
    val uiState: StateFlow<UiState> = _uiState

    private val _interactionQueue = MutableStateFlow<List<ClusterInteraction>>(emptyList())
    val activeInteraction: StateFlow<ClusterInteraction?> = _interactionQueue
        .map { it.firstOrNull() }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), null)

    val pendingInteractionsCount: StateFlow<Int> = _interactionQueue
        .map { it.size }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), 0)

    // Backpressure control: Limit pending UI interactions to 3 to ensure prompt naming (ATT-493 / ATT-349)
    private val interactionSemaphore = Semaphore(3)

    private val _automaticBackupTimestamp = MutableStateFlow<Long?>(null)
    val automaticBackupTimestamp: StateFlow<Long?> = _automaticBackupTimestamp

    fun refreshAutomaticBackupTimestamp(context: Context) {
        viewModelScope.launch(ioDispatcher) {
            _automaticBackupTimestamp.value = getAutomaticBackupTimestamp(context)
        }
    }

    fun provideClusterDecision(decision: LegacyImportEngine.ClusterDecision) {
        val target = _interactionQueue.getAndUpdate { queue ->
            if (queue.isEmpty()) queue else queue.drop(1)
        }.firstOrNull()
        target?.deferred?.complete(decision)
    }

    fun provideClusterDecision(clusterId: Long?, name: String?, customWorkoutName: String? = null) {
        provideClusterDecision(LegacyImportEngine.ClusterDecision(clusterId, name, customWorkoutName))
    }

    data class LastBackupInfo(
        val timestamp: Long,
        val status: String,
        val targets: Map<String, Boolean> = emptyMap()
    )

    private val prefs = PreferenceManager.getDefaultSharedPreferences(application)

    val lastBackupInfo: StateFlow<LastBackupInfo?> = callbackFlow {
        val listener = SharedPreferences.OnSharedPreferenceChangeListener { p, key ->
            if (key == "last_backup_timestamp" || key == "last_backup_status" || key == "last_backup_targets") {
                trySend(readLastBackupInfo(p))
            }
        }
        prefs.registerOnSharedPreferenceChangeListener(listener)
        trySend(readLastBackupInfo(prefs))
        awaitClose { prefs.unregisterOnSharedPreferenceChangeListener(listener) }
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), readLastBackupInfo(prefs))

    private fun readLastBackupInfo(p: SharedPreferences): LastBackupInfo? {
        val ts = p.getLong("last_backup_timestamp", 0L)
        val st = p.getString("last_backup_status", null)
        val targetsStr = p.getString("last_backup_targets", null)
        if (ts == 0L && st == null) return null

        val targets = if (!targetsStr.isNullOrBlank()) {
            targetsStr.split(";").mapNotNull { entry ->
                val parts = entry.split(":")
                if (parts.size == 2) parts[0].trim() to (parts[1].trim() == "SUCCESS") else null
            }.toMap()
        } else {
            inferTargetsFromStatus(st)
        }
        return LastBackupInfo(ts, st ?: "UNKNOWN", targets)
    }

    private fun inferTargetsFromStatus(status: String?): Map<String, Boolean> {
        return when (status) {
            "LOCAL_SUCCESS" -> mapOf("local" to true)
            "SUCCESS" -> mapOf("local" to true)
            "Upload failed" -> mapOf("local" to true)
            "Local backup creation failed" -> mapOf("local" to false)
            else -> emptyMap()
        }
    }

    var automatedBackupsEnabled by mutableStateOf(prefs.getBoolean("automated_backups", true))
        private set

    var backupIntervalDays by mutableIntStateOf(prefs.getString("backup_interval_days", "1")?.toIntOrNull() ?: 1)
        private set

    // Clustering Tolerances (ATT-315/350/502)
    var endpointTolerance by mutableStateOf(TrainingApplication.getClusterTolEndpoints())
    var apexTolerance by mutableStateOf(TrainingApplication.getClusterTolApex())
    var distanceTolerance by mutableStateOf(TrainingApplication.getClusterTolDistance())
    var altitudePositionTolerance by mutableStateOf(TrainingApplication.getClusterTolAltitudePos())
    var useSportTypeForClustering by mutableStateOf(TrainingApplication.useSportTypeForClustering())
    var useAltitudePosForClustering by mutableStateOf(TrainingApplication.useAltitudePosForClustering())
    var clusterScoreThreshold by mutableStateOf(TrainingApplication.getClusterScoreThreshold())
    var askOnNewClusterDuringImport by mutableStateOf(TrainingApplication.askOnNewClusterDuringImport())

    var uploadToStravaOnImport by mutableStateOf(TrainingApplication.uploadImportedWorkoutsToStrava())
        private set

    // Auto-Import & Multi-Device Synchronization (ATT-7748 / REQ-MIG-052)
    var autoImportEnabled by mutableStateOf(TrainingApplication.isAutoImportEnabled())
        private set

    var autoImportDropbox by mutableStateOf(TrainingApplication.isAutoImportDropboxEnabled())
        private set

    var autoImportGoogleDrive by mutableStateOf(TrainingApplication.isAutoImportGoogleDriveEnabled())
        private set

    var autoImportFormat by mutableStateOf(TrainingApplication.getAutoImportFormat())
        private set

    var syncImportedToHealthConnect by mutableStateOf(TrainingApplication.isSyncImportedWorkoutsToHealthConnect())
        private set

    var autoImportLastSyncTime by mutableLongStateOf(TrainingApplication.getAutoImportLastSyncTime())
        private set

    var autoImportLastSyncResult by mutableStateOf(TrainingApplication.getAutoImportLastSyncResult())
        private set

    var isAutoImportSyncing by mutableStateOf(false)
        private set

    fun updateAutoImportEnabled(enabled: Boolean) {
        autoImportEnabled = enabled
        TrainingApplication.setAutoImportEnabled(enabled)
    }

    fun updateAutoImportDropbox(enabled: Boolean) {
        autoImportDropbox = enabled
        TrainingApplication.setAutoImportDropboxEnabled(enabled)
    }

    fun updateAutoImportGoogleDrive(enabled: Boolean) {
        autoImportGoogleDrive = enabled
        TrainingApplication.setAutoImportGoogleDriveEnabled(enabled)
    }

    fun updateAutoImportFormat(format: String) {
        autoImportFormat = format
        TrainingApplication.setAutoImportFormat(format)
    }

    fun updateSyncImportedToHealthConnect(enabled: Boolean) {
        syncImportedToHealthConnect = enabled
        TrainingApplication.setSyncImportedWorkoutsToHealthConnect(enabled)
    }

    fun triggerAutoImportSync(context: Context) {
        if (isAutoImportSyncing) return
        isAutoImportSyncing = true
        viewModelScope.launch {
            try {
                AutoImportManager.syncIncremental(context)
                autoImportLastSyncTime = TrainingApplication.getAutoImportLastSyncTime()
                autoImportLastSyncResult = TrainingApplication.getAutoImportLastSyncResult()
            } catch (ce: CancellationException) {
                throw ce
            } catch (e: Exception) {
                Log.w("BackupRestoreVM", "Auto-import sync failed: ${e.message}")
            } finally {
                isAutoImportSyncing = false
            }
        }
    }

    fun updateUploadToStravaOnImport(enabled: Boolean) {
        uploadToStravaOnImport = enabled
        TrainingApplication.setUploadImportedWorkoutsToStrava(enabled)
    }

    fun updateAutomatedBackupsEnabled(enabled: Boolean) {
        prefs.edit().putBoolean("automated_backups", enabled).apply()
        automatedBackupsEnabled = enabled
        BackupWorker.schedule(getApplication())
    }

    fun updateBackupIntervalDays(days: Int) {
        prefs.edit().putString("backup_interval_days", days.toString()).apply()
        backupIntervalDays = days
        BackupWorker.schedule(getApplication())
    }

    /**
     * Synchronizes in-memory cluster tuning fields with the active persisted preferences.
     */
    fun refreshClusteringPreferences() {
        endpointTolerance = TrainingApplication.getClusterTolEndpoints()
        apexTolerance = TrainingApplication.getClusterTolApex()
        distanceTolerance = TrainingApplication.getClusterTolDistance()
        altitudePositionTolerance = TrainingApplication.getClusterTolAltitudePos()
        useSportTypeForClustering = TrainingApplication.useSportTypeForClustering()
        useAltitudePosForClustering = TrainingApplication.useAltitudePosForClustering()
        clusterScoreThreshold = TrainingApplication.getClusterScoreThreshold()
        askOnNewClusterDuringImport = TrainingApplication.askOnNewClusterDuringImport()
    }

    fun saveClusteringTolerances() {
        viewModelScope.launch {
            com.atrainingtracker.trainingtracker.settings.TuningPreferencesDataStore
                .getInstance(getApplication())
                .updateClusterTuning(
                    endpointTol = endpointTolerance,
                    apexTol = apexTolerance,
                    distTol = distanceTolerance,
                    altPosTol = altitudePositionTolerance,
                    useSport = useSportTypeForClustering,
                    useAlt = useAltitudePosForClustering,
                    scoreThreshold = clusterScoreThreshold,
                    askOnNewDuringImport = askOnNewClusterDuringImport
                )
        }
    }

    fun createBackup(context: Context, onBackupReady: (Uri) -> Unit) {
        viewModelScope.launch(ioDispatcher) {
            _uiState.value = UiState.Loading(context.getString(R.string.migration_status_preparing_backup))
            try {
                val backupFile = BackupManager.createBackup(context, object : BackupManager.ProgressListener {
                    override fun onProgress(message: String) {
                        _uiState.value = UiState.Loading(message)
                    }
                })
                if (backupFile != null) {
                    val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", backupFile)
                    _uiState.value = UiState.Idle
                    withContext(Dispatchers.Main) {
                        onBackupReady(uri)
                    }
                } else {
                    _uiState.value = UiState.Error(context.getString(R.string.migration_error_create_backup_failed))
                }
            } catch (ce: CancellationException) {
                throw ce
            } catch (e: Exception) {
                Log.e("BackupRestoreVM", "Failed to create backup", e)
                _uiState.value = UiState.Error(context.getString(R.string.migration_error_create_backup_failed))
            }
        }
    }

    fun uploadToDropbox(context: Context) {
        viewModelScope.launch {
            val credential = TrainingApplication.readDropboxCredential()
            if (credential == null || !TrainingApplication.uploadToDropbox()) {
                _uiState.value = UiState.Error(context.getString(R.string.dropbox_disconnected_status))
                return@launch
            }
            _uiState.value = UiState.Loading(context.getString(R.string.migration_status_creating_backup))
            val backupFile = withContext(ioDispatcher) {
                BackupManager.createBackup(context, object : BackupManager.ProgressListener {
                    override fun onProgress(message: String) {
                        _uiState.value = UiState.Loading(message)
                    }
                })
            }
            if (backupFile != null) {
                _uiState.value = UiState.Loading(context.getString(R.string.migration_status_uploading_dropbox))
                val success = DropboxBackupManager.uploadBackup(context, backupFile)
                if (success) {
                    _uiState.value = UiState.Success(
                        context.getString(R.string.migration_success_backup_uploaded_dropbox)
                    )
                } else {
                    _uiState.value = UiState.Error(context.getString(R.string.migration_error_dropbox_upload_failed))
                }
            } else {
                _uiState.value = UiState.Error(context.getString(R.string.migration_error_create_backup_failed))
            }
        }
    }

    /**
     * Creates a local backup and uploads it to all enabled cloud providers (Dropbox and/or Google Drive)
     * via the shared [BackupOrchestrator] pipeline (`REQ-MIG-036`, `REQ-MIG-061.5`).
     */
    fun uploadToCloud(
        context: Context,
        dispatcher: CoroutineDispatcher = ioDispatcher
    ): Job {
        return viewModelScope.launch(dispatcher) {
            val execution = BackupOrchestrator.executeBackupAndUpload(
                context = context,
                requireCloudProvider = true,
                onProgress = { message -> _uiState.value = UiState.Loading(message) }
            )
            _uiState.value = when (execution.outcome) {
                BackupOrchestrator.BackupOutcome.NO_CLOUD_PROVIDER ->
                    UiState.Error(context.getString(R.string.cloud_backup_no_provider_dialog_message))
                BackupOrchestrator.BackupOutcome.LOCK_CONTENTION ->
                    UiState.Error(context.getString(R.string.migration_error_backup_already_in_progress))
                BackupOrchestrator.BackupOutcome.LOCAL_FAILED ->
                    UiState.Error(context.getString(R.string.migration_error_create_backup_failed))
                BackupOrchestrator.BackupOutcome.CLOUD_SUCCESS ->
                    UiState.Success(context.getString(R.string.migration_success_backup_uploaded_cloud))
                BackupOrchestrator.BackupOutcome.CLOUD_PARTIAL_SUCCESS ->
                    UiState.Success(context.getString(R.string.migration_success_backup_partially_uploaded_cloud))
                BackupOrchestrator.BackupOutcome.CLOUD_FAILED ->
                    UiState.Error(context.getString(R.string.migration_error_cloud_upload_failed))
                BackupOrchestrator.BackupOutcome.LOCAL_SUCCESS ->
                    UiState.Success(context.getString(R.string.migration_success_backup_created))
            }
        }
    }

    /**
     * Alias for [uploadToCloud] (REQ-MIG-036).
     */
    fun uploadToEnabledClouds(
        context: Context,
        dispatcher: CoroutineDispatcher = ioDispatcher
    ): Job = uploadToCloud(context, dispatcher)

    fun restoreFromDropbox(context: Context) {
        viewModelScope.launch(ioDispatcher) {
            val credential = TrainingApplication.readDropboxCredential()
            if (credential == null || !TrainingApplication.uploadToDropbox()) {
                _uiState.value = UiState.Error(context.getString(R.string.dropbox_disconnected_status))
                return@launch
            }
            _uiState.value = UiState.Loading(context.getString(R.string.migration_status_downloading_dropbox))
            val tempFile = File(context.cacheDir, "dropbox_restore_${System.nanoTime()}.attbackup")
            try {
                val downloadSuccess = DropboxBackupManager.downloadBackup(context, tempFile)
                if (downloadSuccess) {
                    val success = MigrationEngine.performFullRestore(
                        context,
                        tempFile,
                        object : MigrationEngine.ProgressListener {
                            override fun onProgress(message: String) {
                                _uiState.value = UiState.Loading(message)
                            }
                        }
                    )
                    if (!success) {
                        _uiState.value = UiState.Error(context.getString(R.string.restore_failed))
                    }
                } else {
                    _uiState.value = UiState.Error(context.getString(R.string.migration_error_dropbox_download_failed))
                }
            } catch (ce: CancellationException) {
                throw ce
            } catch (e: Exception) {
                Log.e("BackupRestoreVM", "Dropbox restore failed", e)
                _uiState.value = UiState.Error(context.getString(R.string.migration_error_dropbox_download_failed))
            } finally {
                if (tempFile.exists()) {
                    tempFile.delete()
                }
            }
        }
    }

    fun uploadToGoogleDrive(context: Context) {
        viewModelScope.launch {
            if (!TrainingApplication.uploadToGoogleDrive()) {
                _uiState.value = UiState.Error(context.getString(R.string.google_drive_disconnected_status))
                return@launch
            }
            var token = TrainingApplication.getGoogleDriveAuthToken()
            if (token.isNullOrBlank()) {
                token = withContext(ioDispatcher) {
                    GoogleDriveAuthManager.refreshTokenSync(context.applicationContext ?: context).getOrNull()
                }
            }
            if (token.isNullOrBlank()) {
                _uiState.value = UiState.Error(context.getString(R.string.google_drive_disconnected_status))
                return@launch
            }
            _uiState.value = UiState.Loading(context.getString(R.string.migration_status_creating_backup))
            val backupFile = withContext(ioDispatcher) {
                BackupManager.createBackup(context, object : BackupManager.ProgressListener {
                    override fun onProgress(message: String) {
                        _uiState.value = UiState.Loading(message)
                    }
                })
            }
            if (backupFile != null) {
                _uiState.value = UiState.Loading(context.getString(R.string.migration_status_uploading_google_drive))
                val success = GoogleDriveBackupManager.uploadBackup(context, backupFile)
                if (success) {
                    _uiState.value = UiState.Success(
                        context.getString(R.string.migration_success_backup_uploaded_google_drive)
                    )
                } else {
                    _uiState.value = UiState.Error(
                        context.getString(R.string.migration_error_google_drive_upload_failed)
                    )
                }
            } else {
                _uiState.value = UiState.Error(context.getString(R.string.migration_error_create_backup_failed))
            }
        }
    }

    fun restoreFromGoogleDrive(context: Context) {
        viewModelScope.launch(ioDispatcher) {
            if (!TrainingApplication.uploadToGoogleDrive()) {
                _uiState.value = UiState.Error(context.getString(R.string.google_drive_disconnected_status))
                return@launch
            }
            val tempFile = File(context.cacheDir, "google_drive_restore_${System.nanoTime()}.attbackup")
            try {
                var token = TrainingApplication.getGoogleDriveAuthToken()
                if (token.isNullOrBlank()) {
                    token = GoogleDriveAuthManager.refreshTokenSync(context.applicationContext ?: context).getOrNull()
                }
                if (token.isNullOrBlank()) {
                    _uiState.value = UiState.Error(context.getString(R.string.google_drive_disconnected_status))
                    return@launch
                }
                _uiState.value = UiState.Loading(context.getString(R.string.migration_status_downloading_google_drive))
                val downloadSuccess = GoogleDriveBackupManager.downloadBackup(context, tempFile)
                if (downloadSuccess) {
                    val success = MigrationEngine.performFullRestore(
                        context,
                        tempFile,
                        object : MigrationEngine.ProgressListener {
                            override fun onProgress(message: String) {
                                _uiState.value = UiState.Loading(message)
                            }
                        }
                    )
                    if (!success) {
                        _uiState.value = UiState.Error(context.getString(R.string.restore_failed))
                    }
                } else {
                    _uiState.value = UiState.Error(
                        context.getString(R.string.migration_error_google_drive_download_failed)
                    )
                }
            } catch (ce: CancellationException) {
                throw ce
            } catch (e: Exception) {
                Log.e("BackupRestoreVM", "Google Drive restore failed", e)
                _uiState.value = UiState.Error(
                    context.getString(R.string.migration_error_google_drive_download_failed)
                )
            } finally {
                if (tempFile.exists()) {
                    tempFile.delete()
                }
            }
        }
    }

    fun performFullRestore(context: Context, uri: Uri) {
        viewModelScope.launch(ioDispatcher) {
            _uiState.value = UiState.Loading(context.getString(R.string.migration_status_processing_backup))
            val tempFile = File(context.cacheDir, "restore_upload_${System.nanoTime()}.attbackup")
            try {
                val input = context.contentResolver.openInputStream(uri)
                    ?: throw IOException("Unable to open backup URI: $uri")
                input.use { stream ->
                    FileOutputStream(tempFile).use { output ->
                        stream.copyTo(output)
                    }
                }

                val success = MigrationEngine.performFullRestore(
                    context,
                    tempFile,
                    object : MigrationEngine.ProgressListener {
                        override fun onProgress(message: String) {
                            _uiState.value = UiState.Loading(message)
                        }
                    }
                )
                if (!success) {
                    _uiState.value = UiState.Error(context.getString(R.string.restore_failed))
                }
                // If success, the app restarts, so we don't need to update state
            } catch (ce: CancellationException) {
                throw ce
            } catch (e: Exception) {
                _uiState.value = UiState.Error(
                    context.getString(R.string.migration_error_process_backup_failed, e.message.orEmpty())
                )
            } finally {
                if (tempFile.exists()) {
                    tempFile.delete()
                }
            }
        }
    }

    fun getAutomaticBackupTimestamp(context: Context): Long? {
        val backupFile = File(BackupManager.getBackupDir(context), BackupManager.BACKUP_FILENAME)
        return if (backupFile.exists() && backupFile.length() > 0) backupFile.lastModified() else null
    }

    fun restoreFromLocalBackup(context: Context) {
        viewModelScope.launch(ioDispatcher) {
            val backupFile = File(BackupManager.getBackupDir(context), BackupManager.BACKUP_FILENAME)
            if (!backupFile.exists() || backupFile.length() == 0L) {
                _uiState.value = UiState.Error(context.getString(R.string.restore_automatic_backup_not_found))
                return@launch
            }
            _uiState.value = UiState.Loading(context.getString(R.string.migration_status_processing_backup))
            try {
                val success = MigrationEngine.performFullRestore(
                    context,
                    backupFile,
                    object : MigrationEngine.ProgressListener {
                        override fun onProgress(message: String) {
                            _uiState.value = UiState.Loading(message)
                        }
                    }
                )
                if (!success) {
                    _uiState.value = UiState.Error(context.getString(R.string.restore_failed))
                }
            } catch (ce: CancellationException) {
                throw ce
            } catch (e: Exception) {
                _uiState.value = UiState.Error(
                    context.getString(R.string.migration_error_restore_local_backup_failed, e.message.orEmpty())
                )
            }
        }
    }

    fun analyzeImport(context: Context, uri: Uri): Job {
        return viewModelScope.launch(ioDispatcher) {
            _uiState.value = UiState.Loading(context.getString(R.string.migration_status_analyzing_backup))
            cleanupActiveStagedImport()
            val stagingRoot = File(context.cacheDir, "import_analysis")
            val stagedDir = File(stagingRoot, "session_${System.nanoTime()}")
            val tempFile = File(context.cacheDir, "import_analysis_${System.nanoTime()}.attbackup")
            try {
                val sha256 = copyUriToFileWithSha256(context, uri, tempFile)
                val analysis = ImportEngine.analyzeBackupToStaging(context, tempFile, stagedDir)
                if (analysis.sportTypes.isNotEmpty()) {
                    storeActiveStagedImport(
                        StagedBackupSession(
                            uriString = uri.toString(),
                            archiveSha256 = sha256,
                            stagedDir = stagedDir
                        )
                    )
                    _uiState.value = UiState.MappingRequired(uri, analysis)
                } else {
                    stagedDir.deleteRecursively()
                    _uiState.value = UiState.Error(context.getString(R.string.migration_error_no_workouts_in_backup))
                }
            } catch (ce: CancellationException) {
                stagedDir.deleteRecursively()
                throw ce
            } catch (e: Exception) {
                stagedDir.deleteRecursively()
                _uiState.value = UiState.Error(
                    context.getString(R.string.migration_error_analysis_failed, e.message.orEmpty())
                )
            } finally {
                if (tempFile.exists()) {
                    tempFile.delete()
                }
            }
        }
    }

    fun performIncrementalImport(
        context: Context,
        uri: Uri,
        sportMapping: Map<Long, Long>,
        equipmentMapping: Map<Long, Long>
    ): Job {
        return viewModelScope.launch(ioDispatcher) {
            _uiState.value = UiState.Loading(context.getString(R.string.migration_status_preparing_import))
            val claimedSession = claimActiveStagedImport()
            val listener = object : ImportEngine.ProgressListener {
                override fun onProgress(current: Int, total: Int, name: String) {
                    _uiState.value = UiState.Progress(current, total, name)
                }

                override fun onStatus(message: String) {
                    _uiState.value = UiState.Loading(message)
                }
            }

            try {
                val canReuseStaging = claimedSession != null &&
                    claimedSession.uriString == uri.toString() &&
                    ImportEngine.hasRequiredStagedDatabases(claimedSession.stagedDir) &&
                    computeStreamSha256(context, uri) == claimedSession.archiveSha256

                val importedCount = if (canReuseStaging) {
                    ImportEngine.performIncrementalImportFromStaging(
                        context = context,
                        stagedDir = claimedSession.stagedDir,
                        sportTypeMapping = sportMapping,
                        equipmentMapping = equipmentMapping,
                        listener = listener
                    )
                } else {
                    claimedSession?.stagedDir?.deleteRecursively()
                    val tempFile = File(context.cacheDir, "import_upload_${System.nanoTime()}.attbackup")
                    try {
                        copyUriToFileWithSha256(context, uri, tempFile)
                        ImportEngine.performIncrementalImport(
                            context, tempFile, sportMapping, equipmentMapping, listener
                        )
                    } finally {
                        if (tempFile.exists()) {
                            tempFile.delete()
                        }
                    }
                }

                _uiState.value = UiState.Success(
                    context.getString(R.string.migration_success_imported_workouts, importedCount)
                )
            } catch (ce: CancellationException) {
                claimedSession?.stagedDir?.deleteRecursively()
                throw ce
            } catch (e: Exception) {
                claimedSession?.stagedDir?.deleteRecursively()
                _uiState.value = UiState.Error(
                    context.getString(R.string.migration_error_import_failed, e.message.orEmpty())
                )
            } finally {
                claimedSession?.stagedDir?.deleteRecursively()
            }
        }
    }

    fun importLegacyFile(
        context: Context,
        uri: Uri,
        format: String,
        dispatcher: kotlinx.coroutines.CoroutineDispatcher = Dispatchers.IO
    ): Job {
        return importWorkoutFiles(context, listOf(uri), format, dispatcher)
    }

    /**
     * Ingests a Strava bulk export ZIP archive with activities.csv metadata and compressed streams (REQ-MIG-048).
     */
    fun importStravaArchive(
        context: Context,
        archiveUri: Uri,
        dispatcher: kotlinx.coroutines.CoroutineDispatcher = Dispatchers.IO
    ): Job {
        return viewModelScope.launch(dispatcher) {
            _uiState.value = UiState.Loading(context.getString(R.string.import_strava_archive_progress, 0, 0))
            try {
                val listener = createLegacyListener()
                val (result, batch) = withBulkImportBatch { batch ->
                    StravaBulkExportImporter.importArchive(context, archiveUri, listener) to batch
                }
                if (result.importedCount > 0 || result.mergedCount > 0) {
                    reconcileBulkImportBatch(
                        context = getApplication(),
                        refreshClimbs = batch?.hasPersistedClimbs == true,
                        logTag = "BackupRestoreVM"
                    )
                }
                val hasSuccessOrMerge = result.importedCount > 0 || result.mergedCount > 0
                if (result.mergedCount > 0) {
                    val msg = if (result.failedCount > 0) {
                        context.getString(
                            R.string.import_strava_archive_summary_with_merged_and_errors,
                            result.importedCount,
                            result.mergedCount,
                            result.skippedCount,
                            result.failedCount
                        )
                    } else {
                        context.getString(
                            R.string.import_strava_archive_summary_with_merged,
                            result.importedCount,
                            result.mergedCount,
                            result.skippedCount
                        )
                    }
                    _uiState.value = UiState.Success(msg, result.lastImportedWorkoutId)
                } else if (result.importedCount > 0 && result.failedCount == 0) {
                    _uiState.value = UiState.Success(
                        context.getString(R.string.import_strava_archive_summary_success, result.importedCount, result.skippedCount),
                        result.lastImportedWorkoutId
                    )
                } else if (hasSuccessOrMerge || result.skippedCount > 0) {
                    _uiState.value = UiState.Success(
                        context.getString(R.string.import_strava_archive_summary_with_errors, result.importedCount, result.skippedCount, result.failedCount),
                        result.lastImportedWorkoutId
                    )
                } else if (result.failedCount > 0) {
                    _uiState.value = UiState.Error(
                        context.getString(R.string.import_strava_archive_summary_with_errors, result.importedCount, result.skippedCount, result.failedCount)
                    )
                } else {
                    _uiState.value = UiState.Success(
                        context.getString(R.string.import_strava_archive_summary_success, 0, 0),
                        null
                    )
                }
            } catch (ce: CancellationException) {
                throw ce
            } catch (e: Exception) {
                Log.e("BackupRestoreVM", "Failed to import Strava archive", e)
                _uiState.value = UiState.Error(
                    context.getString(R.string.migration_error_strava_archive_failed, e.message.orEmpty())
                )
            }
        }
    }

    /**
     * Imports multiple Garmin FIT workout files sequentially with duplicate skipping (REQ-DAT-019).
     */
    fun importFitFiles(
        context: Context,
        uris: List<Uri>,
        dispatcher: kotlinx.coroutines.CoroutineDispatcher = Dispatchers.IO
    ): Job {
        return importWorkoutFiles(context, uris, "fit", dispatcher)
    }

    /**
     * Recursively scans an Android Storage Access Framework (SAF) directory tree for workout files
     * and bulk-imports them with duplicate skipping and reconciliation (REQ-UI-363, ATT-3491).
     */
    fun importWorkoutDirectory(
        context: Context,
        treeUri: Uri,
        format: String,
        dispatcher: kotlinx.coroutines.CoroutineDispatcher = Dispatchers.IO
    ): Job {
        saveClusteringTolerances()
        return viewModelScope.launch(dispatcher) {
            _uiState.value = UiState.Loading(context.getString(R.string.import_directory_scanning))

            val discoveredUris = SafDirectoryScanner.scanDirectory(
                context = context,
                treeUri = treeUri,
                targetFormat = format
            )

            if (discoveredUris.isEmpty()) {
                val formatLabel = format.uppercase(Locale.ROOT)
                _uiState.value = UiState.Success(
                    context.getString(R.string.import_directory_no_files_found, formatLabel),
                    null
                )
                return@launch
            }

            importWorkoutFilesInternal(context, discoveredUris, format)
        }
    }

    /**
     * Ingests a batch of workout files (FIT, TCX, GPX) sequentially with duplicate skipping,
     * progress feedback, and post-import database reconciliation (REQ-DAT-019, REQ-UI-293, ATT-3315).
     */
    fun importWorkoutFiles(
        context: Context,
        uris: List<Uri>,
        format: String,
        dispatcher: kotlinx.coroutines.CoroutineDispatcher = Dispatchers.IO
    ): Job {
        if (uris.isEmpty()) return Job().apply { complete() }
        saveClusteringTolerances()
        return viewModelScope.launch(dispatcher) {
            importWorkoutFilesInternal(context, uris, format)
        }
    }

    private suspend fun importWorkoutFilesInternal(
        context: Context,
        uris: List<Uri>,
        format: String
    ) {
        val totalFiles = uris.size
        var importedCount = 0
        var mergedCount = 0
        var skippedCount = 0
        var failedCount = 0
        var lastImportedWorkoutId: Long? = null
        var lastMergedWorkoutId: Long? = null

        val normalizedFormat = format.lowercase(Locale.ROOT)
        val progressFormatString = if (normalizedFormat == "fit") {
            context.getString(R.string.import_fit_progress, 0, totalFiles)
        } else {
            context.getString(R.string.import_workout_files_progress, 0, totalFiles)
        }
        _uiState.value = UiState.Loading(progressFormatString)

        val existingSnapshot = ExistingWorkoutsSnapshot.create(context)

        // Pre-sort URIs chronologically ascending by resolved filename (REQ-MIG-049.3, ATT-6039, Rule 36 DRY)
        val sortedUris = if (uris.size > 1) {
            uris.map { uri ->
                val name = ImportFileValidator.resolveDisplayName(context, uri)
                    ?: runCatching { uri.lastPathSegment }.getOrNull()
                    ?: runCatching { uri.toString() }.getOrDefault("")
                name to uri
            }.sortedWith { a, b ->
                val cmp = String.CASE_INSENSITIVE_ORDER.compare(a.first, b.first)
                if (cmp != 0) cmp else runCatching { a.second.toString().compareTo(b.second.toString()) }.getOrDefault(0)
            }.map { it.second }
        } else {
            uris
        }

        withBulkImportBatch(enabled = totalFiles > 1) { batch ->
            sortedUris.forEachIndexed { index, uri ->
                currentCoroutineContext().ensureActive()
                val progressStepString = if (normalizedFormat == "fit") {
                    context.getString(R.string.import_fit_progress, index + 1, totalFiles)
                } else {
                    context.getString(R.string.import_workout_files_progress, index + 1, totalFiles)
                }
                _uiState.value = UiState.Loading(progressStepString)

                val displayName = ImportFileValidator.resolveDisplayName(context, uri)
                val candidateBaseName = if (
                    !displayName.isNullOrBlank() && !displayName.startsWith("legacy_import", ignoreCase = true)
                ) {
                    displayName.substringBeforeLast(".").removeSuffix("-TMP").removeSuffix("~")
                } else {
                    null
                }
                val incomingSource = displayName?.let {
                    com.atrainingtracker.trainingtracker.migration.parsers.WorkoutParser.forFormat(it)?.workoutSource
                } ?: LegacyImportEngine.resolveSourceFromFormatHint(normalizedFormat)

                // REQ-MIG-063.1: Skip fast-skip on single-file explicit imports so users can merge same-format files;
                // on multi-file batches use format-aware canFastSkip so cross-format duplicates proceed to merge.
                if (totalFiles > 1 && candidateBaseName != null && existingSnapshot.canFastSkip(candidateBaseName, incomingSource)) {
                    if (TrainingApplication.getDebug(true)) {
                        Log.d("BackupRestoreVM", "Fast-forwarding duplicate workout file: $candidateBaseName")
                    }
                    skippedCount++
                    return@forEachIndexed
                }

                val importTempDir = File(File(context.cacheDir, "import_temp"), "saf_${System.nanoTime()}_$index")
                try {
                    val tempFile = stageSafImportFile(context, uri, displayName, normalizedFormat, index, importTempDir)
                    val fileExt = if (tempFile.name.contains('.')) {
                        tempFile.name.substringAfterLast('.').lowercase(Locale.ROOT)
                    } else {
                        normalizedFormat
                    }
                    val effectiveSource = LegacyImportEngine.resolveSourceFromFormatHint(fileExt) ?: incomingSource
                    val result = when (fileExt) {
                        "tcx" -> LegacyImportEngine.importFromTcxResult(context, tempFile, createLegacyListener(), uploadToStravaOnImport)
                        "gpx" -> LegacyImportEngine.importFromGpxResult(context, tempFile, createLegacyListener(), uploadToStravaOnImport)
                        "fit" -> LegacyImportEngine.importFromFitResult(context, tempFile, createLegacyListener(), uploadToStravaOnImport)
                        else -> LegacyImportEngine.ImportResult(LegacyImportEngine.ImportStatus.FAILED)
                    }

                    when (result.status) {
                        LegacyImportEngine.ImportStatus.SUCCESS -> {
                            importedCount++
                            if (candidateBaseName != null) {
                                existingSnapshot.register(candidateBaseName, source = effectiveSource)
                            }
                            if (result.workoutId != null) {
                                lastImportedWorkoutId = result.workoutId
                            }
                        }
                        LegacyImportEngine.ImportStatus.MERGED -> {
                            mergedCount++
                            if (candidateBaseName != null) {
                                existingSnapshot.register(candidateBaseName, source = effectiveSource)
                            }
                            if (result.workoutId != null) {
                                lastMergedWorkoutId = result.workoutId
                            }
                        }
                        LegacyImportEngine.ImportStatus.DUPLICATE_SKIPPED -> {
                            skippedCount++
                            if (candidateBaseName != null) {
                                existingSnapshot.register(candidateBaseName, source = effectiveSource)
                            }
                        }
                        LegacyImportEngine.ImportStatus.FAILED -> failedCount++
                    }
                } catch (ce: CancellationException) {
                    throw ce
                } catch (e: Exception) {
                    Log.e("BackupRestoreVM", "Failed to import $format URI $uri: ${e.message}", e)
                    failedCount++
                } finally {
                    importTempDir.deleteRecursively()
                }
            }

            if (importedCount > 0 || mergedCount > 0) {
                reconcileBulkImportBatch(
                    context = getApplication(),
                    refreshClimbs = totalFiles > 1 && batch?.hasPersistedClimbs == true,
                    logTag = "BackupRestoreVM"
                )
            }
        }

        val resolvedWorkoutId = lastImportedWorkoutId ?: lastMergedWorkoutId
        if (totalFiles == 1 && mergedCount == 1) {
            _uiState.value = UiState.Success(
                context.getString(R.string.import_single_merged_success),
                lastMergedWorkoutId
            )
        } else if (totalFiles == 1 && normalizedFormat != "fit") {
            val fileExt = format.uppercase(Locale.ROOT)
            if (importedCount > 0) {
                _uiState.value = UiState.Success(
                    context.getString(R.string.migration_success_imported_single_format, fileExt),
                    lastImportedWorkoutId
                )
            } else if (skippedCount > 0) {
                _uiState.value = UiState.Success(context.getString(R.string.import_fit_summary_success, 0, 1), null)
            } else {
                _uiState.value = UiState.Error(
                    context.getString(R.string.migration_error_single_workout_import_failed)
                )
            }
        } else {
            val resultMsg = when {
                mergedCount > 0 && failedCount > 0 ->
                    context.getString(R.string.import_fit_summary_with_merged_and_errors, importedCount, mergedCount, skippedCount, failedCount)
                mergedCount > 0 ->
                    context.getString(R.string.import_fit_summary_with_merged, importedCount, mergedCount, skippedCount)
                failedCount > 0 ->
                    context.getString(R.string.import_fit_summary_with_errors, importedCount, skippedCount, failedCount)
                else ->
                    context.getString(R.string.import_fit_summary_success, importedCount, skippedCount)
            }

            if (importedCount > 0 || mergedCount > 0 || skippedCount > 0) {
                _uiState.value = UiState.Success(resultMsg, if (importedCount > 0 || mergedCount > 0) resolvedWorkoutId else null)
            } else {
                _uiState.value = UiState.Error(resultMsg)
            }
        }
    }

    private fun stageSafImportFile(
        context: Context,
        uri: Uri,
        displayName: String?,
        normalizedFormat: String,
        index: Int,
        importTempDir: File
    ): File {
        importTempDir.mkdirs()
        val safeFormat = normalizedFormat.filter { it.isLetterOrDigit() }.ifBlank { "dat" }
        val rawFileName = displayName?.takeIf { it.isNotBlank() }
            ?: "import_${System.currentTimeMillis()}_$index.$safeFormat"
        val tempFile = SecureZipExtractor.sanitizeDriveFileName(rawFileName, importTempDir)
        val input = context.contentResolver.openInputStream(uri)
            ?: throw IOException("Unable to open workout URI: $uri")
        input.use { stream ->
            tempFile.outputStream().use { output -> stream.copyTo(output) }
        }
        return tempFile
    }

    fun bulkRecoverLegacyData(
        context: Context,
        format: String = "all",
        dispatcher: CoroutineDispatcher = ioDispatcher
    ): Job = executeBulkCloudRecovery(
        dispatcher = dispatcher,
        initMessage = context.getString(R.string.migration_status_initializing_legacy_recovery),
        precheckErrorMessage = {
            val credential = TrainingApplication.readDropboxCredential()
            if (credential == null || !TrainingApplication.uploadToDropbox()) {
                context.getString(R.string.dropbox_disconnected_status)
            } else {
                null
            }
        },
        emptyScanDiagnosticResId = null,
        recover = { listener ->
            LegacyImportEngine.bulkRecoverFromDropbox(context, format, listener, uploadToStravaOnImport)
        }
    )

    fun bulkRecoverGoogleDriveData(
        context: Context,
        format: String = "all",
        dispatcher: CoroutineDispatcher = ioDispatcher
    ): Job = executeBulkCloudRecovery(
        dispatcher = dispatcher,
        initMessage = context.getString(R.string.migration_status_initializing_google_drive_recovery),
        precheckErrorMessage = {
            if (!TrainingApplication.uploadToGoogleDrive()) {
                context.getString(R.string.google_drive_disconnected_status)
            } else {
                var token = TrainingApplication.getGoogleDriveAuthToken()
                if (token.isNullOrBlank()) {
                    token = GoogleDriveAuthManager.refreshTokenSync(context.applicationContext ?: context).getOrNull()
                }
                if (token.isNullOrBlank()) context.getString(R.string.google_drive_disconnected_status) else null
            }
        },
        emptyScanDiagnosticResId = R.string.google_drive_scan_empty_diagnostic,
        recover = { listener ->
            LegacyImportEngine.bulkRecoverFromGoogleDrive(context, format, listener, uploadToStravaOnImport)
        }
    )

    private fun executeBulkCloudRecovery(
        dispatcher: kotlinx.coroutines.CoroutineDispatcher,
        initMessage: String,
        precheckErrorMessage: suspend () -> String?,
        emptyScanDiagnosticResId: Int?,
        recover: suspend (LegacyImportEngine.ProgressListener) -> LegacyImportEngine.RecoveryResult
    ): Job {
        saveClusteringTolerances()
        return viewModelScope.launch(dispatcher) {
            val precheckError = precheckErrorMessage()
            if (precheckError != null) {
                _uiState.value = UiState.Error(precheckError)
                return@launch
            }
            _uiState.value = UiState.Loading(initMessage)
            val (result, batch) = withBulkImportBatch { batch ->
                recover(createLegacyListener()) to batch
            }
            val app = getApplication<Application>()
            val message = when {
                result.mergedCount > 0 && result.failedCount > 0 -> app.getString(
                    R.string.legacy_import__finished_with_merged_and_failed,
                    result.importedCount,
                    result.mergedCount,
                    result.skippedCount,
                    result.failedCount,
                    result.totalScanned
                )
                result.mergedCount > 0 -> app.getString(
                    R.string.legacy_import__finished_with_merged,
                    result.importedCount,
                    result.mergedCount,
                    result.skippedCount,
                    result.totalScanned
                )
                result.failedCount > 0 -> app.getString(
                    R.string.legacy_import__finished_with_failed,
                    result.importedCount,
                    result.skippedCount,
                    result.failedCount,
                    result.totalScanned
                )
                result.skippedCount > 0 -> app.getString(
                    R.string.legacy_import__finished_with_skipped,
                    result.importedCount,
                    result.skippedCount,
                    result.totalScanned
                )
                result.totalScanned == 0 && emptyScanDiagnosticResId != null ->
                    app.getString(emptyScanDiagnosticResId)
                else -> app.getString(
                    R.string.legacy_import__finished_all_new,
                    result.importedCount,
                    result.totalScanned
                )
            }
            if (result.importedCount > 0 || result.mergedCount > 0) {
                reconcileBulkImportBatch(
                    context = app,
                    refreshClimbs = batch?.hasPersistedClimbs == true,
                    logTag = "BackupRestoreVM"
                )
            }
            _uiState.value = UiState.Success(message)
        }
    }

    private fun createLegacyListener() = object : LegacyImportEngine.ProgressListener {
        override fun onProgress(current: Int, total: Int, name: String) {
            _uiState.value = UiState.Progress(current, total, name)
        }

        override fun onStatus(message: String) {
            _uiState.value = UiState.Loading(message)
        }

        override suspend fun onNewClusterCandidate(
            date: String,
            start: LatLng,
            end: LatLng,
            apex: LatLng,
            distance: Double,
            bSportType: BSportType,
            polyline: String,
            workoutName: String?,
            candidateSportTypes: Set<BSportType>,
            minAltPos: LatLng?,
            maxAltPos: LatLng?
        ): LegacyImportEngine.ClusterDecision {
            // ATT-349 / REQ-MIG-067.2: Balanced semaphore permit & guaranteed queue cleanup on cancellation
            return interactionSemaphore.withPermit {
                val deferred = CompletableDeferred<LegacyImportEngine.ClusterDecision>()
                val interaction = ClusterInteraction(
                    date, start, end, apex, distance, bSportType, polyline, deferred,
                    workoutName, candidateSportTypes, minAltPos, maxAltPos
                )
                try {
                    _interactionQueue.update { it + interaction }
                    deferred.await()
                } finally {
                    _interactionQueue.update { queue -> queue.filterNot { it === interaction } }
                }
            }
        }
    }

    fun clearState() {
        cleanupActiveStagedImport()
        _uiState.value = UiState.Idle
    }

    override fun onCleared() {
        cleanupActiveStagedImport()
        super.onCleared()
    }
}
