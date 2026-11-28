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
 *
 * Guarantees that `ElevationProfile` and `ElevationSmoothingMath.smoothAltitudes` never receive
 * backward-jumping distance segments, concatenated duplicate runs (e.g. rehydration overlap or
 * simulator replay restarts), or zero-delta distance pileups that produce double overlapping
 * elevation curves and doubled translucent fills.
 */
object ElevationProfilePathSanitizer {

    /** Minimum backward distance drop (meters) that qualifies as a workout/replay reset rather than GPS jitter. */
    const val RESET_DROP_THRESHOLD_METERS: Double = 50.0

    /** Minimum monotonic points required for a post-reset run to supersede an earlier run. */
    const val MIN_SUBSTANTIAL_RESET_RUN_POINTS: Int = 2

    /**
     * Appends [candidate] onto [existing] strictly when it advances distance monotonically in $O(1)$
     * time on the hot path (`REQ-TRK-042`, `ATT-9816`). Rejects non-finite, negative, duplicate-distance,
     * and backward-jumping candidates so transient `null -> 0.0` or sensor-switch regressions never
     * fold the live elevation profile back onto itself.
     */
    fun appendMonotonicLivePathPoint(
        existing: List<PathPoint>,
        candidate: PathPoint,
        appendFn: (List<PathPoint>, PathPoint) -> SnapshotChunkedList<PathPoint>
    ): List<PathPoint> {
        if (!candidate.distance.isFinite() || candidate.distance < 0.0) return existing
        if (existing.isEmpty()) return appendFn(existing, candidate)
        val lastDistance = existing.last().distance
        return if (candidate.distance > lastDistance) {
            appendFn(existing, candidate)
        } else {
            existing
        }
    }

    /**
     * Merges asynchronously rehydrated [historical] DB path points with concurrently collected [live]
     * path points into a single strictly monotonic distance sequence (`REQ-TRK-080.2`, `ATT-9816`),
     * preventing double-concatenated `[0..D, 0..D]` elevation curves on pause/resume or reconnect.
     */
    fun mergeRehydratedPathPoints(
        historical: List<PathPoint>,
        live: List<PathPoint>
    ): List<PathPoint> {
        val cleanHistorical = sanitizeMonotonicPathPoints(historical)
        val cleanLive = sanitizeMonotonicPathPoints(live)
        if (cleanHistorical.isEmpty()) return cleanLive
        if (cleanLive.isEmpty()) return cleanHistorical

        val maxHistoricalDist = cleanHistorical.last().distance
        val strictlyForwardLive = cleanLive.filter { it.distance > maxHistoricalDist }
        return if (strictlyForwardLive.isEmpty()) {
            cleanHistorical
        } else {
            cleanHistorical + strictlyForwardLive
        }
    }

    /**
     * Sanitizes an arbitrary [points] list into a single clean, monotonically increasing distance
     * sequence (`p[i].distance < p[i+1].distance`).
     *
     * - Clean, strictly increasing finite inputs return [points] directly with zero allocations.
     * - Full reset runs (distance drops by >= [RESET_DROP_THRESHOLD_METERS] and <= 50% of prior max,
     *   followed by a substantial forward-progressing run) supersede stale earlier runs so
     *   concatenated double tracks render strictly once.
     * - Transient backward spikes/dropouts (e.g. single `0.0 m` tick) and minor GPS jitter are
     *   dropped without discarding prior workout history.
     * - Consecutive duplicate-distance points collapse to a single vertex preserving the latest
     *   non-null altitude.
     */
    fun sanitizeMonotonicPathPoints(points: List<PathPoint>): List<PathPoint> {
        if (points.isEmpty()) return emptyList()
        if (points.size == 1) {
            val only = points[0]
            return if (only.distance.isFinite() && only.distance >= 0.0) points else emptyList()
        }

        // Zero-allocation fast path when already finite and strictly increasing
        var isAlreadyClean = points[0].distance.isFinite() && points[0].distance >= 0.0
        if (isAlreadyClean) {
            for (i in 1 until points.size) {
                val d = points[i].distance
                if (!d.isFinite() || d <= points[i - 1].distance) {
                    isAlreadyClean = false
                    break
                }
            }
        }
        if (isAlreadyClean) return points

        val completedRuns = mutableListOf<MutableList<PathPoint>>()
        var currentRun = mutableListOf<PathPoint>()
        var currentMaxDist = Double.NEGATIVE_INFINITY

        for (pt in points) {
            val d = pt.distance
            if (!d.isFinite() || d < 0.0) continue

            if (currentRun.isEmpty()) {
                currentRun.add(pt)
                currentMaxDist = d
                continue
            }

            when {
                d > currentMaxDist -> {
                    // If currentRun was just a transient 1-point dropout glitch and distance jumped
                    // back within RESET_DROP_THRESHOLD_METERS of the prior completed run's tail
                    // (including minor backward GPS jitter just below prevRun.last().distance),
                    // restore prevRun instead of discarding ride history.
                    val prevRun = completedRuns.lastOrNull()
                    val recoveryFloor = if (prevRun != null) {
                        (prevRun.last().distance - RESET_DROP_THRESHOLD_METERS)
                            .coerceAtLeast(prevRun.last().distance * 0.5)
                    } else {
                        Double.POSITIVE_INFINITY
                    }
                    if (prevRun != null &&
                        currentRun.size < MIN_SUBSTANTIAL_RESET_RUN_POINTS &&
                        d > recoveryFloor
                    ) {
                        currentRun = completedRuns.removeAt(completedRuns.lastIndex)
                        currentMaxDist = currentRun.last().distance
                        when {
                            d > currentMaxDist -> {
                                currentRun.add(pt)
                                currentMaxDist = d
                            }
                            d == currentMaxDist -> replaceDuplicateTail(currentRun, pt)
                            // else: d < currentMaxDist (minor backward GPS jitter after dropout) -> drop
                        }
                    } else {
                        currentRun.add(pt)
                        currentMaxDist = d
                    }
                }
                d == currentMaxDist -> {
                    replaceDuplicateTail(currentRun, pt)
                }
                else -> {
                    // Backward distance jump: distinguish full workout/replay reset from minor jitter
                    val isMajorReset = (currentMaxDist - d) >= RESET_DROP_THRESHOLD_METERS &&
                        d <= currentMaxDist * 0.5
                    if (isMajorReset) {
                        if (currentRun.size >= MIN_SUBSTANTIAL_RESET_RUN_POINTS) {
                            completedRuns.add(currentRun)
                        }
                        currentRun = mutableListOf(pt)
                        currentMaxDist = d
                    }
                    // Minor backward jitter is simply dropped to preserve monotonicity
                }
            }
        }

        val isCurrentRunSubstantial = currentRun.size >= MIN_SUBSTANTIAL_RESET_RUN_POINTS &&
            currentRun.last().distance > currentRun.first().distance
        return when {
            isCurrentRunSubstantial -> currentRun
            completedRuns.isNotEmpty() -> completedRuns.last()
            else -> currentRun
        }
    }

    /**
     * Sanitizes a [points] list rendered in [com.atrainingtracker.trainingtracker.settings.ProfileXAxisDomain.TIME]
     * (including trackless/indoor workouts where `distance == 0.0` across all samples and outdoor
     * workouts with stationary pauses where `distance` stays constant while `timeSec` advances).
     *
     * Preserves all equal-distance samples with non-decreasing `timeSec` (`REQ-UI-261`) while still
     * dropping non-finite/negative distances or backward-jumping `timeSec` anomalies.
     */
    fun sanitizeMonotonicTimePathPoints(points: List<PathPoint>): List<PathPoint> {
        if (points.isEmpty()) return emptyList()
        var isAlreadyClean = points[0].distance.isFinite() &&
            points[0].distance >= 0.0 &&
            points[0].timeSec >= 0L
        if (isAlreadyClean) {
            for (i in 1 until points.size) {
                val pt = points[i]
                if (!pt.distance.isFinite() || pt.distance < 0.0 || pt.timeSec < points[i - 1].timeSec) {
                    isAlreadyClean = false
                    break
                }
            }
        }
        if (isAlreadyClean) return points

        val cleaned = ArrayList<PathPoint>(points.size)
        var maxTimeSec = Long.MIN_VALUE
        for (pt in points) {
            if (!pt.distance.isFinite() || pt.distance < 0.0 || pt.timeSec < 0L) continue
            if (pt.timeSec >= maxTimeSec) {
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
