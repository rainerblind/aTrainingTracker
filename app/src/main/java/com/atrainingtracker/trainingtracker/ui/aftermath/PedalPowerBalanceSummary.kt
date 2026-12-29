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

package com.atrainingtracker.trainingtracker.ui.aftermath

import androidx.compose.runtime.Immutable
import com.atrainingtracker.banalservice.sensor.SensorType
import com.atrainingtracker.trainingtracker.database.ExtremaType
import com.atrainingtracker.trainingtracker.ui.components.workoutdetails.WorkoutDetailsData
import com.atrainingtracker.trainingtracker.ui.map.PathPoint
import com.atrainingtracker.trainingtracker.ui.tracking.PedalPowerBalanceMath

private const val MIDPOINT_DIVISOR = 2.0

/**
 * Validated workout-level average and min/max range for cycling L/R Pedal Power Balance
 * (`REQ-REV-030.1`, `REQ-REV-030.2`, `ATT-10993`).
 *
 * Values follow the canonical Right-pedal percentage storage convention $P_R \in [0.0, 100.0]\%$
 * (`REQ-CON-022`, `REQ-UI-377.1`).
 */
@Immutable
data class PedalPowerBalanceSummary(
    val avgRightPct: Double? = null,
    val minRightPct: Double? = null,
    val maxRightPct: Double? = null
) {
    val hasValue: Boolean
        get() = avgRightPct != null || minRightPct != null || maxRightPct != null

    /** Best representative primary Right-pedal percentage (prefers workout [avgRightPct]). */
    val primaryRightPct: Double?
        get() = avgRightPct ?: when {
            minRightPct != null && maxRightPct != null -> (minRightPct + maxRightPct) / MIDPOINT_DIVISOR
            minRightPct != null -> minRightPct
            else -> maxRightPct
        }

    companion object {

        /**
         * Resolves a validated [PedalPowerBalanceSummary] from persisted `EXTREMA_VALUES` (`Rule 20`).
         * Returns `null` when no valid `PEDAL_POWER_BALANCE` extrema exist.
         */
        fun fromExtrema(
            getExtrema: (SensorType, ExtremaType) -> Double?
        ): PedalPowerBalanceSummary? {
            val validAvg = getExtrema(SensorType.PEDAL_POWER_BALANCE, ExtremaType.AVG)
                ?.takeIf(PedalPowerBalanceMath::isValidBalancePct)
            val validMin = getExtrema(SensorType.PEDAL_POWER_BALANCE, ExtremaType.MIN)
                ?.takeIf(PedalPowerBalanceMath::isValidBalancePct)
            val validMax = getExtrema(SensorType.PEDAL_POWER_BALANCE, ExtremaType.MAX)
                ?.takeIf(PedalPowerBalanceMath::isValidBalancePct)
            val orderedMin = if (validMin != null && validMax != null) minOf(validMin, validMax) else validMin
            val orderedMax = if (validMin != null && validMax != null) maxOf(validMin, validMax) else validMax
            return PedalPowerBalanceSummary(
                avgRightPct = validAvg,
                minRightPct = orderedMin,
                maxRightPct = orderedMax
            ).takeIf { it.hasValue }
        }

        /**
         * Derives a coasting-guarded [PedalPowerBalanceSummary] directly from time-series [path]
         * samples when persisted extrema rows are unavailable (e.g. historical rides recorded prior
         * to `ATT-10993`). Excludes `POWER == 0` and null-power samples whenever [path] contains
         * power data (`REQ-REV-030.1`, `REQ-REV-030.2`).
         */
        fun fromPathPoints(path: List<PathPoint>?): PedalPowerBalanceSummary? {
            if (path.isNullOrEmpty()) return null
            val hasPowerChannel = path.any { it.power != null }
            var sum = 0.0
            var count = 0
            var lo = Double.POSITIVE_INFINITY
            var hi = Double.NEGATIVE_INFINITY
            for (pt in path) {
                val bal = pt.pedalPowerBalancePct
                if (!PedalPowerBalanceMath.isValidActiveBalanceSample(bal, pt.power?.toDouble(), hasPowerChannel)) {
                    continue
                }
                val v = bal!!
                sum += v
                count++
                if (v < lo) lo = v
                if (v > hi) hi = v
            }
            return if (count == 0) {
                null
            } else {
                PedalPowerBalanceSummary(
                    avgRightPct = sum / count,
                    minRightPct = lo,
                    maxRightPct = hi
                )
            }
        }

        /**
         * Resolves the authoritative [PedalPowerBalanceSummary] for [workoutData], preferring
         * persisted extrema (`workoutData.pedalPowerBalanceSummary`) with [fromPathPoints] fallback.
         */
        fun resolveEffective(
            workoutData: WorkoutData,
            path: List<PathPoint>? = null
        ): PedalPowerBalanceSummary? {
            val persisted = workoutData.pedalPowerBalanceSummary?.takeIf { it.hasValue }
            return persisted ?: fromPathPoints(path)
        }

        /**
         * Returns [WorkoutData.detailsData] enriched with [resolveEffective] for Workout Details UI.
         */
        fun withEffectiveBalance(
            workoutData: WorkoutData,
            path: List<PathPoint>? = null
        ): WorkoutDetailsData {
            val effective = resolveEffective(workoutData, path)
            return if (effective == workoutData.pedalPowerBalanceSummary) {
                workoutData.detailsData
            } else {
                workoutData.detailsData.copy(pedalPowerBalanceSummary = effective)
            }
        }
    }
}
