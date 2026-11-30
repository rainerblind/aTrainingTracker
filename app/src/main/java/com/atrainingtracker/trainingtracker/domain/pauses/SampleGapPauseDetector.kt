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
 * by delegating directly to [ErtsPostWorkoutRecomputer.reconstructTimingWithPauses] so historical
 * and imported FIT/GPX/TCX workouts share the exact canonical pause-gap thresholds with zero
 * duplicated math (`REQ-WKO-042.3`, `REQ-FIL-045.1`, `docs/coding_standards.md` §1.1).
 */
object SampleGapPauseDetector {
    private const val MILLIS_PER_SECOND = 1_000L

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

        val pauses = mutableListOf<WorkoutPause>()
        var syntheticId = 1L
        for (i in 1 until samples.size) {
            val detected = detectPauseAtGap(workoutId, i, samples, timing, syntheticId)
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
        syntheticId: Long
    ): WorkoutPause? {
        if (!timing.pauseGapMask[index]) return null
        val prev = samples[index - 1]
        val curr = samples[index]
        val startMs = timing.timestampsMs[index - 1]
        val endMs = timing.timestampsMs[index]
        val durationSec = resolveDurationSec(prev, curr, startMs, endMs)
        return if (durationSec < 1L) {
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

    private fun resolveDurationSec(
        prev: PauseDetectionSample,
        curr: PauseDetectionSample,
        startMs: Long,
        endMs: Long
    ): Long {
        val clockPauseDiff = computeClockPauseDiff(prev, curr)
        return clockPauseDiff ?: ((endMs - startMs) / MILLIS_PER_SECOND).coerceAtLeast(0L)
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
