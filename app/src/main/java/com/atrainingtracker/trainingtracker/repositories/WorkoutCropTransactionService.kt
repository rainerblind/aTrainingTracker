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

import android.content.ContentValues
import android.content.Context
import android.database.sqlite.SQLiteFullException
import android.os.StatFs
import android.util.Log
import com.atrainingtracker.banalservice.BSportType
import com.atrainingtracker.banalservice.sensor.SensorType
import com.atrainingtracker.trainingtracker.database.CardioPowerDynamicsRecord
import com.atrainingtracker.trainingtracker.database.ErtsPostWorkoutRecomputer
import com.atrainingtracker.trainingtracker.database.ExtremaType
import com.atrainingtracker.trainingtracker.database.LapsDatabaseManager
import com.atrainingtracker.trainingtracker.database.WorkoutSamplesDatabaseManager
import com.atrainingtracker.trainingtracker.database.WorkoutSamplesRepositoryDao
import com.atrainingtracker.trainingtracker.database.WorkoutSummariesDatabaseManager
import com.atrainingtracker.trainingtracker.database.WorkoutSummariesDatabaseManager.ExtremaUpdateRecord
import com.atrainingtracker.trainingtracker.database.WorkoutSummariesDatabaseManager.WorkoutSummaries
import com.atrainingtracker.trainingtracker.database.hrv.WorkoutRrRepository
import com.atrainingtracker.trainingtracker.domain.crop.CropCoordinator
import com.atrainingtracker.trainingtracker.domain.crop.CropWorkoutMath
import com.atrainingtracker.trainingtracker.domain.crop.VehicleDrivingTrimMath
import com.atrainingtracker.trainingtracker.exporter.ExportManager
import com.atrainingtracker.trainingtracker.ui.aftermath.LapData
import com.atrainingtracker.trainingtracker.ui.aftermath.WorkoutData
import com.atrainingtracker.trainingtracker.ui.aftermath.WorkoutMutationEvent
import com.atrainingtracker.trainingtracker.ui.aftermath.WorkoutSummaryUpdateData
import com.atrainingtracker.trainingtracker.ui.aftermath.crop.CropSamplePoint
import com.atrainingtracker.trainingtracker.ui.aftermath.crop.CropStorageException
import com.atrainingtracker.trainingtracker.util.StreamSummaryCalculator
import com.atrainingtracker.trainingtracker.util.rethrowIfCancellation
import com.atrainingtracker.trainingtracker.util.runCatchingCancellable
import com.google.android.gms.maps.model.LatLng
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.File

internal data class CropServiceCallbacks(
    val getCropSamplePoints: suspend (Long) -> List<CropSamplePoint>,
    val getSummaryUpdateData: (String) -> WorkoutSummaryUpdateData?,
    val applyHardPowerOutlier: (Long) -> Boolean,
    val saveCardioPowerDynamics: (Long, CardioPowerDynamicsRecord) -> Unit,
    val extractClimbs: suspend (Long) -> List<Long>,
    val reloadWorkout: suspend (Long) -> Unit,
    val emitMutationEvent: (WorkoutMutationEvent) -> Unit
)

/**
 * Cohesive domain collaborator owning [CropCoordinator.mutex], crash-recovery crop backup
 * reconciliation, crop sample loading, and multi-DB atomic workout cropping (`REQ-DAT-057.2`, `.3`).
 */
internal class WorkoutCropTransactionService(
    private val application: Context,
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
    private val samplesDao: WorkoutSamplesRepositoryDao,
    private val managers: WorkoutRepositoryManagers,
    private val allWorkoutsFlow: StateFlow<List<WorkoutData>>,
    private val callbacks: CropServiceCallbacks
) {

    private val summariesManager: WorkoutSummariesDatabaseManager get() = managers.summariesManager()
    private val samplesManager: WorkoutSamplesDatabaseManager get() = managers.samplesManager()
    private val lapsDatabaseManager: LapsDatabaseManager get() = managers.lapsDatabaseManager()
    private val exportManager: ExportManager get() = managers.exportManager()

    @Suppress("TooGenericExceptionCaught")
    fun reconcilePendingCropRecovery(scope: CoroutineScope): Job = scope.launch(ioDispatcher) {
        try {
            val backupFiles = application.cacheDir.listFiles { file ->
                file.name.startsWith("crop_backup_") && file.name.endsWith(".json")
            }
            backupFiles?.forEach { file -> reconcileSingleBackupFile(file) }
        } catch (e: Exception) {
            e.rethrowIfCancellation()
            Log.e(TAG, "Error in reconcilePendingCropRecovery", e)
        }
    }

    @Suppress("TooGenericExceptionCaught")
    private suspend fun reconcileSingleBackupFile(file: File) {
        Log.w(TAG, "reconcilePendingCropRecovery: Found pending/orphaned crop backup: ${file.name}")
        try {
            val json = JSONObject(file.readText())
            val workoutId = json.optLong("workoutId", -1L)
            if (workoutId != -1L) {
                Log.i(TAG, "reconcilePendingCropRecovery: Verifying integrity and reloading workoutId=$workoutId")
                callbacks.reloadWorkout(workoutId)
            }
            file.delete()
        } catch (ex: Exception) {
            ex.rethrowIfCancellation()
            Log.e(TAG, "reconcilePendingCropRecovery: Failed to recover ${file.name}. Preserving backup.", ex)
        }
    }

    suspend fun getCropSamplePoints(workoutId: Long): List<CropSamplePoint> = withContext(ioDispatcher) {
        val baseFileName = summariesManager.getBaseFileName(workoutId) ?: return@withContext emptyList()
        if (!samplesManager.existsTable(baseFileName)) return@withContext emptyList()
        samplesDao.readCropSampleRows(baseFileName).map { row ->
            val latLng = if (row.lat != null && row.lon != null &&
                WorkoutCropExtremaRecomputer.isValidRetainedCoordinate(row.lat, row.lon)
            ) {
                LatLng(row.lat, row.lon)
            } else {
                null
            }
            CropSamplePoint(
                rowId = row.rowId,
                index = row.index,
                timeStr = row.timeStr,
                timeTotalS = row.timeTotalS,
                timeActiveS = row.timeActiveS,
                distanceTotalM = row.distanceTotalM,
                latLng = latLng,
                altitude = row.altitude,
                lapNr = row.lapNr
            )
        }
    }

    @Suppress("TooGenericExceptionCaught")
    suspend fun cropWorkout(
        workoutId: Long,
        startIndex: Int,
        endIndex: Int,
        triggerExport: Boolean
    ): Result<Unit> = withContext(ioDispatcher) {
        CropCoordinator.mutex.withLock {
            val context = validateCropPreconditions(workoutId, startIndex, endIndex)
                .getOrElse { return@withContext Result.failure(it) }

            if (triggerExport) {
                exportManager.invalidateWorkoutExport(context.baseFileName)
            }
            val backupFile = writeEphemeralBackup(workoutId, context.baseFileName, startIndex, endIndex)

            try {
                executeCropCommit(workoutId, context, backupFile, triggerExport)
                Result.success(Unit)
            } catch (e: SQLiteFullException) {
                Log.e(TAG, "Disk full during crop operation for workout $workoutId", e)
                callbacks.reloadWorkout(workoutId)
                Result.failure(e)
            } catch (ce: CancellationException) {
                throw ce
            } catch (t: Throwable) {
                Log.e(TAG, "Unexpected error during crop operation for workout $workoutId", t)
                callbacks.reloadWorkout(workoutId)
                Result.failure(t)
            }
        }
    }

    private suspend fun validateCropPreconditions(
        workoutId: Long,
        startIndex: Int,
        endIndex: Int
    ): Result<ValidatedCropContext> {
        val baseFileName = summariesManager.getBaseFileName(workoutId)
        val preflightError = checkStorageAndTablePreconditions(workoutId, baseFileName)
        if (preflightError != null) return Result.failure(preflightError)
        val safeBaseName = baseFileName!!
        val samples = callbacks.getCropSamplePoints(workoutId)
        val rangeError = validateCropIndexRange(samples, startIndex, endIndex)
        return if (rangeError != null) {
            Result.failure(rangeError)
        } else {
            Result.success(
                ValidatedCropContext(
                    baseFileName = safeBaseName,
                    tableName = WorkoutSamplesDatabaseManager.getTableName(safeBaseName),
                    samples = samples,
                    startIndex = startIndex,
                    endIndex = endIndex
                )
            )
        }
    }

    private fun checkStorageAndTablePreconditions(workoutId: Long, baseFileName: String?): Throwable? {
        val dbFile = application.getDatabasePath(WorkoutSamplesDatabaseManager.WorkoutSamplesDbHelper.DB_NAME)
        val dbFileSize = if (dbFile.exists()) dbFile.length() else 0L
        val requiredBytes = maxOf(
            WorkoutRepository.MIN_FREE_STORAGE_MB * BYTES_PER_MIB,
            STORAGE_HEADROOM_MULTIPLIER * dbFileSize
        )
        val availableBytes = StatFs(application.filesDir.path).availableBytes
        return when {
            baseFileName == null -> IllegalArgumentException("Workout not found: $workoutId")
            !samplesManager.existsTable(baseFileName) ->
                IllegalStateException("Samples table does not exist for $baseFileName")
            availableBytes < requiredBytes -> {
                Log.e(TAG, "Insufficient storage for crop: available=$availableBytes, required=$requiredBytes")
                CropStorageException()
            }
            else -> null
        }
    }

    private fun validateCropIndexRange(samples: List<CropSamplePoint>, startIndex: Int, endIndex: Int): Throwable? {
        val totalRows = samples.size
        val outOfBounds = startIndex < 0 || endIndex >= totalRows || startIndex >= endIndex
        if (samples.isEmpty() || outOfBounds) {
            return IllegalArgumentException("Invalid crop indices: start=$startIndex, end=$endIndex, total=$totalRows")
        }
        val durationSec = VehicleDrivingTrimMath.effectiveDurationSeconds(samples, startIndex, endIndex).toDouble()
        return if (!CropWorkoutMath.isCropValid(startIndex, endIndex, totalRows, durationSec)) {
            IllegalArgumentException("Crop invalid: duration=$durationSec, retained=${endIndex - startIndex + 1}")
        } else {
            null
        }
    }

    @Suppress("TooGenericExceptionCaught")
    private fun writeEphemeralBackup(
        workoutId: Long,
        baseFileName: String,
        startIndex: Int,
        endIndex: Int
    ): File {
        val backupFile = File(application.cacheDir, "crop_backup_${workoutId}_${System.currentTimeMillis()}.json")
        try {
            backupFile.writeText(
                WorkoutCropExtremaRecomputer.serializeCropBackupJson(workoutId, baseFileName, startIndex, endIndex)
            )
        } catch (e: Exception) {
            e.rethrowIfCancellation()
            Log.w(TAG, "Could not write ephemeral backup file", e)
        }
        return backupFile
    }

    private suspend fun executeCropCommit(
        workoutId: Long,
        ctx: ValidatedCropContext,
        backupFile: File,
        triggerExport: Boolean
    ) {
        val startSample = ctx.samples[ctx.startIndex]
        val endSample = ctx.samples[ctx.endIndex]
        val retainedSamples = ctx.samples.subList(ctx.startIndex, ctx.endIndex + 1)
        val newTimeTotalS = (endSample.timeTotalS - startSample.timeTotalS).coerceAtLeast(0L)
        val newTimeActiveS = (endSample.timeActiveS - startSample.timeActiveS).coerceAtLeast(0L)
        val newDistanceTotalM = (endSample.distanceTotalM - startSample.distanceTotalM).coerceAtLeast(0.0)
        val newSpeedAverageMps = CropWorkoutMath.calculateAverageSpeed(newDistanceTotalM, newTimeActiveS.toInt())
        val recalculatedLaps = recalculateCroppedLaps(
            workoutId,
            retainedSamples,
            startSample.timeStr,
            newTimeTotalS,
            newDistanceTotalM,
            newSpeedAverageMps
        )
        val geoExtrema = WorkoutCropExtremaRecomputer.computeRetainedGeoExtrema(retainedSamples.map { it.latLng })
        val extremaUpdates = buildCropExtremaUpdates(retainedSamples, geoExtrema, newSpeedAverageMps)
        val retainedStats = computeRetainedStatsForCrop(workoutId, ctx, startSample, endSample, newTimeActiveS.toInt())
        extremaUpdates.addAll(retainedStats.extremaRecords)
        val summaryValues = buildCroppedSummaryValues(
            startSample,
            retainedSamples,
            geoExtrema,
            newTimeTotalS,
            newTimeActiveS,
            newDistanceTotalM,
            newSpeedAverageMps,
            recalculatedLaps.size,
            retainedStats.calories
        )

        samplesManager.pruneAndShiftSamples(
            ctx.baseFileName,
            startSample.rowId,
            endSample.rowId,
            ctx.endIndex - ctx.startIndex + 1,
            (startSample.lapNr - 1L).coerceAtLeast(0L).toInt(),
            geoExtrema.startLatLng
        )
        lapsDatabaseManager.replaceCroppedLaps(workoutId, recalculatedLaps)
        val staleSensorsToClear = WorkoutCropExtremaRecomputer.STALE_DERIVED_POWER_SENSORS +
            retainedStats.emptyColumnSensors +
            geoExtrema.clearedSensors
        summariesManager.updateCroppedWorkoutSummary(workoutId, summaryValues, extremaUpdates, staleSensorsToClear)

        applyPostCropAuxiliaryUpdates(workoutId, startSample, endSample, retainedStats, backupFile)
        refreshPostCropCachesAndExport(workoutId, geoExtrema.validLatLngs.isNotEmpty(), triggerExport)
    }

    private fun computeRetainedStatsForCrop(
        workoutId: Long,
        ctx: ValidatedCropContext,
        startSample: CropSamplePoint,
        endSample: CropSamplePoint,
        retainedActiveTimeS: Int
    ): WorkoutCropExtremaRecomputer.RetainedCropStats {
        val bSport = callbacks.getSummaryUpdateData(ctx.baseFileName)?.bSportType ?: BSportType.UNKNOWN
        return WorkoutCropExtremaRecomputer.computeRetainedStatsFromDao(
            context = application,
            samplesDao = samplesDao,
            request = WorkoutCropExtremaRecomputer.RetainedCropRequest(
                tableName = ctx.tableName,
                workoutId = workoutId,
                startRowId = startSample.rowId,
                endRowId = endSample.rowId,
                retainedActiveTimeS = retainedActiveTimeS,
                bSportType = bSport
            )
        )
    }

    private fun recalculateCroppedLaps(
        workoutId: Long,
        retainedSamples: List<CropSamplePoint>,
        newTimeStart: String?,
        newTimeTotalS: Long,
        newDistanceTotalM: Double,
        newSpeedAverageMps: Double
    ): List<LapData> {
        val existingLaps = lapsDatabaseManager.getLaps(workoutId)
        val retainedByLap = retainedSamples.groupBy { it.lapNr }
        val recalculatedLaps = mutableListOf<LapData>()
        var newLapSequence = 1L
        for (existingLap in existingLaps) {
            val lapPoints = retainedByLap[existingLap.lapNr]
            if (!lapPoints.isNullOrEmpty()) {
                val firstPt = lapPoints.first()
                val lastPt = lapPoints.last()
                val lapDurationS = (lastPt.timeTotalS - firstPt.timeTotalS).coerceAtLeast(0L).toInt()
                val lapDistanceM = (lastPt.distanceTotalM - firstPt.distanceTotalM).coerceAtLeast(0.0)
                if (lapDurationS > 0 || lapDistanceM > 0.0) {
                    recalculatedLaps.add(
                        LapData(
                            id = 0L,
                            workoutId = workoutId,
                            lapNr = newLapSequence++,
                            timeStart = firstPt.timeStr ?: existingLap.timeStart,
                            timeTotalS = lapDurationS,
                            distanceTotalM = lapDistanceM,
                            speedAverageMps = CropWorkoutMath.calculateAverageSpeed(lapDistanceM, lapDurationS),
                            name = existingLap.name,
                            description = existingLap.description
                        )
                    )
                }
            }
        }
        if (recalculatedLaps.isEmpty() && (newTimeTotalS > 0L || newDistanceTotalM > 0.0)) {
            recalculatedLaps.add(
                LapData(
                    id = 0L,
                    workoutId = workoutId,
                    lapNr = 1L,
                    timeStart = newTimeStart,
                    timeTotalS = newTimeTotalS.toInt(),
                    distanceTotalM = newDistanceTotalM,
                    speedAverageMps = newSpeedAverageMps,
                    name = existingLaps.firstOrNull()?.name,
                    description = existingLaps.firstOrNull()?.description
                )
            )
        }
        return recalculatedLaps
    }

    private fun buildCropExtremaUpdates(
        retainedSamples: List<CropSamplePoint>,
        geoExtrema: WorkoutCropExtremaRecomputer.RetainedGeoExtrema,
        newSpeedAverageMps: Double
    ): MutableList<ExtremaUpdateRecord> {
        val updates = mutableListOf<ExtremaUpdateRecord>()
        updates.addAll(geoExtrema.extremaRecords)
        val retainedAltitudes = retainedSamples.mapNotNull { it.altitude }
        if (retainedAltitudes.isNotEmpty()) {
            val minAlt = retainedAltitudes.minOrNull() ?: 0.0
            val maxAlt = retainedAltitudes.maxOrNull() ?: 0.0
            val avgAlt = retainedAltitudes.average()
            val minAltPt = retainedSamples.firstOrNull { it.altitude == minAlt }?.latLng
                ?.takeIf(WorkoutCropExtremaRecomputer::isValidRetainedCoordinate)
            val maxAltPt = retainedSamples.firstOrNull { it.altitude == maxAlt }?.latLng
                ?.takeIf(WorkoutCropExtremaRecomputer::isValidRetainedCoordinate)
            updates.add(ExtremaUpdateRecord(SensorType.ALTITUDE, ExtremaType.MIN, minAlt, minAltPt))
            updates.add(ExtremaUpdateRecord(SensorType.ALTITUDE, ExtremaType.MAX, maxAlt, maxAltPt))
            updates.add(ExtremaUpdateRecord(SensorType.ALTITUDE, ExtremaType.AVG, avgAlt, null))
        }
        updates.add(ExtremaUpdateRecord(SensorType.SPEED_mps, ExtremaType.AVG, newSpeedAverageMps, null))
        return updates
    }

    @Suppress("LongParameterList")
    private fun buildCroppedSummaryValues(
        startSample: CropSamplePoint,
        retainedSamples: List<CropSamplePoint>,
        geoExtrema: WorkoutCropExtremaRecomputer.RetainedGeoExtrema,
        newTimeTotalS: Long,
        newTimeActiveS: Long,
        newDistanceTotalM: Double,
        newSpeedAverageMps: Double,
        lapCount: Int,
        calories: Long?
    ): ContentValues {
        val retainedLatLngs = geoExtrema.validLatLngs
        val newPolyline = StreamSummaryCalculator.encodePolyline(retainedLatLngs)
        val bounds = StreamSummaryCalculator.computeBounds(retainedLatLngs)
        val downsampled = StreamSummaryCalculator.subsampleWithAltitudeInterpolation(
            altitudes = retainedSamples.map { it.altitude },
            distances = retainedSamples.map { it.distanceTotalM },
            distanceOrigin = startSample.distanceTotalM,
            stepSize = WorkoutSummaries.ENCODING_STEP_SIZE
        )
        val encodedAltitudes = StreamSummaryCalculator.encodeDoubleStream(downsampled.sampledAltitudes)
        val encodedDistances = StreamSummaryCalculator.encodeDoubleStream(downsampled.sampledDistances)
        val ascentDescent = StreamSummaryCalculator.computeAscentDescentRaw(retainedSamples.map { it.altitude })

        return ContentValues().apply {
            startSample.timeStr?.let { put(WorkoutSummaries.TIME_START, it) }
            put(WorkoutSummaries.TIME_TOTAL_s, newTimeTotalS)
            put(WorkoutSummaries.TIME_ACTIVE_s, newTimeActiveS)
            put(WorkoutSummaries.DISTANCE_TOTAL_m, newDistanceTotalM)
            put(WorkoutSummaries.SPEED_AVERAGE_mps, newSpeedAverageMps)
            put(WorkoutSummaries.ASCENDING, ascentDescent.ascending)
            put(WorkoutSummaries.DESCENDING, ascentDescent.descending)
            put(WorkoutSummaries.LAPS, lapCount)
            calories?.let { put(WorkoutSummaries.CALORIES, it) }
            put(WorkoutSummaries.MAP_POLYLINE, newPolyline ?: "")
            encodedAltitudes?.let { put(WorkoutSummaries.ALTITUDE_STREAM, it) }
            encodedDistances?.let { put(WorkoutSummaries.DISTANCE_STREAM, it) }
            if (bounds != null) {
                put(WorkoutSummaries.BOUND_MIN_LAT, bounds.minLat)
                put(WorkoutSummaries.BOUND_MIN_LNG, bounds.minLng)
                put(WorkoutSummaries.BOUND_MAX_LAT, bounds.maxLat)
                put(WorkoutSummaries.BOUND_MAX_LNG, bounds.maxLng)
            } else {
                putNull(WorkoutSummaries.BOUND_MIN_LAT)
                putNull(WorkoutSummaries.BOUND_MIN_LNG)
                putNull(WorkoutSummaries.BOUND_MAX_LAT)
                putNull(WorkoutSummaries.BOUND_MAX_LNG)
            }
        }
    }

    private suspend fun applyPostCropAuxiliaryUpdates(
        workoutId: Long,
        startSample: CropSamplePoint,
        endSample: CropSamplePoint,
        retainedStats: WorkoutCropExtremaRecomputer.RetainedCropStats,
        backupFile: File
    ) {
        if (retainedStats.isHardPowerOutlier) {
            callbacks.applyHardPowerOutlier(workoutId)
        }
        retainedStats.cardioPowerDynamics?.let { callbacks.saveCardioPowerDynamics(workoutId, it) }
        retainedStats.retainedEndTimestampMs?.let { cutoffMs ->
            runCatchingCancellable {
                WorkoutRrRepository.getInstance(application).deleteIntervalsAfterTimestamp(workoutId, cutoffMs)
            }
        }
        val retainedStartMs = ErtsPostWorkoutRecomputer.parseTimestampMs(startSample.timeStr)
        val retainedEndMs = ErtsPostWorkoutRecomputer.parseTimestampMs(endSample.timeStr)
            ?: retainedStats.retainedEndTimestampMs
        if (retainedStartMs != null && retainedEndMs != null && retainedEndMs > retainedStartMs) {
            runCatchingCancellable {
                WorkoutPauseRepository.getInstance(application).pruneOrClampPausesForCrop(
                    workoutId,
                    retainedStartMs,
                    retainedEndMs,
                    startSample.distanceTotalM
                )
            }
        }
        runCatchingCancellable { backupFile.delete() }
    }

    private suspend fun refreshPostCropCachesAndExport(
        workoutId: Long,
        hasRetainedGps: Boolean,
        triggerExport: Boolean
    ) {
        if (hasRetainedGps) {
            runCatchingCancellable { callbacks.extractClimbs(workoutId) }
        }
        callbacks.reloadWorkout(workoutId)
        val updatedAfterCrop = allWorkoutsFlow.value.find { it.id == workoutId }
        if (updatedAfterCrop == null || updatedAfterCrop.finished) {
            callbacks.emitMutationEvent(WorkoutMutationEvent.Finalized(workoutId))
        }
        if (hasRetainedGps) {
            runCatchingCancellable { WorkoutClusterRepository.getInstance(application).refreshClustersAsync() }
        }
        if (triggerExport) {
            runCatchingCancellable {
                allWorkoutsFlow.value.find { it.id == workoutId }?.let { exportManager.exportWorkout(it) }
            }.onFailure { Log.e(TAG, "Error triggering post-crop export for workout $workoutId", it) }
        }
    }

    private data class ValidatedCropContext(
        val baseFileName: String,
        val tableName: String,
        val samples: List<CropSamplePoint>,
        val startIndex: Int,
        val endIndex: Int
    )

    companion object {
        private const val TAG = "WorkoutCropTxService"
        private const val BYTES_PER_MIB = 1024L * 1024L
        private const val STORAGE_HEADROOM_MULTIPLIER = 5L
    }
}
