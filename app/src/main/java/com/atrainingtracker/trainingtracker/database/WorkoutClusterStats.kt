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

package com.atrainingtracker.trainingtracker.database

/**
 * Encapsulates performance, volume, and recency statistics for a Workout Cluster
 * (`REQ-SET-068`, `REQ-SET-070`, `REQ-DAT-055.4`).
 *
 * Pure persistence DTO without Android `Context` or string-resource formatting; localized
 * relative recency formatting lives in `ui/clusters/WorkoutClusterRecencyFormatter`.
 */
data class WorkoutClusterStats @JvmOverloads constructor(
    val clusterId: Long = 0L,
    val workoutCount: Int = 0,
    val lastHitTimestampS: Long? = null,
    val lastHitDateStr: String? = null,
    val avgSpeedMps: Double = 0.0,
    val avgDurationSec: Long = 0L,
    val bestDurationSec: Long? = null,
    val totalDistanceMeters: Double = 0.0,
    val totalAscentMeters: Long = 0L,
    val totalActiveTimeSec: Long = 0L
) {
    val avgSpeedKmh: Double
        get() = avgSpeedMps * MPS_TO_KMH

    val avgDistanceMeters: Double
        get() = if (workoutCount > 0) totalDistanceMeters / workoutCount else 0.0

    val avgAscentMeters: Long
        get() = if (workoutCount > 0) totalAscentMeters / workoutCount else 0L

    val avgPaceSecPerKm: Double
        get() = if (avgSpeedMps > 0.0) METERS_PER_KM / avgSpeedMps else 0.0

    companion object {
        private const val MPS_TO_KMH = 3.6
        private const val METERS_PER_KM = 1000.0

        @JvmField
        val EMPTY = WorkoutClusterStats()
    }
}
