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
 * along with this program.  If not, see <https://www.gnu.org/licenses/gpl-3.0/>.
 */

package com.atrainingtracker.trainingtracker.database

/**
 * Origin of a foot pod calibration factor update (`REQ-SEN-044.2`, `REQ-SEN-044.3`).
 */
enum class FootPodCalibrationSource {
    ONLINE_GNSS,
    POST_WORKOUT_ERTS,
    MANUAL_OVERRIDE,
    MANUAL_RESET;

    companion object {
        @JvmStatic
        fun fromString(raw: String?): FootPodCalibrationSource {
            if (raw.isNullOrBlank()) return ONLINE_GNSS
            return entries.firstOrNull { it.name.equals(raw.trim(), ignoreCase = true) } ?: ONLINE_GNSS
        }
    }
}

/**
 * Domain reference to an active (non-retired) running shoe linked to a foot pod (`REQ-SEN-044.3`).
 */
data class ActiveRunShoe(
    val id: Long,
    val name: String
)

/**
 * Persisted active per-shoe calibration factor row in `Equipment.db` (`FootPodCalibrationFactors`).
 */
data class FootPodShoeCalibrationFactor(
    val deviceId: Long,
    val equipmentId: Long,
    val calibrationFactor: Double,
    val updatedAtMs: Long,
    val source: FootPodCalibrationSource
)

/**
 * Timestamped historical foot pod calibration measurement in `Equipment.db` (`FootPodCalibrationHistory`).
 * [equipmentId] is `null` when persisted under sensor-specific fallback (`REQ-SEN-044.3`).
 */
data class FootPodCalibrationRecord(
    val id: Long = 0L,
    val deviceId: Long,
    val equipmentId: Long?,
    val timestampMs: Long,
    val calibrationFactor: Double,
    val source: FootPodCalibrationSource = FootPodCalibrationSource.ONLINE_GNSS,
    val workoutId: Long? = null,
    val qualifiedDistanceMeters: Double? = null
)
