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

package com.atrainingtracker.trainingtracker.climbs

import android.content.Context
import android.util.Log
import com.atrainingtracker.trainingtracker.database.ClimbsDatabaseManager
import com.atrainingtracker.trainingtracker.database.ElevationCacheDatabaseManager
import com.atrainingtracker.trainingtracker.settings.SettingsDataStore
import com.atrainingtracker.trainingtracker.ui.map.PathPoint
import com.atrainingtracker.trainingtracker.util.rethrowIfCancellation
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlin.math.abs
import kotlin.math.max

/**
 * Coordinates climb detection, DEM ground-truth validation, and deduplicated persistence into
 * `Climbs.db` outside UI/Database layers (REQ-CLM-009.2, REQ-CLM-012.1, REQ-CLM-012.2, REQ-STB-021.3).
 */
object WorkoutClimbIngestionCoordinator {
    private const val TAG = "WorkoutClimbIngestion"
    private const val MAX_PLAUSIBLE_AVG_GRADE_PCT = 25.0
    private const val MAX_PLAUSIBLE_MAX_GRADE_PCT = 45.0
    private const val STEP_JUMP_MAX_DIST_M = 50.0
    private const val STEP_JUMP_MIN_ALT_M = 25.0
    private const val MIN_GRADE_STEP_DIST_M = 10.0
    private const val DEM_TOLERANCE_E5 = 20
    private const val MIN_DEM_GAIN_M = 15.0
    private const val MIN_DEM_AVG_GRADE_PCT = 2.2
    private const val DEM_GAIN_RATIO = 1.6
    private const val DEM_GAIN_OFFSET_M = 18.0
    private const val DEM_GAIN_ABS_MARGIN_M = 35.0
    private const val PERCENT_SCALE = 100.0
    private const val INGEST_DEDUP_THRESHOLD_M = 50.0f
    private const val DEDUP_THRESHOLD_M = 100.0f

    /**
     * Detects climbs from [trackPointsProvider] for [workoutId], validates against cached DEM
     * altitudes, and batch-persists deduplicated climbs into `Climbs.db`.
     */
    @Suppress("TooGenericExceptionCaught")
    suspend fun extractAndPersistClimbs(
        context: Context,
        workoutId: Long,
        refreshLiveClimbs: Boolean = true,
        rethrowErrors: Boolean = false,
        trackPointsProvider: suspend (Long) -> List<PathPoint>
    ): List<Long> = withContext(Dispatchers.IO) {
        try {
            val points = trackPointsProvider(workoutId)
            if (points.size < 2) return@withContext emptyList()
            val detected = ClimbDetector.detectClimbs(points, routeId = null, context = context)
            if (detected.isEmpty()) return@withContext emptyList()
            val validatedClimbs = validateClimbsAgainstDem(context, detected)
            if (validatedClimbs.isNotEmpty()) {
                val ids = ClimbsDatabaseManager.getInstance(context)
                    .insertClimbsWithDeduplicationBatch(validatedClimbs, thresholdMeters = INGEST_DEDUP_THRESHOLD_M)
                if (refreshLiveClimbs) refreshLiveClimbsSafely(context)
                return@withContext ids
            }
        } catch (e: Exception) {
            e.rethrowIfCancellation()
            Log.w(TAG, "Failed to extract and persist climbs for workout $workoutId", e)
            if (rethrowErrors) throw e
        }
        emptyList()
    }

    @Suppress("TooGenericExceptionCaught")
    private suspend fun refreshLiveClimbsSafely(context: Context) {
        try {
            LiveClimbsRepository.getInstance(context).refreshClimbs()
        } catch (e: Exception) {
            e.rethrowIfCancellation()
            Log.w(TAG, "Failed to refresh LiveClimbsRepository after workout climb extraction", e)
        }
    }

    private fun validateClimbsAgainstDem(context: Context, detected: List<Climb>): List<Climb> {
        val elevationCache = ElevationCacheDatabaseManager.getInstance(context)
        val validatedClimbs = ArrayList<Climb>(detected.size)
        for (climb in detected) {
            val startDem = elevationCache.getElevation(climb.startLat, climb.startLng, toleranceE5 = DEM_TOLERANCE_E5)
            val endDem = elevationCache.getElevation(climb.endLat, climb.endLng, toleranceE5 = DEM_TOLERANCE_E5)
            if (isValidDemPair(startDem, endDem)) {
                val demGain = endDem!! - startDem!!
                val demAvgGrade = computeDemAvgGrade(climb.distanceMeters, demGain)
                // REQ-CLM-009.2 / REQ-CLM-012.1: Reject drift; calibrate FIETS category & display name
                if (exceedsDemValidationThresholds(climb.elevationGainMeters, demGain, demAvgGrade)) continue
                validatedClimbs.add(
                    climb.copy(
                        name = ClimbDetector.formatClimbName(climb.distanceMeters, demAvgGrade, context),
                        elevationGainMeters = demGain,
                        avgGradePercent = demAvgGrade,
                        category = ClimbCategory.fromFietsIndex(climb.distanceMeters, demGain, endDem)
                    )
                )
            } else {
                validatedClimbs.add(climb)
            }
        }
        return validatedClimbs
    }

    /**
     * Executes an idempotent one-time cleanup pass for `Climbs.db` (`REQ-CLM-009.3`, `REQ-CLM-012.2`,
     * `REQ-STB-038.4`). Scans workout climb metadata (`routeId == null`) and evaluates per-climb
     * polylines one row at a time (`O(1)` polyline RAM), batch-deleting corrupted rows atomically.
     */
    @Suppress("TooGenericExceptionCaught")
    suspend fun cleanupCorruptedWorkoutClimbs(
        context: Context,
        prefKey: String,
        ioDispatcher: CoroutineDispatcher = Dispatchers.IO
    ): Int = withContext(ioDispatcher) {
        val settingsStore = resolveSettingsStore(context)
        if (settingsStore?.isClimbsWorkoutCleanupV2Completed() == true) return@withContext 0

        val purgedCount = try {
            val climbsDb = ClimbsDatabaseManager.getInstance(context)
            val elevationCache = ElevationCacheDatabaseManager.getInstance(context)
            val corruptedIds = findCorruptedWorkoutClimbIds(climbsDb, elevationCache)
            if (corruptedIds.isNotEmpty()) climbsDb.deleteClimbsByIds(corruptedIds) else 0
        } catch (e: Exception) {
            e.rethrowIfCancellation()
            Log.w(TAG, "Failed to clean up corrupted workout climbs", e)
            return@withContext 0
        }

        finalizeMigrationFlag(context, prefKey, purgedCount) {
            settingsStore?.setClimbsWorkoutCleanupV2Completed(true)
        }
        purgedCount
    }

    private suspend fun findCorruptedWorkoutClimbIds(
        climbsDb: ClimbsDatabaseManager,
        elevationCache: ElevationCacheDatabaseManager
    ): List<Long> {
        val corruptedIds = mutableListOf<Long>()
        for (climb in climbsDb.getWorkoutClimbsMetadata()) {
            if (climb.routeId != null) continue
            if (isMetadataOrDemCorrupted(climb, elevationCache) ||
                hasVerticalDiscontinuity(climbsDb.getClimbPathPoints(climb.id))
            ) {
                corruptedIds.add(climb.id)
            }
        }
        return corruptedIds
    }

    private fun isMetadataOrDemCorrupted(
        climb: Climb,
        elevationCache: ElevationCacheDatabaseManager
    ): Boolean = hasInvalidClimbMetrics(climb) ||
        climb.avgGradePercent > MAX_PLAUSIBLE_AVG_GRADE_PCT ||
        climb.maxGradePercent > MAX_PLAUSIBLE_MAX_GRADE_PCT ||
        failsDemCrossValidation(climb, elevationCache)

    private fun hasInvalidClimbMetrics(climb: Climb): Boolean =
        !climb.avgGradePercent.isFinite() ||
            !climb.maxGradePercent.isFinite() ||
            !climb.distanceMeters.isFinite() ||
            climb.distanceMeters <= 0.0 ||
            !climb.elevationGainMeters.isFinite()

    private fun hasVerticalDiscontinuity(points: List<PathPoint>): Boolean =
        (0 until points.size - 1).any { k ->
            val a1 = points[k].altitude
            val a2 = points[k + 1].altitude
            val stepDist = points[k + 1].distance - points[k].distance
            val stepAlt = if (isValidDemPair(a1, a2)) abs(a2!! - a1!!) else 0.0
            val sharpJump = stepDist.isFinite() && stepDist <= STEP_JUMP_MAX_DIST_M && stepAlt > STEP_JUMP_MIN_ALT_M
            val extremeSlope = stepDist.isFinite() && stepDist >= MIN_GRADE_STEP_DIST_M &&
                (stepAlt / stepDist) * PERCENT_SCALE > MAX_PLAUSIBLE_MAX_GRADE_PCT
            sharpJump || extremeSlope
        }

    private fun failsDemCrossValidation(climb: Climb, elevationCache: ElevationCacheDatabaseManager): Boolean {
        val startDem = elevationCache.getElevation(climb.startLat, climb.startLng, toleranceE5 = DEM_TOLERANCE_E5)
        val endDem = elevationCache.getElevation(climb.endLat, climb.endLng, toleranceE5 = DEM_TOLERANCE_E5)
        if (!isValidDemPair(startDem, endDem)) return false
        val demGain = endDem!! - startDem!!
        val demAvgGrade = computeDemAvgGrade(climb.distanceMeters, demGain)
        return exceedsDemValidationThresholds(climb.elevationGainMeters, demGain, demAvgGrade)
    }

    private fun isFiniteValue(value: Double?): Boolean = value != null && value.isFinite()

    private fun isValidDemPair(first: Double?, second: Double?): Boolean =
        isFiniteValue(first) && isFiniteValue(second)

    private fun computeDemAvgGrade(distanceMeters: Double, demGain: Double): Double =
        if (distanceMeters.isFinite() && distanceMeters > 0.0 && demGain.isFinite()) {
            (demGain / distanceMeters) * PERCENT_SCALE
        } else {
            0.0
        }

    private fun exceedsDemValidationThresholds(baroGain: Double, demGain: Double, demAvgGrade: Double): Boolean {
        if (!baroGain.isFinite() || !demGain.isFinite() || !demAvgGrade.isFinite()) return true
        val maxAllowedGain = max(demGain * DEM_GAIN_RATIO + DEM_GAIN_OFFSET_M, demGain + DEM_GAIN_ABS_MARGIN_M)
        return demGain < MIN_DEM_GAIN_M || demAvgGrade < MIN_DEM_AVG_GRADE_PCT || baroGain > maxAllowedGain
    }

    /**
     * Executes an idempotent one-time deduplication pass for `Climbs.db` (`REQ-CLM-011.2`,
     * `REQ-CLM-012.2`, `REQ-STB-038.4`).
     */
    @Suppress("TooGenericExceptionCaught")
    suspend fun deduplicateHistoricalClimbs(
        context: Context,
        prefKey: String,
        ioDispatcher: CoroutineDispatcher = Dispatchers.IO
    ): Int = withContext(ioDispatcher) {
        val settingsStore = resolveSettingsStore(context)
        if (settingsStore?.isClimbsWorkoutDeduplicationV3Completed() == true) return@withContext 0

        val purgedCount = try {
            ClimbsDatabaseManager.getInstance(context).deduplicateExistingClimbs(thresholdMeters = DEDUP_THRESHOLD_M)
        } catch (e: Exception) {
            e.rethrowIfCancellation()
            Log.w(TAG, "Failed to deduplicate historical climbs", e)
            return@withContext 0
        }

        finalizeMigrationFlag(context, prefKey, purgedCount) {
            settingsStore?.setClimbsWorkoutDeduplicationV3Completed(true)
        }
        purgedCount
    }

    @Suppress("TooGenericExceptionCaught")
    private fun resolveSettingsStore(context: Context): SettingsDataStore? = try {
        SettingsDataStore.getInstance(context)
    } catch (e: Exception) {
        e.rethrowIfCancellation()
        null
    }

    @Suppress("TooGenericExceptionCaught")
    private suspend fun finalizeMigrationFlag(
        context: Context,
        prefKey: String,
        purgedCount: Int,
        markCompleted: suspend () -> Unit
    ) {
        try {
            markCompleted()
            if (purgedCount > 0) LiveClimbsRepository.getInstance(context).refreshClimbs()
        } catch (e: Exception) {
            e.rethrowIfCancellation()
            Log.w(TAG, "Failed to finalize $prefKey completion flag", e)
        }
    }
}
