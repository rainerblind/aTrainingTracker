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

package com.atrainingtracker.trainingtracker.migration.parsers

import android.content.ContentValues
import com.atrainingtracker.banalservice.sensor.SensorType
import com.atrainingtracker.trainingtracker.migration.ParsedLap

/**
 * Lightweight per-sample distance anchor captured during streaming TCX/GPX/FIT parsing so
 * [WorkoutDistanceNormalizer] can zero-base cumulative sensor offsets and partition multi-lap
 * distances without reading back [ContentValues] (`REQ-MIG-073.1`, `REQ-MIG-073.2`).
 */
internal data class DistanceSample(
    val lapNr: Long,
    val sampleIndex: Int,
    val distanceMeters: Double?
)

/**
 * Summary returned by [WorkoutDistanceNormalizer.applyToParsedWorkout].
 */
internal data class NormalizedDistanceResult(
    val appliedOffsetMeters: Double,
    val normalizedTotalDistanceMeters: Double?
)

/**
 * Shared pure-JVM distance zero-basing helper used uniformly by [TcxWorkoutParser],
 * [GpxWorkoutParser], and [FitWorkoutParser] (`REQ-MIG-073.1`, `REQ-MIG-073.2`).
 */
internal object WorkoutDistanceNormalizer {

    /**
     * Minimum opening distance treated as a legacy accumulator offset when trackpoint 0 lacked a
     * distance tag and the first finite distance appears on a later trackpoint (`i > 0`).
     * Protects genuine small initial GPS steps (e.g., `1–15 m` at `t = 1 s`).
     */
    const val MIN_POST_NULL_OFFSET_METERS: Double = 50.0

    /**
     * Filters [distanceSamples] to entries retained after [WorkoutTimestampSanitizer] drops
     * [droppedSampleCount] opening samples, remaps `sampleIndex` to align 1:1 with post-drop
     * `bufferedSamples`, and rebuilds [distances] strictly from retained finite values.
     */
    fun trimDroppedPrefix(
        distanceSamples: MutableList<DistanceSample>,
        distances: MutableList<Double>,
        droppedSampleCount: Int
    ) {
        if (droppedSampleCount <= 0) return
        val retained = ArrayList<DistanceSample>(distanceSamples.size)
        val rebuiltDistances = ArrayList<Double>(distanceSamples.size)
        for (sample in distanceSamples) {
            if (sample.sampleIndex >= droppedSampleCount) {
                val remapped = sample.copy(sampleIndex = sample.sampleIndex - droppedSampleCount)
                retained.add(remapped)
                val dist = remapped.distanceMeters
                if (dist != null && dist.isFinite()) {
                    rebuiltDistances.add(dist)
                }
            }
        }
        distanceSamples.clear()
        distanceSamples.addAll(retained)
        distances.clear()
        distances.addAll(rebuiltDistances)
    }

    /**
     * Determines the non-zero initial distance offset (in meters) to subtract, or `0.0` when the
     * track already starts at `0.0 m`, has no distance samples, or exhibits only a small genuine
     * post-null first-sample GPS step (`< 50.0 m`).
     */
    fun detectOffset(
        sampleDistances: List<DistanceSample>,
        hadDroppedPrefix: Boolean = false
    ): Double {
        val firstValidIndex = sampleDistances.indexOfFirst { it.distanceMeters?.isFinite() == true }
        val firstDistance = if (firstValidIndex >= 0) sampleDistances[firstValidIndex].distanceMeters ?: 0.0 else 0.0
        val qualifies = firstDistance > 0.0 &&
            (firstValidIndex == 0 || hadDroppedPrefix || firstDistance >= MIN_POST_NULL_OFFSET_METERS)
        return if (qualifies) firstDistance else 0.0
    }

    /**
     * Zero-bases [distances], [bufferedSamples] (`SensorType.DISTANCE_m`), and [parsedLaps] in
     * place whenever a non-zero initial offset is detected. Leaves zero-origin and lap-only
     * workouts untouched as a strict no-op (`REQ-MIG-073.1`, `REQ-MIG-073.2`).
     */
    fun applyToParsedWorkout(
        distanceSamples: List<DistanceSample>,
        distances: MutableList<Double>,
        bufferedSamples: List<ContentValues>,
        parsedLaps: List<ParsedLap>,
        hadDroppedPrefix: Boolean = false
    ): NormalizedDistanceResult {
        val offset = resolveEffectiveOffset(distanceSamples, distances, hadDroppedPrefix)
        if (offset <= 0.0) {
            return NormalizedDistanceResult(
                appliedOffsetMeters = 0.0,
                normalizedTotalDistanceMeters = distances.lastOrNull()
            )
        }

        shiftDistancesInPlace(distances, offset)
        val lastNormalizedByLap = shiftBufferedSamplesAndTrackLaps(distanceSamples, bufferedSamples, offset)
        recomputeLapDistances(parsedLaps, lastNormalizedByLap, distances.lastOrNull() ?: 0.0)

        return NormalizedDistanceResult(
            appliedOffsetMeters = offset,
            normalizedTotalDistanceMeters = distances.lastOrNull()
        )
    }

    private fun resolveEffectiveOffset(
        distanceSamples: List<DistanceSample>,
        distances: List<Double>,
        hadDroppedPrefix: Boolean
    ): Double = if (distanceSamples.isNotEmpty()) {
        detectOffset(distanceSamples, hadDroppedPrefix)
    } else {
        distances.firstOrNull { it.isFinite() }?.takeIf { it > 0.0 } ?: 0.0
    }

    private fun shiftDistancesInPlace(distances: MutableList<Double>, offset: Double) {
        for (i in distances.indices) {
            val raw = distances[i]
            if (raw.isFinite()) {
                distances[i] = (raw - offset).coerceAtLeast(0.0)
            }
        }
    }

    private fun shiftBufferedSamplesAndTrackLaps(
        distanceSamples: List<DistanceSample>,
        bufferedSamples: List<ContentValues>,
        offset: Double
    ): Map<Long, Double> {
        val lastByLap = LinkedHashMap<Long, Double>()
        for (sample in distanceSamples) {
            val raw = sample.distanceMeters?.takeIf { it.isFinite() } ?: continue
            val normalized = (raw - offset).coerceAtLeast(0.0)
            if (sample.sampleIndex in bufferedSamples.indices) {
                bufferedSamples[sample.sampleIndex].put(SensorType.DISTANCE_m.name, normalized)
            }
            val currentMax = lastByLap[sample.lapNr]
            if (currentMax == null || normalized >= currentMax) {
                lastByLap[sample.lapNr] = normalized
            }
        }
        return lastByLap
    }

    private fun recomputeLapDistances(
        parsedLaps: List<ParsedLap>,
        lastNormalizedByLap: Map<Long, Double>,
        totalNormalizedDistance: Double
    ) {
        if (parsedLaps.isEmpty()) return
        if (lastNormalizedByLap.isEmpty()) {
            if (parsedLaps.size == 1) {
                parsedLaps[0].distanceMeters = totalNormalizedDistance.coerceAtLeast(0.0)
            }
            return
        }
        var prevLapEnd = 0.0
        for (lap in parsedLaps) {
            val rawLapEnd = lastNormalizedByLap[lap.lapNr]
            val lapEnd = if (rawLapEnd != null && rawLapEnd > prevLapEnd) rawLapEnd else prevLapEnd
            lap.distanceMeters = (lapEnd - prevLapEnd).coerceAtLeast(0.0)
            prevLapEnd = lapEnd
        }
    }
}
