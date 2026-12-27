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

package com.atrainingtracker.trainingtracker.ui.map

import com.atrainingtracker.trainingtracker.util.SnapshotChunkedList

/**
 * Pure monotonic distance sanitizer and rehydration merger for live elevation profile
 * [PathPoint] streams (`REQ-TRK-080.2`, `REQ-UI-355`, `ATT-9816`).
 */
object ElevationProfilePathSanitizer {

    /** Minimum backward distance drop (meters) that qualifies as a workout/replay reset rather than GPS jitter. */
    const val RESET_DROP_THRESHOLD_METERS: Double = 50.0

    /** Minimum monotonic points required for a post-reset run to supersede an earlier run. */
    const val MIN_SUBSTANTIAL_RESET_RUN_POINTS: Int = 2

    private const val RESET_FRACTION_THRESHOLD: Double = 0.5

    /**
     * Appends [candidate] onto [existing] strictly when it advances distance monotonically in O(1) time.
     */
    fun appendMonotonicLivePathPoint(
        existing: List<PathPoint>,
        candidate: PathPoint,
        appendFn: (List<PathPoint>, PathPoint) -> SnapshotChunkedList<PathPoint>
    ): List<PathPoint> {
        val validCandidate = candidate.distance.isFinite() && candidate.distance >= 0.0
        val shouldAppend = validCandidate && (existing.isEmpty() || candidate.distance > existing.last().distance)
        return if (shouldAppend) appendFn(existing, candidate) else existing
    }

    /**
     * Merges asynchronously rehydrated [historical] DB path points with concurrently collected [live]
     * path points into a single strictly monotonic distance sequence (`REQ-TRK-080.2`, `ATT-9816`).
     */
    fun mergeRehydratedPathPoints(
        historical: List<PathPoint>,
        live: List<PathPoint>
    ): List<PathPoint> {
        val cleanHistorical = sanitizeMonotonicPathPoints(historical)
        val cleanLive = sanitizeMonotonicPathPoints(live)
        return when {
            cleanHistorical.isEmpty() -> cleanLive
            cleanLive.isEmpty() -> cleanHistorical
            else -> {
                val maxHistoricalDist = cleanHistorical.last().distance
                val strictlyForwardLive = cleanLive.filter { it.distance > maxHistoricalDist }
                if (strictlyForwardLive.isEmpty()) cleanHistorical else cleanHistorical + strictlyForwardLive
            }
        }
    }

    private fun isCleanMonotonicDistanceList(points: List<PathPoint>): Boolean {
        var clean = points.isEmpty() || (points[0].distance.isFinite() && points[0].distance >= 0.0)
        var i = 1
        while (clean && i < points.size) {
            val d = points[i].distance
            clean = d.isFinite() && d > points[i - 1].distance
            i++
        }
        return clean
    }

    private class SanitizerRunState {
        val completedRuns = mutableListOf<MutableList<PathPoint>>()
        var currentRun = mutableListOf<PathPoint>()
        var currentMaxDist = Double.NEGATIVE_INFINITY

        fun acceptPoint(pt: PathPoint) {
            val d = pt.distance
            if (!d.isFinite() || d < 0.0) return
            when {
                currentRun.isEmpty() -> {
                    currentRun.add(pt)
                    currentMaxDist = d
                }
                d > currentMaxDist -> acceptForwardPoint(pt, d)
                d == currentMaxDist -> replaceDuplicateTail(currentRun, pt)
                else -> acceptBackwardPoint(pt, d)
            }
        }

        private fun acceptForwardPoint(pt: PathPoint, dist: Double) {
            val prevRun = completedRuns.lastOrNull()
            val canRestorePrev = prevRun != null &&
                currentRun.size < MIN_SUBSTANTIAL_RESET_RUN_POINTS &&
                dist > computeRecoveryFloor(prevRun.last().distance)
            if (canRestorePrev) {
                currentRun = completedRuns.removeAt(completedRuns.lastIndex)
                currentMaxDist = currentRun.last().distance
                when {
                    dist > currentMaxDist -> {
                        currentRun.add(pt)
                        currentMaxDist = dist
                    }
                    dist == currentMaxDist -> replaceDuplicateTail(currentRun, pt)
                }
            } else {
                currentRun.add(pt)
                currentMaxDist = dist
            }
        }

        private fun acceptBackwardPoint(pt: PathPoint, dist: Double) {
            val isMajorReset = (currentMaxDist - dist) >= RESET_DROP_THRESHOLD_METERS &&
                dist <= currentMaxDist * RESET_FRACTION_THRESHOLD
            if (isMajorReset) {
                if (currentRun.size >= MIN_SUBSTANTIAL_RESET_RUN_POINTS) {
                    completedRuns.add(currentRun)
                }
                currentRun = mutableListOf(pt)
                currentMaxDist = dist
            }
        }

        fun resolveWinningRun(): List<PathPoint> {
            val isCurrentRunSubstantial = currentRun.size >= MIN_SUBSTANTIAL_RESET_RUN_POINTS &&
                currentRun.last().distance > currentRun.first().distance
            return when {
                isCurrentRunSubstantial -> currentRun
                completedRuns.isNotEmpty() -> completedRuns.last()
                else -> currentRun
            }
        }
    }

    private fun computeRecoveryFloor(prevLastDist: Double): Double =
        (prevLastDist - RESET_DROP_THRESHOLD_METERS).coerceAtLeast(prevLastDist * RESET_FRACTION_THRESHOLD)

    /**
     * Sanitizes an arbitrary [points] list into a single clean, monotonically increasing distance sequence.
     */
    fun sanitizeMonotonicPathPoints(points: List<PathPoint>): List<PathPoint> {
        if (points.isEmpty() || isCleanMonotonicDistanceList(points)) return points

        val state = SanitizerRunState()
        for (pt in points) {
            state.acceptPoint(pt)
        }
        return state.resolveWinningRun()
    }

    private fun isValidTimePoint(pt: PathPoint): Boolean =
        pt.distance.isFinite() && pt.distance >= 0.0 && pt.timeSec >= 0L

    private fun isCleanMonotonicTimeList(points: List<PathPoint>): Boolean {
        var clean = isValidTimePoint(points[0])
        var i = 1
        while (clean && i < points.size) {
            val pt = points[i]
            clean = isValidTimePoint(pt) && pt.timeSec >= points[i - 1].timeSec
            i++
        }
        return clean
    }

    /**
     * Sanitizes a [points] list rendered in TIME domain (`REQ-UI-261`).
     */
    fun sanitizeMonotonicTimePathPoints(points: List<PathPoint>): List<PathPoint> {
        if (points.isEmpty() || isCleanMonotonicTimeList(points)) return points

        val cleaned = ArrayList<PathPoint>(points.size)
        var maxTimeSec = Long.MIN_VALUE
        for (pt in points) {
            if (isValidTimePoint(pt) && pt.timeSec >= maxTimeSec) {
                cleaned.add(pt)
                maxTimeSec = pt.timeSec
            }
        }
        return cleaned
    }

    private fun replaceDuplicateTail(run: MutableList<PathPoint>, candidate: PathPoint) {
        val lastIdx = run.lastIndex
        val existing = run[lastIdx]
        val resolvedAlt = candidate.altitude?.takeIf { it.isFinite() } ?: existing.altitude
        run[lastIdx] = candidate.copy(altitude = resolvedAlt)
    }
}
