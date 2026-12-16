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

package com.atrainingtracker.trainingtracker.domain.pauses

import com.atrainingtracker.trainingtracker.database.ErtsPostWorkoutRecomputer
import com.atrainingtracker.trainingtracker.routes.GeoUtils

/**
 * Lightweight projection of one `WorkoutSamples.db` row required for retroactive pause detection
 * (`REQ-WKO-042.3`).
 */
data class PauseDetectionSample(
    val wallTimestampMs: Long?,
    val timeTotalSec: Long?,
    val timeActiveSec: Long?,
    val latitude: Double?,
    val longitude: Double?,
    val distanceM: Double?
)

/**
 * Retroactively detects generic [WorkoutPauseType.UNKNOWN] pauses from a workout's sample stream
 * using [ErtsPostWorkoutRecomputer.reconstructTimingWithPauses] as the candidate generator and
 * filtering sparse/smart-recorded or continuously moving intervals (`REQ-WKO-042.3`, `REQ-WKO-045`,
 * `REQ-FIL-045.1`, `docs/coding_standards.md` §1.1).
 */
object SampleGapPauseDetector {
    private const val MILLIS_PER_SECOND = 1_000L
    private const val MILLIS_PER_SECOND_DOUBLE = 1_000.0
    private const val MIN_PAUSE_GAP_SEC = 5.0
    private const val SPARSE_CADENCE_THRESHOLD_SEC = 3.0
    private const val SPARSE_PAUSE_CADENCE_MULTIPLIER = 3.0
    private const val CONTINUOUS_MOVEMENT_SPEED_MPS = 0.8
    private const val MAX_CADENCE_SAMPLE_GAP_SEC = 15.0

    /**
     * Detects retroactive pauses across ordered [samples] for [workoutId].
     */
    fun detectPauses(
        workoutId: Long,
        samples: List<PauseDetectionSample>,
        fallbackStartMs: Long = 0L
    ): List<WorkoutPause> {
        if (samples.size < 2) return emptyList()

        val timing = ErtsPostWorkoutRecomputer.reconstructTimingWithPauses(
            parsedWallTsMs = samples.map { it.wallTimestampMs },
            timeTotalSecs = samples.map { it.timeTotalSec },
            timeActiveSecs = samples.map { it.timeActiveSec },
            fallbackStartMs = fallbackStartMs
        )
        val nominalCadenceSec = estimateNominalCadenceSec(samples, timing)

        val pauses = mutableListOf<WorkoutPause>()
        var syntheticId = 1L
        for (i in 1 until samples.size) {
            val detected = detectPauseAtGap(
                workoutId = workoutId,
                index = i,
                samples = samples,
                timing = timing,
                nominalCadenceSec = nominalCadenceSec,
                syntheticId = syntheticId
            )
            if (detected != null) {
                pauses.add(detected)
                syntheticId++
            }
        }
        return pauses
    }

    private fun detectPauseAtGap(
        workoutId: Long,
        index: Int,
        samples: List<PauseDetectionSample>,
        timing: ErtsPostWorkoutRecomputer.ReconstructedTiming,
        nominalCadenceSec: Double?,
        syntheticId: Long
    ): WorkoutPause? {
        if (!timing.pauseGapMask[index]) return null
        val prev = samples[index - 1]
        val curr = samples[index]
        val (startMs, endMs) = resolvePauseWindowMs(prev, curr, timing, index)
        val clockPauseDiff = computeClockPauseDiff(prev, curr)
        val shouldEmit = if (clockPauseDiff != null) {
            true
        } else {
            val rawDtSec = computeRawStepSec(prev, curr)
                ?: ((endMs - startMs) / MILLIS_PER_SECOND_DOUBLE).coerceAtLeast(0.0)
            val impliedSpeedMps = computeImpliedSpeedMps(prev, curr, rawDtSec)
            shouldEmitNonClockPause(rawDtSec, nominalCadenceSec, impliedSpeedMps)
        }
        val durationSec = clockPauseDiff ?: ((endMs - startMs) / MILLIS_PER_SECOND).coerceAtLeast(0L)
        return if (!shouldEmit || durationSec < 1L) {
            null
        } else {
            val (lat, lng) = resolveGapCoordinates(prev, curr)
            WorkoutPause(
                id = -syntheticId,
                workoutId = workoutId,
                pauseType = WorkoutPauseType.UNKNOWN,
                startTimeMs = startMs,
                endTimeMs = endMs,
                durationSec = durationSec,
                latitude = lat,
                longitude = lng,
                distanceM = resolveGapDistance(prev, curr),
                source = WorkoutPauseSource.RETROACTIVE_SAMPLES
            )
        }
    }

    /**
     * Estimates the workout's nominal sampling cadence (in seconds) from raw non-clock-split
     * intervals, returning `null` when fewer than 2 candidate intervals are available.
     */
    private fun estimateNominalCadenceSec(
        samples: List<PauseDetectionSample>,
        timing: ErtsPostWorkoutRecomputer.ReconstructedTiming
    ): Double? {
        val nonClockIntervals = ArrayList<Double>(samples.size - 1)
        val activeIntervals = ArrayList<Double>(samples.size - 1)
        for (i in 1 until samples.size) {
            val prev = samples[i - 1]
            val curr = samples[i]
            val stepSec = resolveNonClockStepSec(prev, curr, timing.timestampsMs[i - 1], timing.timestampsMs[i])
                ?: continue
            nonClockIntervals.add(stepSec)
            val speedMps = computeImpliedSpeedMps(prev, curr, stepSec)
            val isLongStationaryBreak =
                stepSec > MAX_CADENCE_SAMPLE_GAP_SEC &&
                    speedMps != null &&
                    speedMps < CONTINUOUS_MOVEMENT_SPEED_MPS
            if (!isLongStationaryBreak) {
                activeIntervals.add(stepSec)
            }
        }
        if (nonClockIntervals.size < 2) return null
        val source = if (activeIntervals.isNotEmpty()) activeIntervals else nonClockIntervals
        source.sort()
        return source[(source.size - 1) / 2]
    }

    private fun resolveNonClockStepSec(
        prev: PauseDetectionSample,
        curr: PauseDetectionSample,
        prevReconstructedMs: Long,
        currReconstructedMs: Long
    ): Double? = if (computeClockPauseDiff(prev, curr) != null) {
        null
    } else {
        computeRawStepSec(prev, curr)
            ?: ((currReconstructedMs - prevReconstructedMs) / MILLIS_PER_SECOND_DOUBLE)
                .takeIf { it > 0.0 }
    }

    private fun shouldEmitNonClockPause(
        rawDtSec: Double,
        nominalCadenceSec: Double?,
        impliedSpeedMps: Double?
    ): Boolean {
        val isMovingContinuously =
            impliedSpeedMps != null && impliedSpeedMps >= CONTINUOUS_MOVEMENT_SPEED_MPS
        val isWithinSparseCadence =
            nominalCadenceSec != null &&
                nominalCadenceSec >= SPARSE_CADENCE_THRESHOLD_SEC &&
                rawDtSec < maxOf(
                    MIN_PAUSE_GAP_SEC,
                    SPARSE_PAUSE_CADENCE_MULTIPLIER * nominalCadenceSec
                )
        return !isMovingContinuously && !isWithinSparseCadence
    }

    private fun resolvePauseWindowMs(
        prev: PauseDetectionSample,
        curr: PauseDetectionSample,
        timing: ErtsPostWorkoutRecomputer.ReconstructedTiming,
        index: Int
    ): Pair<Long, Long> {
        val prevWall = prev.wallTimestampMs
        val currWall = curr.wallTimestampMs
        return if (prevWall != null && currWall != null && currWall > prevWall) {
            prevWall to currWall
        } else {
            timing.timestampsMs[index - 1] to timing.timestampsMs[index]
        }
    }

    private fun computeRawStepSec(
        prev: PauseDetectionSample,
        curr: PauseDetectionSample
    ): Double? {
        val prevWall = prev.wallTimestampMs
        val currWall = curr.wallTimestampMs
        val prevTotal = prev.timeTotalSec
        val currTotal = curr.timeTotalSec
        return when {
            prevWall != null && currWall != null && currWall > prevWall ->
                (currWall - prevWall) / MILLIS_PER_SECOND_DOUBLE
            prevTotal != null && currTotal != null && currTotal > prevTotal ->
                (currTotal - prevTotal).toDouble()
            else -> null
        }
    }

    private fun computeImpliedSpeedMps(
        prev: PauseDetectionSample,
        curr: PauseDetectionSample,
        stepSec: Double
    ): Double? {
        val displacementM = if (stepSec > 0.0) resolveDisplacementMeters(prev, curr) else null
        return displacementM?.div(stepSec)
    }

    private fun resolveDisplacementMeters(
        prev: PauseDetectionSample,
        curr: PauseDetectionSample
    ): Double? {
        val prevDist = prev.distanceM?.takeIf { it.isFinite() && it >= 0.0 }
        val currDist = curr.distanceM?.takeIf { it.isFinite() && it >= 0.0 }
        val hasValidEndpoints =
            WorkoutPauseGeoSanitizer.isValidCoordinate(prev.latitude, prev.longitude) &&
                WorkoutPauseGeoSanitizer.isValidCoordinate(curr.latitude, curr.longitude)
        if (prevDist != null && currDist != null && currDist >= prevDist) {
            val deltaDist = currDist - prevDist
            if (deltaDist > 0.0 || prevDist > 0.0 || !hasValidEndpoints) {
                return deltaDist
            }
        }
        return if (hasValidEndpoints) {
            GeoUtils.haversineDistanceMeters(
                prev.latitude!!,
                prev.longitude!!,
                curr.latitude!!,
                curr.longitude!!
            )
        } else {
            null
        }
    }

    private fun computeClockPauseDiff(
        prev: PauseDetectionSample,
        curr: PauseDetectionSample
    ): Long? {
        val deltaTotal = if (prev.timeTotalSec != null && curr.timeTotalSec != null) {
            (curr.timeTotalSec - prev.timeTotalSec).takeIf { it > 0L }
        } else {
            null
        }
        val deltaActive = if (prev.timeActiveSec != null && curr.timeActiveSec != null) {
            (curr.timeActiveSec - prev.timeActiveSec).takeIf { it >= 0L }
        } else {
            null
        }
        return if (deltaTotal != null && deltaActive != null) {
            (deltaTotal - deltaActive).takeIf { it > 0L }
        } else {
            null
        }
    }

    private fun resolveGapCoordinates(
        prev: PauseDetectionSample,
        curr: PauseDetectionSample
    ): Pair<Double?, Double?> = when {
        WorkoutPauseGeoSanitizer.isValidCoordinate(prev.latitude, prev.longitude) ->
            prev.latitude to prev.longitude
        WorkoutPauseGeoSanitizer.isValidCoordinate(curr.latitude, curr.longitude) ->
            curr.latitude to curr.longitude
        else -> null to null
    }

    private fun resolveGapDistance(
        prev: PauseDetectionSample,
        curr: PauseDetectionSample
    ): Double? {
        val prevDist = prev.distanceM?.takeIf { it.isFinite() && it >= 0.0 }
        if (prevDist != null) return prevDist
        return curr.distanceM?.takeIf { it.isFinite() && it >= 0.0 }
    }
}
