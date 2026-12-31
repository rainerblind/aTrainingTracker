/*
 * aTrainingTracker (ANT+ BTLE)
 * Copyright (c) 2011 - 2026 Rainer Blind <rainer.blind@gmail.com>
 *
 * This program is free software: you can redistribute it and/or modify
 * it under the terms of the GNU General Public License as published by
 * the Free Software Foundation, either version 3 of the License, or
 * (at your option) any later version.
 *
 * This program is distributed in the hope that it will be useful,
 * but WITHOUT ANY WARRANTY; without even the implied warranty of
 * MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the
 * GNU General Public License for more details.
 *
 * You should have received a copy of the GNU General Public License
 * along with this program.  If not, see https://www.gnu.org/licenses/gpl-3.0
 */

package com.atrainingtracker.trainingtracker.repositories

import android.content.Context
import android.util.Log
import androidx.lifecycle.MutableLiveData
import com.atrainingtracker.BuildConfig
import com.atrainingtracker.banalservice.sensor.SensorType
import com.atrainingtracker.trainingtracker.TrainingApplication
import com.atrainingtracker.trainingtracker.database.ExtremaType
import com.atrainingtracker.trainingtracker.database.LapsDatabaseManager
import com.atrainingtracker.trainingtracker.database.WorkoutClusterEngine
import com.atrainingtracker.trainingtracker.database.WorkoutSamplesDatabaseManager
import com.atrainingtracker.trainingtracker.database.WorkoutSamplesRepositoryDao
import com.atrainingtracker.trainingtracker.database.WorkoutSummariesDatabaseManager
import com.atrainingtracker.trainingtracker.database.WorkoutSummariesRepositoryDao
import com.atrainingtracker.trainingtracker.database.WorkoutSummaryRowDto
import com.atrainingtracker.trainingtracker.exporter.ExportManager
import com.atrainingtracker.trainingtracker.exporter.ExportType
import com.atrainingtracker.trainingtracker.exporter.db.StravaUploadDbHelper
import com.atrainingtracker.trainingtracker.physiology.ResolvedTrainingLoad
import com.atrainingtracker.trainingtracker.tracker.model.LiveWorkoutCardStateStore
import com.atrainingtracker.trainingtracker.tracker.model.PostProcessingExportDeferralBridge
import com.atrainingtracker.trainingtracker.ui.aftermath.DeletionProgress
import com.atrainingtracker.trainingtracker.ui.aftermath.RaceResult
import com.atrainingtracker.trainingtracker.ui.aftermath.RadarTrafficSummary
import com.atrainingtracker.trainingtracker.ui.aftermath.WorkoutData
import com.atrainingtracker.trainingtracker.ui.aftermath.WorkoutMutationEvent
import com.atrainingtracker.trainingtracker.ui.aftermath.formatExtremaSensorValue
import com.atrainingtracker.trainingtracker.ui.aftermath.toClusterWorkoutSnapshot
import com.atrainingtracker.trainingtracker.ui.aftermath.workoutlist.WorkoutDeletionNotificationManager
import com.atrainingtracker.trainingtracker.ui.components.export.ExportStatusDataProvider
import com.atrainingtracker.trainingtracker.ui.components.export.ExportStatusEntry
import com.atrainingtracker.trainingtracker.ui.components.export.ExportStatusGroupData
import com.atrainingtracker.trainingtracker.ui.components.export.ExportStatusRepository
import com.atrainingtracker.trainingtracker.ui.util.SingleLiveEvent
import com.atrainingtracker.trainingtracker.util.rethrowIfCancellation
import com.atrainingtracker.trainingtracker.util.runCatchingCancellable
import com.atrainingtracker.trainingtracker.zones.HrvSessionThreshold
import androidx.collection.LruCache
import com.google.android.gms.maps.model.LatLng
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicBoolean
import com.atrainingtracker.trainingtracker.repositories.TrainingLoadThresholdResolver as LoadResolver

/**
 * Domain representation of aggregated workout statistics for an equipment item or period (`REQ-UI-511.1`).
 */
data class WorkoutStatsSummary(
    val totalDistanceM: Double = 0.0,
    val totalActiveTimeS: Long = 0L,
    val totalAscentM: Int = 0,
    val firstUsage: String? = null,
    val lastUsage: String? = null,
    val count: Int = 0
)

/** Shared lazy manager providers passed to [WorkoutRepository] domain collaborators. */
internal data class WorkoutRepositoryManagers(
    val summariesManager: () -> WorkoutSummariesDatabaseManager,
    val samplesManager: () -> WorkoutSamplesDatabaseManager,
    val lapsDatabaseManager: () -> LapsDatabaseManager,
    val exportManager: () -> ExportManager,
    val stravaUploadDbHelper: () -> StravaUploadDbHelper,
    val raceResultsStore: () -> RaceResultsStore,
    val mapper: () -> WorkoutDataMapper,
    val batchMetadataLoader: () -> BatchMetadataLoader
)

/** Shared reactive cache state handles owned by [WorkoutRepository] and operated on by sync helpers. */
internal data class WorkoutCacheHandles(
    val allWorkouts: MutableStateFlow<List<WorkoutData>>,
    val initialWorkoutLoaded: SingleLiveEvent<WorkoutData>,
    val deletionProgress: MutableLiveData<DeletionProgress>,
    val saveFinishedEvent: SingleLiveEvent<Pair<Long, Boolean>>,
    val deleteFinishedEvent: SingleLiveEvent<Pair<Long, Boolean>>,
    val isListLoading: AtomicBoolean,
    val deletedDuringLoadIds: MutableSet<Long>,
    val activeReloadWorkoutIds: MutableSet<Long>,
    val dirtyReloadWorkoutIds: MutableSet<Long>,
    val pendingNotifyInitialLoadedIds: MutableSet<Long>,
    val activeCascadeTrackers: ConcurrentHashMap<Long, AtomicBoolean>
)

/** Callback bridge from [WorkoutRepositoryCacheSyncService] back into sibling repository collaborators. */
internal data class WorkoutCacheSyncCallbacks(
    val mapper: () -> WorkoutDataMapper,
    val batchMetadataLoader: () -> BatchMetadataLoader,
    val deletionCoordinator: () -> WorkoutDeletionCoordinator,
    val deletionHelper: () -> WorkoutDeletionHelper,
    val notificationManagerProvider: () -> ((Context) -> WorkoutDeletionNotificationManager)?,
    val getRadarTrafficSummary: (String) -> RadarTrafficSummary?,
    val extractClimbs: suspend (Long) -> List<Long>,
    val deleteRaceResult: (Long) -> Boolean,
    val upsertRaceResult: (RaceResult) -> Long,
    val emitMutationEvent: (WorkoutMutationEvent) -> Unit
)

/**
 * Cohesive internal coordinator for progressive workout list loading, conflated single-workout reload,
 * in-memory extrema/edit cache updates, and deletion progress orchestration (`REQ-DAT-057.2`).
 */
@Suppress("TooManyFunctions")
internal class WorkoutRepositoryCacheSyncService(
    private val application: Context,
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
    private val summariesDao: WorkoutSummariesRepositoryDao,
    private val managers: WorkoutRepositoryManagers,
    private val state: WorkoutCacheHandles,
    private val exportStatusDataProvider: ExportStatusDataProvider,
    private val orderedExportTypes: List<ExportType>,
    private val callbacks: WorkoutCacheSyncCallbacks
) {

    fun queryWorkoutById(workoutId: Long): WorkoutData? =
        summariesDao.queryWorkoutRowById(workoutId)?.let { callbacks.mapper().fromRow(it) }

    fun getWorkoutDataDirect(workoutId: Long): WorkoutData? =
        state.allWorkouts.value.find { it.id == workoutId } ?: queryWorkoutById(workoutId)

    suspend fun loadWorkout(id: Long) {
        withContext(ioDispatcher) {
            val rawWorkout = queryWorkoutById(id) ?: return@withContext
            val workout = enrichRadarIfPresent(rawWorkout)
            state.initialWorkoutLoaded.postValue(workout)
            addOrUpdateWorkout(workout)
        }
    }

    suspend fun loadAllWorkouts() {
        if (!state.isListLoading.compareAndSet(false, true)) {
            if (DEBUG) Log.d(TAG, "loadAllWorkouts: already in progress, skipping redundant call.")
            return
        }
        Log.i(TAG, "loadAllWorkouts: starting optimized progressive streaming load.")
        state.deletedDuringLoadIds.clear()
        try {
            withContext(ioDispatcher) {
                val allLoadedWorkouts = mutableListOf<WorkoutData>()
                var processedCount = 0
                val hasRows = summariesDao.forEachWorkoutRowBatchDesc(PROGRESSIVE_LOAD_BATCH_SIZE) { rows, totalCount ->
                    processedCount += mapAndAppendRowBatch(rows, allLoadedWorkouts)
                    val shouldEmit = processedCount <= INITIAL_STREAM_EMIT_COUNT ||
                        processedCount % PROGRESSIVE_LOAD_BATCH_SIZE == 0 ||
                        processedCount == totalCount
                    if (shouldEmit) {
                        Log.d(TAG, "Streaming batch to UI: $processedCount items.")
                        emitMergedWorkouts(allLoadedWorkouts)
                    }
                }
                if (!hasRows) return@withContext
                emitMergedWorkouts(allLoadedWorkouts)
                Log.i(TAG, "Load complete. Total workouts: ${allLoadedWorkouts.size}")
            }
        } finally {
            state.deletedDuringLoadIds.clear()
            state.isListLoading.set(false)
        }
    }

    @Suppress("TooGenericExceptionCaught")
    private fun mapAndAppendRowBatch(
        rows: List<WorkoutSummaryRowDto>,
        destination: MutableList<WorkoutData>
    ): Int {
        val mapper = callbacks.mapper()
        val snapshots = rows.map { mapper.readRowSnapshot(it) }
        val chunkNames = snapshots.mapNotNull { it.fileBaseName }
        val batchMetadata = callbacks.batchMetadataLoader().loadForSnapshots(snapshots)
        val exportRowsByFile = loadExportStatusBatchSafely(chunkNames)
        var appended = 0
        for (snapshot in snapshots) {
            try {
                val workoutData = mapper.fromSnapshot(snapshot, batchMetadata)
                val exportStatuses = buildExportStatusesForWorkout(workoutData.fileBaseName, exportRowsByFile)
                destination.add(workoutData.copy(exportStatuses = exportStatuses))
                appended++
            } catch (e: Exception) {
                e.rethrowIfCancellation()
                Log.e(TAG, "loadAllWorkouts: error mapping snapshot for workout ${snapshot.workoutId}, skipping", e)
            }
        }
        return appended
    }

    @Suppress("TooGenericExceptionCaught")
    private fun loadExportStatusBatchSafely(chunkNames: List<String>): Map<String, List<ExportStatusEntry>> {
        if (chunkNames.isEmpty()) return emptyMap()
        return try {
            ExportStatusRepository.getInstance(application).getExportStatusEntriesForWorkouts(chunkNames)
        } catch (e: Exception) {
            e.rethrowIfCancellation()
            runCatching { Log.w(TAG, "loadAllWorkouts: error batch-loading export status rows: ${e.message}") }
            emptyMap()
        }
    }

    @Suppress("TooGenericExceptionCaught")
    private fun buildExportStatusesForWorkout(
        baseName: String?,
        exportRowsByFile: Map<String, List<ExportStatusEntry>>
    ): List<ExportStatusGroupData> {
        if (baseName == null) return emptyList()
        val preloadedRows = exportRowsByFile[baseName].orEmpty()
        val result = mutableListOf<ExportStatusGroupData>()
        for (type in orderedExportTypes) {
            try {
                val groupData = exportStatusDataProvider.createGroupDataFromEntries(type, preloadedRows)
                if (groupData.hasContent) result.add(groupData)
            } catch (e: Exception) {
                e.rethrowIfCancellation()
                Log.w(TAG, "loadAllWorkouts: error creating export status group data for type $type", e)
            }
        }
        return result
    }

    private fun emitMergedWorkouts(loadedWorkouts: List<WorkoutData>) {
        val deleted = state.deletedDuringLoadIds.toSet()
        state.allWorkouts.update { currentMemoryList ->
            val memoryMap = currentMemoryList.associateBy { it.id }
            val mergedLoaded = loadedWorkouts.filterNot { it.id in deleted }.map { loaded ->
                val existing = memoryMap[loaded.id]
                if (existing != null) mergeLoadedWithExisting(loaded, existing) else loaded
            }
            val loadedIds = mergedLoaded.mapTo(HashSet(mergedLoaded.size)) { it.id }
            val unstreamed = currentMemoryList.filter { it.id !in deleted && it.id !in loadedIds }
            if (unstreamed.isEmpty()) mergedLoaded else (unstreamed + mergedLoaded).sortedByDescending { it.startTimeS }
        }
    }

    private fun mergeLoadedWithExisting(loaded: WorkoutData, existing: WorkoutData): WorkoutData = loaded.copy(
        mapPolyline = loaded.mapPolyline.ifEmpty { existing.mapPolyline },
        encodedAltitudes = loaded.encodedAltitudes.ifEmpty { existing.encodedAltitudes },
        encodedDistances = loaded.encodedDistances.ifEmpty { existing.encodedDistances },
        extremaRows = loaded.extremaRows.ifEmpty { existing.extremaRows },
        exportStatuses = loaded.exportStatuses.ifEmpty { existing.exportStatuses }
    )

    fun updateExtremaValueInMemory(
        scope: CoroutineScope,
        workoutId: Long,
        sensorType: SensorType,
        extremaType: ExtremaType,
        value: Double,
        position: LatLng?
    ) {
        val formattedValue = formatExtremaSensorValue(sensorType, value)
        updateWorkoutInMemory(scope, workoutId) { workout ->
            val updatedScalar = applyScalarExtremaUpdate(workout, sensorType, extremaType, value)
            @Suppress("DEPRECATION")
            val fallbackLabel by lazy { application.getString(sensorType.shortNameId) }
            val updatedRows = updatedScalar.extremaRows.map { row ->
                if (row.sensorType == sensorType || (row.sensorType == null && row.sensorLabel == fallbackLabel)) {
                    when (extremaType) {
                        ExtremaType.MIN -> row.copy(minValue = formattedValue, minLatLng = position ?: row.minLatLng)
                        ExtremaType.AVG -> row.copy(avgValue = formattedValue)
                        ExtremaType.MAX -> row.copy(maxValue = formattedValue, maxLatLng = position ?: row.maxLatLng)
                        else -> row
                    }
                } else {
                    row
                }
            }
            updatedScalar.copy(extremaRows = updatedRows)
        }
    }

    private fun applyScalarExtremaUpdate(
        workout: WorkoutData,
        sensorType: SensorType,
        extremaType: ExtremaType,
        value: Double
    ): WorkoutData = when (sensorType) {
        SensorType.LINE_DISTANCE_m ->
            if (extremaType == ExtremaType.MAX) workout.copy(maxDisplacement = value) else workout
        SensorType.ALTITUDE -> when (extremaType) {
            ExtremaType.MIN -> workout.copy(minAltitude = value)
            ExtremaType.MAX -> workout.copy(maxAltitude = value)
            else -> workout
        }
        else -> workout
    }

    fun updateWorkoutInMemory(scope: CoroutineScope, workoutId: Long, block: (WorkoutData) -> WorkoutData) {
        if (state.allWorkouts.value.any { it.id == workoutId }) {
            state.allWorkouts.update { list -> list.map { if (it.id == workoutId) block(it) else it } }
            return
        }
        scope.launch(ioDispatcher) {
            val freshWorkout = queryWorkoutById(workoutId) ?: return@launch
            val updatedWorkout = block(freshWorkout)
            state.allWorkouts.update { list ->
                if (list.any { it.id == workoutId }) {
                    list.map { if (it.id == workoutId) updatedWorkout else it }
                } else {
                    (list + updatedWorkout).sortedByDescending { it.headerData.startTimeS }
                }
            }
        }
    }

    fun addOrUpdateWorkout(workout: WorkoutData) {
        state.allWorkouts.update { currentList ->
            val index = currentList.indexOfFirst { it.id == workout.id }
            if (index != -1) {
                currentList.map { existing ->
                    if (existing.id == workout.id) mergeReloadedWorkout(workout, existing) else existing
                }
            } else {
                (currentList + workout).sortedByDescending { it.headerData.startTimeS }
            }
        }
    }

    private fun mergeReloadedWorkout(workout: WorkoutData, existing: WorkoutData): WorkoutData {
        val mergedExtremaRows = workout.extremaRows.map { rowFromDb ->
            val existingRow = existing.extremaRows.find {
                if (rowFromDb.sensorType != null && it.sensorType != null) {
                    it.sensorType == rowFromDb.sensorType
                } else {
                    it.sensorLabel == rowFromDb.sensorLabel
                }
            }
            if (existingRow != null) {
                rowFromDb.copy(
                    minLatLng = rowFromDb.minLatLng ?: existingRow.minLatLng,
                    maxLatLng = rowFromDb.maxLatLng ?: existingRow.maxLatLng
                )
            } else {
                rowFromDb
            }
        }
        return workout.copy(
            mapPolyline = workout.mapPolyline.ifEmpty { existing.mapPolyline },
            encodedAltitudes = workout.encodedAltitudes.ifEmpty { existing.encodedAltitudes },
            encodedDistances = workout.encodedDistances.ifEmpty { existing.encodedDistances },
            extremaRows = mergedExtremaRows.ifEmpty { existing.extremaRows },
            exportStatuses = workout.exportStatuses.ifEmpty { existing.exportStatuses }
        )
    }

    fun updateWorkoutInList(workoutId: Long, updatedWorkout: WorkoutData) {
        if (BuildConfig.DEBUG) {
            val hasRoute = updatedWorkout.mapPolyline.isNotEmpty()
            Log.d(
                TAG,
                "updateWorkoutInList: workoutId=$workoutId (${updatedWorkout.fileBaseName}), hasPolyline=$hasRoute"
            )
        }
        state.allWorkouts.update { currentList ->
            currentList.map { if (it.id == workoutId) updatedWorkout else it }
        }
    }

    suspend fun reloadWorkoutDataInternal(workoutId: Long, notifyInitialLoaded: Boolean) {
        val initialNotify = tryAcquireReloadSlot(workoutId, notifyInitialLoaded) ?: return
        var shouldNotify = initialNotify
        var released = false
        try {
            do {
                val notifyThisPass = consumeNotifyFlag(workoutId, shouldNotify)
                shouldNotify = false
                executeSingleReloadPass(workoutId, notifyThisPass)
                val continueState = checkReloadContinuation(workoutId)
                shouldNotify = continueState.second
                if (!continueState.first) released = true
            } while (continueState.first)
        } finally {
            if (!released) {
                synchronized(state.activeReloadWorkoutIds) {
                    state.activeReloadWorkoutIds.remove(workoutId)
                    state.dirtyReloadWorkoutIds.remove(workoutId)
                    state.pendingNotifyInitialLoadedIds.remove(workoutId)
                }
            }
        }
    }

    private fun tryAcquireReloadSlot(workoutId: Long, notifyInitialLoaded: Boolean): Boolean? =
        synchronized(state.activeReloadWorkoutIds) {
            if (!state.activeReloadWorkoutIds.add(workoutId)) {
                state.dirtyReloadWorkoutIds.add(workoutId)
                if (notifyInitialLoaded) state.pendingNotifyInitialLoadedIds.add(workoutId)
                if (DEBUG) Log.d(TAG, "reloadWorkoutData: workoutId=$workoutId already reloading, marked dirty")
                null
            } else {
                notifyInitialLoaded || state.pendingNotifyInitialLoadedIds.remove(workoutId)
            }
        }

    private fun consumeNotifyFlag(workoutId: Long, currentNotify: Boolean): Boolean =
        synchronized(state.activeReloadWorkoutIds) {
            currentNotify || state.pendingNotifyInitialLoadedIds.remove(workoutId)
        }

    private fun checkReloadContinuation(workoutId: Long): Pair<Boolean, Boolean> =
        synchronized(state.activeReloadWorkoutIds) {
            when {
                state.dirtyReloadWorkoutIds.remove(workoutId) ->
                    true to state.pendingNotifyInitialLoadedIds.remove(workoutId)
                state.pendingNotifyInitialLoadedIds.remove(workoutId) -> true to true
                else -> {
                    state.activeReloadWorkoutIds.remove(workoutId)
                    false to false
                }
            }
        }

    private suspend fun executeSingleReloadPass(workoutId: Long, notifyThisPass: Boolean) {
        if (DEBUG) Log.i(TAG, "reloadWorkoutData: executing pass for workoutId=$workoutId (notify=$notifyThisPass)")
        withContext(ioDispatcher) {
            val rawWorkoutData = queryWorkoutById(workoutId) ?: return@withContext
            val freshWorkoutData = if (notifyThisPass) enrichRadarIfPresent(rawWorkoutData) else rawWorkoutData
            val existing = state.allWorkouts.value.find { it.id == workoutId }
            val isLiveSessionFinish = (existing != null && !existing.finished) && freshWorkoutData.finished
            val isNewImportOrFinish = (existing == null || !existing.finished) && freshWorkoutData.finished

            if (isNewImportOrFinish) {
                callbacks.extractClimbs(workoutId)
            }
            if (isLiveSessionFinish && freshWorkoutData.clusterId != -1L) {
                WorkoutClusterEngine.getInstance(application)
                    .onWorkoutFinished(application, freshWorkoutData.toClusterWorkoutSnapshot())
            }
            if (notifyThisPass) {
                state.initialWorkoutLoaded.postValue(freshWorkoutData)
            }
            addOrUpdateWorkout(freshWorkoutData)
            if (isNewImportOrFinish) {
                callbacks.emitMutationEvent(WorkoutMutationEvent.Finalized(workoutId))
            }
        }
    }

    private fun enrichRadarIfPresent(rawWorkout: WorkoutData): WorkoutData {
        if (rawWorkout.radarTrafficSummary == null || rawWorkout.fileBaseName.isNullOrBlank()) return rawWorkout
        val fullRadar = callbacks.getRadarTrafficSummary(rawWorkout.fileBaseName)
        return if (fullRadar != null) rawWorkout.copy(radarTrafficSummary = fullRadar) else rawWorkout
    }

    fun saveWorkoutWithRaceResult(
        scope: CoroutineScope,
        userEditedWorkout: WorkoutData?,
        raceResultToUpsert: RaceResult?,
        deleteRaceResult: Boolean
    ) {
        if (userEditedWorkout == null) return
        val workoutId = userEditedWorkout.id
        scope.launch(ioDispatcher) {
            val summariesMgr = managers.summariesManager()
            summariesMgr.updateWorkoutData(userEditedWorkout)
            if (deleteRaceResult) {
                callbacks.deleteRaceResult(workoutId)
            } else if (raceResultToUpsert != null) {
                callbacks.upsertRaceResult(raceResultToUpsert)
            }
            val deferredExport = PostProcessingExportDeferralBridge
                .deferExportIfPostProcessing(workoutId, userEditedWorkout.syncToHealthConnect)
            if (!deferredExport) {
                managers.exportManager().exportWorkout(userEditedWorkout)
            }
            learnFromEditedClusterWorkout(userEditedWorkout)

            Log.i(TAG, "update from saveWorkout")
            val oldWorkout = state.allWorkouts.value.find { it.id == workoutId }
            val newLoad = LoadResolver.resolveAfterEdit(application, summariesMgr, oldWorkout, userEditedWorkout)
            applyEditedWorkoutToMemory(workoutId, userEditedWorkout, newLoad)

            if (oldWorkout != null && oldWorkout.sportId != userEditedWorkout.sportId) {
                WorkoutClusterEngine.getInstance(application).onWorkoutSportChanged(
                    userEditedWorkout.toClusterWorkoutSnapshot(),
                    oldWorkout.toClusterWorkoutSnapshot()
                )
            }
            if (userEditedWorkout.finished) {
                callbacks.emitMutationEvent(WorkoutMutationEvent.Finalized(workoutId))
            }
            state.saveFinishedEvent.postValue(Pair(workoutId, true))
        }
    }

    private fun learnFromEditedClusterWorkout(workout: WorkoutData) {
        val start = workout.startLatLng
        val end = workout.endLatLng
        val apex = workout.maxDisplacementLatLng
        val hasSpatialAnchor = start != null && end != null && apex != null
        if (workout.clusterId <= 0L || !hasSpatialAnchor) return
        val finalName = workout.workoutName.replace(Regex(" #\\d+$"), "").trim()
        if (finalName.isNotEmpty() && finalName != workout.fileBaseName) {
            WorkoutClusterEngine.getInstance(application).learnFromWorkout(
                start,
                end,
                apex,
                workout.totalDistance,
                finalName,
                workout.sportId,
                workout.clusterId
            )
        }
    }

    private fun applyEditedWorkoutToMemory(workoutId: Long, edited: WorkoutData, newLoad: ResolvedTrainingLoad?) {
        state.allWorkouts.update { currentList ->
            currentList.map { current ->
                if (current.id == workoutId) {
                    current.copy(
                        workoutName = edited.workoutName,
                        sportId = edited.sportId,
                        sportName = edited.sportName,
                        bSportType = edited.bSportType,
                        equipmentId = edited.equipmentId,
                        equipmentName = edited.equipmentName,
                        clusterId = edited.clusterId,
                        clusterName = edited.clusterName,
                        description = edited.description,
                        goal = edited.goal,
                        method = edited.method,
                        rpe = edited.rpe,
                        feel = edited.feel,
                        trainingLoad = newLoad,
                        commute = edited.commute,
                        trainer = edited.trainer,
                        race = edited.race,
                        epic = edited.epic,
                        excludeFromPrs = edited.excludeFromPrs,
                        powerOutlierState = edited.powerOutlierState,
                        source = current.source,
                        uploadToStrava = edited.uploadToStrava,
                        syncToHealthConnect = edited.syncToHealthConnect
                    )
                } else {
                    current
                }
            }
        }
    }

    @Suppress("TooGenericExceptionCaught")
    fun deleteWorkout(scope: CoroutineScope, id: Long) {
        if (state.isListLoading.get()) state.deletedDuringLoadIds.add(id)
        scope.launch(ioDispatcher) {
            val workout = state.allWorkouts.value.find { it.id == id }
                ?: runCatchingCancellable { getWorkoutDataDirect(id) }.getOrNull()
            val workoutName = workout?.headerData?.workoutName ?: "Workout ID: $id"
            state.deletionProgress.postValue(DeletionProgress.InProgress(workoutName, id))

            var success = false
            val cascadeExecuted = AtomicBoolean(false)
            state.activeCascadeTrackers[id] = cascadeExecuted
            try {
                success = callbacks.deletionHelper().deleteWorkout(id)
                if (success && !cascadeExecuted.get()) {
                    callbacks.deletionCoordinator().reconcileExternalDelete(id, workout)
                }
            } catch (e: Exception) {
                e.rethrowIfCancellation()
                Log.e(TAG, "deleteWorkout: exception deleting workoutId=$id", e)
                success = false
            } finally {
                state.activeCascadeTrackers.remove(id, cascadeExecuted)
                state.deletionProgress.postValue(DeletionProgress.Idle)
                state.deleteFinishedEvent.postValue(Pair(id, success))
            }
        }
    }

    suspend fun deleteOldWorkouts(daysToKeep: Int) {
        withContext(ioDispatcher) {
            val notificationManager = callbacks.notificationManagerProvider()?.invoke(application)
                ?: WorkoutDeletionNotificationManager(application)
            try {
                val progressCallback = WorkoutDeletionHelper.DeletionProgressCallback { current, total, workoutId ->
                    val workoutName = state.allWorkouts.value.find { it.id == workoutId }?.headerData?.workoutName
                        ?: "Workout ID: $workoutId"
                    state.deletionProgress.postValue(DeletionProgress.Deleting(current, total, workoutName, workoutId))
                    notificationManager.showProgressNotification(current, total, workoutName)
                }
                if (callbacks.deletionHelper().deleteOldWorkouts(daysToKeep, progressCallback)) {
                    withContext(NonCancellable) {
                        state.deletionProgress.postValue(DeletionProgress.Resyncing)
                        notificationManager.showResyncNotification()
                        loadAllWorkouts()
                        WorkoutClusterRepository.getInstance(application)
                            .refreshClusters(forceShowProgress = false, forceCheckIntegrity = true)
                        WorkoutClusterEngine.getInstance(application).enrichAllClusterMetadata(application)
                    }
                }
            } finally {
                state.deletionProgress.postValue(DeletionProgress.Idle)
                notificationManager.cancelNotification()
            }
        }
    }

    companion object {
        private val TAG = WorkoutRepositoryCacheSyncService::class.java.simpleName
        private val DEBUG = TrainingApplication.getDebug(true)
        private const val PROGRESSIVE_LOAD_BATCH_SIZE = 50
        private const val INITIAL_STREAM_EMIT_COUNT = 10
    }
}

/** Lazy collaborator bundle assembled for [WorkoutRepository] to keep the facade concise (`REQ-DAT-057.2`). */
internal data class TelemetryStreamCallbacks(
    val streamSamples: (String, com.atrainingtracker.trainingtracker.ui.aftermath.SampleConsumer) -> Unit,
    val getExportHeader: (String) -> com.atrainingtracker.trainingtracker.ui.aftermath.WorkoutExportHeader?,
    val updateWorkoutInMemory: (Long, (WorkoutData) -> WorkoutData) -> Unit,
    val telemetryPoints: suspend (Long) -> List<com.atrainingtracker.trainingtracker.ui.map.PathPoint>
)

internal class WorkoutRepositoryCollaborators(
    private val repo: WorkoutRepository,
    private val application: Context,
    private val ioDispatcher: CoroutineDispatcher,
    private val summariesDao: WorkoutSummariesRepositoryDao,
    private val samplesDao: WorkoutSamplesRepositoryDao,
    private val managers: WorkoutRepositoryManagers,
    private val state: WorkoutCacheHandles,
    private val recentHrvThresholdsCache: LruCache<Long, HrvSessionThreshold>,
    private val emitMutationEvent: (WorkoutMutationEvent) -> Unit
) {
    val deletionCoordinator: WorkoutDeletionCoordinator by lazy {
        WorkoutDeletionCoordinator(
            application = application,
            summariesManagerProvider = managers.summariesManager,
            samplesManagerProvider = managers.samplesManager,
            lapsDatabaseManagerProvider = managers.lapsDatabaseManager,
            stravaUploadDbHelperProvider = managers.stravaUploadDbHelper,
            resolvePreDeleteWorkout = { cacheSync.getWorkoutDataDirect(it) },
            onEvictCaches = { id ->
                recentHrvThresholdsCache.remove(id)
                repo.ineligibleCardioPowerWorkoutIds.remove(id)
                if (state.isListLoading.get()) state.deletedDuringLoadIds.add(id)
                LiveWorkoutCardStateStore.Default.clearIfMatches(id)
            },
            onRemoveFromAllWorkouts = { ids ->
                if (ids.isNotEmpty()) state.allWorkouts.update { list -> list.filterNot { it.id in ids } }
            },
            onEmitMutationEvent = emitMutationEvent
        )
    }

    val cacheSync: WorkoutRepositoryCacheSyncService by lazy {
        WorkoutRepositoryCacheSyncService(
            application = application,
            ioDispatcher = ioDispatcher,
            summariesDao = summariesDao,
            managers = managers,
            state = state,
            exportStatusDataProvider = repo.exportStatusDataProvider,
            orderedExportTypes = repo.orderedExportTypes,
            callbacks = WorkoutCacheSyncCallbacks(
                mapper = managers.mapper,
                batchMetadataLoader = managers.batchMetadataLoader,
                deletionCoordinator = { deletionCoordinator },
                deletionHelper = { repo.resolveDeletionHelper() },
                notificationManagerProvider = { repo.notificationManagerProvider },
                getRadarTrafficSummary = repo::getRadarTrafficSummary,
                extractClimbs = repo::extractAndPersistClimbsFromWorkout,
                deleteRaceResult = repo::deleteRaceResultForWorkout,
                upsertRaceResult = repo::upsertRaceResult,
                emitMutationEvent = emitMutationEvent
            )
        )
    }

    val liveIngestion: WorkoutLiveIngestionService by lazy {
        WorkoutLiveIngestionService(
            application,
            ioDispatcher,
            summariesDao,
            samplesDao,
            managers,
            repo::getLaps,
            repo::hasRadarData,
            cacheSync::queryWorkoutById,
            repo::reloadWorkoutData
        )
    }

    val telemetryStream: WorkoutTelemetryStreamService by lazy {
        WorkoutTelemetryStreamService(
            application,
            ioDispatcher,
            samplesDao,
            managers,
            repo.allWorkouts,
            repo.ineligibleCardioPowerWorkoutIds,
            recentHrvThresholdsCache,
            TelemetryStreamCallbacks(
                repo::streamSamples,
                repo::getWorkoutExportHeader,
                repo::updateWorkoutInMemoryInternal,
                repo::getWorkoutTelemetryPoints
            )
        )
    }

    val cropTransaction: WorkoutCropTransactionService by lazy {
        WorkoutCropTransactionService(
            application,
            ioDispatcher,
            samplesDao,
            managers,
            repo.allWorkouts,
            CropServiceCallbacks(
                repo::getCropSamplePoints,
                repo::getWorkoutSummaryUpdateData,
                repo::applyHardPowerOutlierIfNotOverridden,
                repo::saveCardioPowerDynamics,
                repo::extractAndPersistClimbsFromWorkout,
                repo::reloadWorkoutData,
                emitMutationEvent
            )
        )
    }

    val lapMutation: WorkoutLapMutationService by lazy {
        WorkoutLapMutationService(
            application,
            ioDispatcher,
            managers.summariesManager,
            managers.samplesManager,
            managers.lapsDatabaseManager,
            managers.exportManager,
            repo.allWorkouts,
            repo::getCropSamplePoints,
            repo::updateWorkoutInMemoryInternal,
            repo::reloadWorkoutData
        )
    }

    val backfillAndRace: WorkoutBackfillAndRaceService by lazy {
        WorkoutBackfillAndRaceService(
            application,
            ioDispatcher,
            summariesDao,
            managers,
            state.allWorkouts,
            BackfillServiceCallbacks(
                managers.mapper,
                managers.batchMetadataLoader,
                repo.exportStatusDataProvider,
                repo.orderedExportTypes,
                repo::getWorkoutTrackPoints,
                cacheSync::queryWorkoutById,
                cacheSync::updateWorkoutInList,
                { id -> cacheSync.reloadWorkoutDataInternal(id, notifyInitialLoaded = true) },
                emitMutationEvent
            )
        )
    }
}
