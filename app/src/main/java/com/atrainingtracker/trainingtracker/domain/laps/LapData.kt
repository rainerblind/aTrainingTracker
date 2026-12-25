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

package com.atrainingtracker.trainingtracker.domain.laps

import com.atrainingtracker.trainingtracker.database.LapRunningDynamics

/**
 * Pure domain model representing an individual lap / split within a workout session
 * (REQ-GEO-004.2 / ATT-10231).
 */
data class LapData @JvmOverloads constructor(
    val id: Long = 0L,
    val workoutId: Long,
    val lapNr: Long,
    val timeStart: String? = null,
    val timeTotalS: Int,
    val distanceTotalM: Double,
    val speedAverageMps: Double,
    val name: String? = null,
    val description: String? = null,
    val avgVerticalOscillationCm: Double? = null,
    val avgGroundContactTimeMs: Double? = null,
    val avgGroundContactBalancePct: Double? = null,
    val avgStepLengthM: Double? = null,
    val avgVerticalRatioPct: Double? = null
) {
    /**
     * Resolves the user-facing title for the lap:
     * returns the custom name if non-blank; otherwise falls back to "Lap $fallbackIndex".
     */
    fun getDisplayName(fallbackIndex: Int): String {
        return if (!name.isNullOrBlank()) {
            name
        } else {
            "Lap $fallbackIndex"
        }
    }

    /** Returns persisted Running Dynamics lap averages, or `null` if none are present. */
    fun toRunningDynamicsOrNull(): LapRunningDynamics? {
        val rd = LapRunningDynamics(
            avgVerticalOscillationCm = avgVerticalOscillationCm,
            avgGroundContactTimeMs = avgGroundContactTimeMs,
            avgGroundContactBalancePct = avgGroundContactBalancePct,
            avgStepLengthM = avgStepLengthM,
            avgVerticalRatioPct = avgVerticalRatioPct
        )
        return rd.takeIf { it.hasAnyValue() }
    }
}
