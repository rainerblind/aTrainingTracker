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
import com.atrainingtracker.banalservice.BSportType
import com.atrainingtracker.trainingtracker.climbs.LiveClimbsRepository
import com.atrainingtracker.trainingtracker.climbs.WorkoutClimbIngestionCoordinator
import com.atrainingtracker.trainingtracker.database.AthleteMmpBenchmark
import com.atrainingtracker.trainingtracker.database.DatabaseBackfillManager
import com.atrainingtracker.trainingtracker.database.MmpPrReferenceWindow
import com.atrainingtracker.trainingtracker.database.MmpTimeWindow
import com.atrainingtracker.trainingtracker.database.WorkoutClusterEngine
import com.atrainingtracker.trainingtracker.database.WorkoutMmpBenchmarkQueries
import com.atrainingtracker.trainingtracker.database.WorkoutSamplesDatabaseManager
import com.atrainingtracker.trainingtracker.database.WorkoutSummariesDatabaseManager
import com.atrainingtracker.trainingtracker.database.WorkoutSummariesDatabaseManager.WorkoutSummaries
import com.atrainingtracker.trainingtracker.database.WorkoutSummariesRepositoryDao
import com.atrainingtracker.trainingtracker.exporter.ExportType
import com.atrainingtracker.trainingtracker.exporter.db.StravaUploadDbHelper
import com.atrainingtracker.trainingtracker.physiology.MmpDensityGrid
import com.atrainingtracker.trainingtracker.settings.SettingsDataStore
import com.atrainingtracker.trainingtracker.ui.aftermath.RaceResult
import com.atrainingtracker.trainingtracker.ui.aftermath.WorkoutData
import com.atrainingtracker.trainingtracker.ui.aftermath.WorkoutMutationEvent
import com.atrainingtracker.trainingtracker.ui.aftermath.milestones.findSameDayOverlapCandidates
import com.atrainingtracker.trainingtracker.ui.aftermath.toClusterWorkoutSnapshot
import com.atrainingtracker.trainingtracker.ui.components.export.ExportStatusDataProvider
import com.atrainingtracker.trainingtracker.ui.components.export.ExportStatusGroupData
import com.atrainingtracker.trainingtracker.ui.map.PathPoint
import com.atrainingtracker.trainingtracker.ui.map.TrackType
import com.atrainingtracker.trainingtracker.util.rethrowIfCancellation
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.time.LocalDate
import java.time.ZoneId

internal data class BackfillServiceCallbacks(
    val mapper: () -> WorkoutDataMapper,
    val batchMetadataLoader: () -> BatchMetadataLoader,
    val exportStatusDataProvider: ExportStatusDataProvider,
    val orderedExportTypes: List<ExportType>,
    val trackPoints: suspend (Long, TrackType) -> List<PathPoint>,
    val queryWorkoutById: (Long) -> WorkoutData?,
    val updateWorkoutInList: (Long, WorkoutData) -> Unit,
    val reloadWorkoutWithInitialNotify: suspend (Long) -> Unit,
    val emitMutationEvent: (WorkoutMutationEvent) -> Unit
)

/**
 * Cohesive domain collaborator owning MMP/PR benchmark orchestration, historical climb backfill &
 * cleanup (via [SettingsDataStore], zero raw `PreferenceManager`), race result CRUD/linking,
 * cluster cache synchronization, and export status refresh (`REQ-DAT-057.2`, `.3`, `.4`).
 */
@Suppress("TooManyFunctions")
internal class WorkoutBackfillAndRaceService(
    private val application: Context,
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
    private val summariesDao: WorkoutSummariesRepositoryDao,
    private val managers: WorkoutRepositoryManagers,
    private val allWorkoutsFlow: MutableStateFlow<List<WorkoutData>>,
    private val callbacks: BackfillServiceCallbacks
) {

    private val summariesManager: WorkoutSummariesDatabaseManager get() = managers.summariesManager()
    private val samplesManager: WorkoutSamplesDatabaseManager get() = managers.samplesManager()
    private val raceResultsStore: RaceResultsStore get() = managers.raceResultsStore()

    private val _raceResultsVersion = MutableStateFlow(0L)
    val raceResultsVersion: StateFlow<Long> = _raceResultsVersion.asStateFlow()

    // --- MMP / PR Benchmarks & Outliers ---

    fun getHistoricalPowerBenchmarks(): Map<Int, Double> = summariesManager.historicalPowerBenchmarks

    fun getHistoricalPowerBenchmarks(window: MmpPrReferenceWindow): Map<Int, Double> =
        summariesDao.queryHistoricalPowerBenchmarks(window)

    suspend fun setWorkoutExcludedFromPrs(workoutId: Long, excluded: Boolean): Boolean =
        WorkoutMmpRepositoryHelper.setWorkoutExcludedFromPrs(
            summariesDao = summariesDao,
            allWorkoutsFlow = allWorkoutsFlow,
            onEmitMutation = callbacks.emitMutationEvent,
            workoutId = workoutId,
            excluded = excluded,
            ioDispatcher = ioDispatcher
        )

    suspend fun dismissSoftPowerAnomaly(workoutId: Long): Boolean =
        WorkoutMmpRepositoryHelper.dismissSoftPowerAnomaly(
            summariesDao = summariesDao,
            allWorkoutsFlow = allWorkoutsFlow,
            onEmitMutation = callbacks.emitMutationEvent,
            workoutId = workoutId,
            ioDispatcher = ioDispatcher
        )

    fun applyHardPowerOutlierIfNotOverridden(workoutId: Long): Boolean =
        WorkoutMmpRepositoryHelper.applyHardPowerOutlierIfNotOverridden(
            summariesDao = summariesDao,
            allWorkoutsFlow = allWorkoutsFlow,
            onEmitMutation = callbacks.emitMutationEvent,
            workoutId = workoutId
        )

    fun onHistoricalPowerOutliersExcluded(excludedIds: List<Long>) {
        if (excludedIds.isEmpty()) return
        WorkoutMmpRepositoryHelper.syncAutoExcludedHardOutliersInMemory(allWorkoutsFlow, excludedIds)
        notifyHistoricalPowerBenchmarksUpdated()
    }

    suspend fun getWorkoutMmpSnapshot(workoutId: Long): WorkoutMmpBenchmarkQueries.Snapshot =
        withContext(ioDispatcher) {
            val snapshot = summariesDao.loadWorkoutMmpSnapshot(samplesManager, workoutId)
            if (snapshot.healedPersistedPeaks) {
                notifyHistoricalPowerBenchmarksUpdated(workoutId)
            }
            snapshot
        }

    fun notifyHistoricalPowerBenchmarksUpdated(workoutId: Long = -1L) {
        callbacks.emitMutationEvent(WorkoutMutationEvent.Finalized(workoutId))
    }

    fun triggerHistoricalPowerPeakBackfillIfPending(scope: CoroutineScope): Job =
        WorkoutMmpRepositoryHelper.launchPowerPeakBackfillIfPending(
            scope = scope,
            context = application,
            allWorkoutsFlow = allWorkoutsFlow,
            ioDispatcher = ioDispatcher,
            onBenchmarksUpdated = ::notifyHistoricalPowerBenchmarksUpdated
        )

    fun getAthleteMmpBenchmarks(window: MmpTimeWindow, nowMs: Long): List<AthleteMmpBenchmark> =
        summariesDao.queryAthleteMmpBenchmarks(window, nowMs)

    fun getAthleteMmpDensityGrid(window: MmpTimeWindow, nowMs: Long): MmpDensityGrid =
        summariesDao.queryAthleteMmpDensityGrid(window, nowMs)

    // --- Historical Climb Backfill, Cleanup & Deduplication (SettingsDataStore) ---

    @Suppress("TooGenericExceptionCaught")
    fun triggerHistoricalClimbBackfillIfPending(scope: CoroutineScope): Job = scope.launch(ioDispatcher) {
        try {
            val settingsStore = SettingsDataStore.getInstance(application)
            if (!settingsStore.isClimbsWorkoutBackfillV1Completed() ||
                DatabaseBackfillManager.hasPendingClimbsBackfillAfterRestore(application)
            ) {
                backfillHistoricalClimbs()
            }
            if (!settingsStore.isClimbsWorkoutCleanupV2Completed()) {
                cleanupCorruptedWorkoutClimbs()
            }
            if (!settingsStore.isClimbsWorkoutDeduplicationV3Completed()) {
                deduplicateHistoricalClimbs()
            }
        } catch (e: Exception) {
            e.rethrowIfCancellation()
            runCatching { Log.w(TAG, "Error checking/triggering historical climb backfill/cleanup", e) }
        }
    }

    @Suppress("TooGenericExceptionCaught")
    suspend fun backfillHistoricalClimbs(): Int = withContext(ioDispatcher) {
        val settingsStore = resolveSettingsStore()
        val forceAfterRestore = DatabaseBackfillManager.hasPendingClimbsBackfillAfterRestore(application)
        if (!forceAfterRestore && settingsStore?.isClimbsWorkoutBackfillV1Completed() == true) {
            return@withContext 0
        }

        val (candidateIds, queryFailed) = resolveClimbBackfillCandidates()
        var hadFailure = queryFailed
        var totalClimbsPersisted = 0
        for (workoutId in candidateIds) {
            try {
                val persistedIds = WorkoutClimbIngestionCoordinator.extractAndPersistClimbs(
                    context = application,
                    workoutId = workoutId,
                    refreshLiveClimbs = false,
                    rethrowErrors = true
                ) { id -> callbacks.trackPoints(id, TrackType.BEST) }
                totalClimbsPersisted += persistedIds.size
            } catch (e: Exception) {
                e.rethrowIfCancellation()
                hadFailure = true
                Log.w(TAG, "Error extracting climbs for historical workout $workoutId", e)
            }
        }

        finalizeClimbBackfill(settingsStore, hadFailure, totalClimbsPersisted)
        totalClimbsPersisted
    }

    @Suppress("TooGenericExceptionCaught")
    private fun resolveClimbBackfillCandidates(): Pair<List<Long>, Boolean> {
        val candidateIds = mutableListOf<Long>()
        var hadFailure = false
        try {
            candidateIds.addAll(summariesDao.queryClimbBackfillCandidateIds())
        } catch (e: Exception) {
            e.rethrowIfCancellation()
            hadFailure = true
            Log.w(TAG, "Failed to query historical workout candidates for climb backfill", e)
        }
        if (candidateIds.isEmpty() && allWorkoutsFlow.value.isNotEmpty()) {
            allWorkoutsFlow.value.filter { w ->
                w.finished &&
                    !w.trainer &&
                    w.bSportType in CLIMB_ELIGIBLE_SPORTS &&
                    w.mapPolyline.isNotEmpty()
            }.mapTo(candidateIds) { it.id }
        }
        return candidateIds to hadFailure
    }

    @Suppress("TooGenericExceptionCaught")
    private suspend fun finalizeClimbBackfill(
        settingsStore: SettingsDataStore?,
        hadFailure: Boolean,
        totalClimbsPersisted: Int
    ) {
        try {
            if (!hadFailure) {
                settingsStore?.setClimbsWorkoutBackfillV1Completed(true)
                DatabaseBackfillManager.clearClimbsBackfillAfterRestoreMarker(application)
            }
            if (totalClimbsPersisted > 0) {
                LiveClimbsRepository.getInstance(application).refreshClimbs()
            }
        } catch (e: Exception) {
            e.rethrowIfCancellation()
            Log.w(TAG, "Failed to finalize climbs_workout_backfill_v1 flag", e)
        }
    }

    suspend fun cleanupCorruptedWorkoutClimbs(): Int =
        WorkoutClimbIngestionCoordinator.cleanupCorruptedWorkoutClimbs(
            context = application,
            prefKey = WorkoutRepository.PREF_CLIMBS_WORKOUT_CLEANUP_V2,
            ioDispatcher = ioDispatcher
        )

    suspend fun deduplicateHistoricalClimbs(): Int =
        WorkoutClimbIngestionCoordinator.deduplicateHistoricalClimbs(
            context = application,
            prefKey = WorkoutRepository.PREF_CLIMBS_WORKOUT_DEDUPLICATION_V3,
            ioDispatcher = ioDispatcher
        )

    suspend fun extractAndPersistClimbsFromWorkout(workoutId: Long): List<Long> =
        WorkoutClimbIngestionCoordinator.extractAndPersistClimbs(
            context = application,
            workoutId = workoutId,
            refreshLiveClimbs = true
        ) { id -> callbacks.trackPoints(id, TrackType.BEST) }

    suspend fun extractAndPersistClimbsWithoutRefresh(workoutId: Long): List<Long> =
        WorkoutClimbIngestionCoordinator.extractAndPersistClimbs(
            context = application,
            workoutId = workoutId,
            refreshLiveClimbs = false
        ) { id -> callbacks.trackPoints(id, TrackType.BEST) }

    @Suppress("TooGenericExceptionCaught")
    private fun resolveSettingsStore(): SettingsDataStore? = try {
        SettingsDataStore.getInstance(application)
    } catch (e: Exception) {
        e.rethrowIfCancellation()
        null
    }

    // --- Race Results CRUD & Linking ---

    fun getRaceResultForWorkout(workoutId: Long): RaceResult? =
        raceResultsStore.getRaceResultForWorkout(workoutId)

    suspend fun loadRaceResultForWorkout(workoutId: Long): RaceResult? = withContext(ioDispatcher) {
        raceResultsStore.getRaceResultForWorkout(workoutId)
    }

    fun upsertRaceResult(raceResult: RaceResult): Long =
        raceResultsStore.upsertRaceResult(raceResult).also { id ->
            if (id > 0L) _raceResultsVersion.update { it + 1L }
        }

    fun deleteRaceResultForWorkout(workoutId: Long): Boolean =
        raceResultsStore.deleteRaceResultForWorkout(workoutId).also { deleted ->
            if (deleted) _raceResultsVersion.update { it + 1L }
        }

    fun deleteRaceResultById(raceResultId: Long): Boolean =
        raceResultsStore.deleteRaceResultById(raceResultId).also { deleted ->
            if (deleted) _raceResultsVersion.update { it + 1L }
        }

    fun getAllRaceResults(): List<RaceResult> = raceResultsStore.getAllRaceResults()

    suspend fun findSameDayRaceCandidates(
        date: LocalDate,
        preferredSport: BSportType,
        zoneId: ZoneId
    ): List<WorkoutData> = withContext(ioDispatcher) {
        val workouts = queryFinishedWorkoutsOnLocalDate(date, zoneId)
        val existingResults = raceResultsStore.getAllRaceResults()
        findSameDayOverlapCandidates(
            targetDate = date,
            preferredSport = preferredSport,
            allWorkouts = workouts,
            existingRaceResults = existingResults,
            zoneId = zoneId
        )
    }

    @Suppress("TooGenericExceptionCaught")
    private fun queryFinishedWorkoutsOnLocalDate(date: LocalDate, zoneId: ZoneId): List<WorkoutData> {
        val dayStartUtcSec = date.atStartOfDay(zoneId).toInstant().epochSecond
        val dayEndUtcSec = date.plusDays(1).atStartOfDay(zoneId).toInstant().epochSecond
        val rows = summariesDao.queryFinishedWorkoutRowsInEpochRange(dayStartUtcSec, dayEndUtcSec)
        if (rows.isEmpty()) return emptyList()

        val mapper = callbacks.mapper()
        val snapshots = rows.map { mapper.readRowSnapshot(it) }
        val batchMetadata = callbacks.batchMetadataLoader().loadForSnapshots(snapshots)
        return snapshots.mapNotNull { snapshot ->
            try {
                mapper.fromSnapshot(snapshot, batchMetadata)
            } catch (e: Exception) {
                e.rethrowIfCancellation()
                Log.w(TAG, "queryFinishedWorkoutsOnLocalDate: error mapping ${snapshot.workoutId}", e)
                null
            }
        }
    }

    suspend fun linkRaceResultToWorkout(workout: WorkoutData, raceResult: RaceResult): Long =
        withContext(ioDispatcher) {
            summariesManager.updateWorkoutData(workout)
            val persistedId = upsertRaceResult(raceResult)
            allWorkoutsFlow.update { currentList ->
                var found = false
                val updated = currentList.map { current ->
                    if (current.id == workout.id) {
                        found = true
                        current.copy(
                            workoutName = workout.workoutName,
                            description = workout.description,
                            race = workout.race
                        )
                    } else {
                        current
                    }
                }
                if (found) updated else (updated + workout).sortedByDescending { it.startTimeS }
            }
            if (workout.finished) {
                callbacks.emitMutationEvent(WorkoutMutationEvent.Finalized(workout.id))
            }
            persistedId
        }

    // --- Cluster Cache Sync & Mutations ---

    fun onClusterRenamed(clusterId: Long, newName: String) {
        if (clusterId == -1L) return
        allWorkoutsFlow.update { currentList ->
            var changed = false
            val updatedList = currentList.map { workout ->
                if (workout.clusterId == clusterId && workout.clusterName != newName) {
                    changed = true
                    workout.copy(clusterName = newName)
                } else {
                    workout
                }
            }
            if (changed) updatedList else currentList
        }
    }

    fun onClusterDeleted(clusterId: Long) {
        if (clusterId == -1L) return
        allWorkoutsFlow.update { currentList ->
            var changed = false
            val updatedList = currentList.map { workout ->
                if (workout.clusterId == clusterId) {
                    changed = true
                    workout.copy(clusterId = -1L, clusterName = null)
                } else {
                    workout
                }
            }
            if (changed) updatedList else currentList
        }
    }

    fun onClusterMerged(sourceId: Long, targetId: Long, targetName: String) {
        if (targetId == -1L) return
        allWorkoutsFlow.update { currentList ->
            var changed = false
            val updatedList = currentList.map { workout ->
                if (workout.clusterId == sourceId ||
                    (workout.clusterId == targetId && workout.clusterName != targetName)
                ) {
                    changed = true
                    workout.copy(clusterId = targetId, clusterName = targetName)
                } else {
                    workout
                }
            }
            if (changed) updatedList else currentList
        }
    }

    fun assignClusterToWorkout(scope: CoroutineScope, workoutId: Long, clusterId: Long, customWorkoutName: String?) {
        scope.launch(ioDispatcher) {
            WorkoutClusterEngine.getInstance(application).assignClusterToWorkout(
                application,
                workoutId,
                clusterId,
                forceIdentity = true,
                customWorkoutName = customWorkoutName
            )
            WorkoutClusterRepository.getInstance(application).refreshClusters()
            callbacks.reloadWorkoutWithInitialNotify(workoutId)
        }
    }

    fun unassignClusterFromWorkout(scope: CoroutineScope, workoutId: Long): Job = scope.launch(ioDispatcher) {
        WorkoutClusterEngine.getInstance(application).unassignClusterFromWorkout(application, workoutId)
        WorkoutClusterRepository.getInstance(application).refreshClusters()
        callbacks.reloadWorkoutWithInitialNotify(workoutId)
    }

    fun createNewClusterFromWorkout(
        scope: CoroutineScope,
        workout: WorkoutData,
        customName: String?,
        hasCounter: Boolean,
        customWorkoutName: String?
    ) {
        scope.launch(ioDispatcher) {
            WorkoutClusterEngine.getInstance(application).createNewClusterFromWorkout(
                application,
                workout.toClusterWorkoutSnapshot(),
                customName,
                hasCounter,
                customWorkoutName
            )
            WorkoutClusterRepository.getInstance(application).refreshClusters()
            callbacks.reloadWorkoutWithInitialNotify(workout.id)
        }
    }

    fun createNewClusterFromWorkout(
        scope: CoroutineScope,
        workoutId: Long,
        customName: String?,
        hasCounter: Boolean,
        customWorkoutName: String?
    ) {
        scope.launch(ioDispatcher) {
            WorkoutClusterEngine.getInstance(application)
                .createNewClusterFromWorkout(application, workoutId, customName, hasCounter, customWorkoutName)
            WorkoutClusterRepository.getInstance(application).refreshClusters()
            callbacks.reloadWorkoutWithInitialNotify(workoutId)
        }
    }

    // --- Export Status Refresh ---

    fun reloadExportStatusesFor(scope: CoroutineScope, fileName: String) {
        scope.launch(ioDispatcher) {
            val exportStatuses = mutableListOf<ExportStatusGroupData>()
            for (type in callbacks.orderedExportTypes) {
                val groupData = callbacks.exportStatusDataProvider.createGroupData(fileName, type)
                if (groupData.hasContent) {
                    exportStatuses.add(groupData)
                }
            }
            val stravaActivityData = managers.stravaUploadDbHelper().getStravaActivityData(fileName)
            val current = allWorkoutsFlow.value.find { it.fileBaseName == fileName } ?: return@launch
            val freshWorkout = callbacks.queryWorkoutById(current.id)
            Log.i(TAG, "update from reloadExportStatusesFor")
            if (freshWorkout != null) {
                callbacks.updateWorkoutInList(
                    current.id,
                    freshWorkout.copy(exportStatuses = exportStatuses, stravaActivityData = stravaActivityData)
                )
            } else {
                val freshName = summariesManager.getString(current.id, WorkoutSummaries.WORKOUT_NAME)
                val updatedName = if (!freshName.isNullOrBlank()) freshName else current.workoutName
                callbacks.updateWorkoutInList(
                    current.id,
                    current.copy(
                        workoutName = updatedName,
                        exportStatuses = exportStatuses,
                        stravaActivityData = stravaActivityData
                    )
                )
            }
        }
    }

    companion object {
        private const val TAG = "WorkoutBackfillRaceSvc"
        private val CLIMB_ELIGIBLE_SPORTS = setOf(BSportType.BIKE, BSportType.RUN, BSportType.UNKNOWN)
    }
}
