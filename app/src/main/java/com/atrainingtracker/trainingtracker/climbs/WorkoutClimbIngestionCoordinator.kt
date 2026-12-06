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
import com.atrainingtracker.trainingtracker.ui.map.PathPoint
import com.atrainingtracker.trainingtracker.util.rethrowIfCancellation
import com.atrainingtracker.trainingtracker.util.runCatchingCancellable
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlin.math.abs
import kotlin.math.max

/**
 * Coordinates climb detection, DEM ground-truth validation, and deduplicated persistence into
 * `Climbs.db` outside UI/Database layers (REQ-CLM-009.2, REQ-STB-021.3).
 *
 * Supports deferred [LiveClimbsRepository.refreshClimbs] notifications during bulk imports and
 * historical backfills so multi-workout batches pay at most one global reload pass.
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
    private const val DEDUP_THRESHOLD_M = 100.0f

    /**
     * Detects climbs from the track supplied by [trackPointsProvider] for [workoutId], validates
     * against cached DEM altitudes, and batch-persists deduplicated climbs into `Climbs.db`.
     *
     * When [refreshLiveClimbs] is false, skips per-workout [LiveClimbsRepository.refreshClimbs] so
     * bulk callers can reconcile once after the batch completes.
     */
    suspend fun extractAndPersistClimbs(
        context: Context,
        workoutId: Long,
        refreshLiveClimbs: Boolean = true,
        trackPointsProvider: suspend (Long) -> List<PathPoint>
    ): List<Long> = withContext(Dispatchers.IO) {
        try {
            val points = trackPointsProvider(workoutId)
            if (points.size >= 2) {
                val detected = ClimbDetector.detectClimbs(points, routeId = null, context = context)
                if (detected.isNotEmpty()) {
                    val elevationCache = ElevationCacheDatabaseManager.getInstance(context)
                    val validatedClimbs = ArrayList<Climb>(detected.size)

                    for (climb in detected) {
                        val startDem = elevationCache.getElevation(climb.startLat, climb.startLng, toleranceE5 = 20)
                        val endDem = elevationCache.getElevation(climb.endLat, climb.endLng, toleranceE5 = 20)

                        if (startDem != null && endDem != null) {
                            val demGain = endDem - startDem
                            val demAvgGrade = if (climb.distanceMeters > 0) (demGain / climb.distanceMeters) * 100.0 else 0.0

                            // REQ-CLM-009.2: Reject if DEM gain < 15m, DEM grade < 2.2%, or barometric drift exceeds threshold
                            if (demGain < 15.0 || demAvgGrade < 2.2 || climb.elevationGainMeters > max(demGain * 1.6 + 18.0, demGain + 35.0)) {
                                continue
                            }

                            // Calibrate gain and grade against DEM ground truth
                            validatedClimbs.add(
                                climb.copy(
                                    elevationGainMeters = demGain,
                                    avgGradePercent = demAvgGrade,
                                    category = ClimbCategory.fromScore(climb.distanceMeters * demAvgGrade)
                                )
                            )
                        } else {
                            // DEM cache miss: retain detected climb as-is (governed by ClimbDetector's spike guards)
                            validatedClimbs.add(climb)
                        }
                    }

                    if (validatedClimbs.isNotEmpty()) {
                        val ids = ClimbsDatabaseManager.getInstance(context)
                            .insertClimbsWithDeduplicationBatch(validatedClimbs, thresholdMeters = 50.0f)
                        if (refreshLiveClimbs) {
                            try {
                                LiveClimbsRepository.getInstance(context).refreshClimbs()
                            } catch (e: Exception) {
                                e.rethrowIfCancellation()
                                Log.w(TAG, "Failed to refresh LiveClimbsRepository after workout climb extraction", e)
                            }
                        }
                        return@withContext ids
                    }
                }
            }
        } catch (e: Exception) {
            e.rethrowIfCancellation()
            Log.w(TAG, "Failed to extract and persist climbs for workout $workoutId", e)
        }
        emptyList()
    }

    /**
     * Executes an idempotent one-time cleanup pass for `Climbs.db` (`REQ-CLM-009.3`, `REQ-STB-038.4`).
     * Purges corrupted workout-extracted climbs (`routeId == null`) violating physical plausibility
     * or DEM ground-truth gain, marks [prefKey], and refreshes [LiveClimbsRepository].
     */
    suspend fun cleanupCorruptedWorkoutClimbs(
        context: Context,
        prefKey: String,
        ioDispatcher: CoroutineDispatcher = Dispatchers.IO
    ): Int = withContext(ioDispatcher) {
        val prefs = runCatchingCancellable {
            androidx.preference.PreferenceManager.getDefaultSharedPreferences(context)
        }.getOrNull()
        if (prefs?.getBoolean(prefKey, false) == true) return@withContext 0

        val climbsDb = ClimbsDatabaseManager.getInstance(context)
        val elevationCache = ElevationCacheDatabaseManager.getInstance(context)
        var purgedCount = 0

        for (climb in climbsDb.getAllClimbs()) {
            if (climb.routeId == null && isCorruptedWorkoutClimb(climb, elevationCache)) {
                climbsDb.deleteClimb(climb.id)
                purgedCount++
            }
        }

        try {
            prefs?.edit()?.putBoolean(prefKey, true)?.apply()
            if (purgedCount > 0) LiveClimbsRepository.getInstance(context).refreshClimbs()
        } catch (e: Exception) {
            e.rethrowIfCancellation()
            Log.w(TAG, "Failed to finalize $prefKey preference", e)
        }
        purgedCount
    }

    private fun isCorruptedWorkoutClimb(climb: Climb, elevationCache: ElevationCacheDatabaseManager): Boolean =
        climb.avgGradePercent > MAX_PLAUSIBLE_AVG_GRADE_PCT ||
            climb.maxGradePercent > MAX_PLAUSIBLE_MAX_GRADE_PCT ||
            hasVerticalDiscontinuity(climb) ||
            failsDemCrossValidation(climb, elevationCache)

    private fun hasVerticalDiscontinuity(climb: Climb): Boolean =
        (0 until climb.pathPoints.size - 1).any { k ->
            val a1 = climb.pathPoints[k].altitude
            val a2 = climb.pathPoints[k + 1].altitude
            val stepDist = climb.pathPoints[k + 1].distance - climb.pathPoints[k].distance
            val stepAlt = if (a1 != null && a2 != null) abs(a2 - a1) else 0.0
            val sharpJump = stepDist <= STEP_JUMP_MAX_DIST_M && stepAlt > STEP_JUMP_MIN_ALT_M
            val extremeSlope = stepDist >= MIN_GRADE_STEP_DIST_M &&
                (stepAlt / stepDist) * PERCENT_SCALE > MAX_PLAUSIBLE_MAX_GRADE_PCT
            sharpJump || extremeSlope
        }

    private fun failsDemCrossValidation(climb: Climb, elevationCache: ElevationCacheDatabaseManager): Boolean {
        val startDem = elevationCache.getElevation(climb.startLat, climb.startLng, toleranceE5 = DEM_TOLERANCE_E5)
        val endDem = elevationCache.getElevation(climb.endLat, climb.endLng, toleranceE5 = DEM_TOLERANCE_E5)
        if (startDem == null || endDem == null) return false
        val demGain = endDem - startDem
        val demAvgGrade = if (climb.distanceMeters > 0) (demGain / climb.distanceMeters) * PERCENT_SCALE else 0.0
        val maxAllowedGain = max(demGain * DEM_GAIN_RATIO + DEM_GAIN_OFFSET_M, demGain + DEM_GAIN_ABS_MARGIN_M)
        return demGain < MIN_DEM_GAIN_M ||
            demAvgGrade < MIN_DEM_AVG_GRADE_PCT ||
            climb.elevationGainMeters > maxAllowedGain
    }

    /**
     * Executes an idempotent one-time deduplication pass for `Climbs.db` (`REQ-CLM-011.2`, `REQ-STB-038.4`).
     * Purges overlapping duplicate climb records, marks [prefKey], and refreshes [LiveClimbsRepository].
     */
    suspend fun deduplicateHistoricalClimbs(
        context: Context,
        prefKey: String,
        ioDispatcher: CoroutineDispatcher = Dispatchers.IO
    ): Int = withContext(ioDispatcher) {
        val prefs = runCatchingCancellable {
            androidx.preference.PreferenceManager.getDefaultSharedPreferences(context)
        }.getOrNull()
        if (prefs?.getBoolean(prefKey, false) == true) return@withContext 0

        val purgedCount = ClimbsDatabaseManager.getInstance(context)
            .deduplicateExistingClimbs(thresholdMeters = DEDUP_THRESHOLD_M)
        try {
            prefs?.edit()?.putBoolean(prefKey, true)?.apply()
            if (purgedCount > 0) LiveClimbsRepository.getInstance(context).refreshClimbs()
        } catch (e: Exception) {
            e.rethrowIfCancellation()
            Log.w(TAG, "Failed to finalize $prefKey preference", e)
        }
        purgedCount
    }
}
