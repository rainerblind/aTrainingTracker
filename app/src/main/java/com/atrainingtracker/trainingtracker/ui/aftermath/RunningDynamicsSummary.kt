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
import com.atrainingtracker.banalservice.BSportType
import com.atrainingtracker.banalservice.sensor.RunningDynamicsMath
import com.atrainingtracker.banalservice.sensor.SensorType
import com.atrainingtracker.trainingtracker.database.ExtremaType
import com.atrainingtracker.trainingtracker.settings.TuningConfig
import com.atrainingtracker.trainingtracker.ui.components.workoutextrema.ExtremaData
import com.atrainingtracker.trainingtracker.ui.components.workoutextrema.ExtremaDataRow
import com.atrainingtracker.trainingtracker.ui.map.PathPoint

/**
 * Filters Extrema table rows to omit Running Dynamics metrics disabled in [tuningConfig]
 * (`REQ-SET-152.3`, `ATT-10486`). Non-RD rows and rows without a [SensorType] are preserved.
 */
fun List<ExtremaDataRow>.filterVisibleRunningDynamics(
    tuningConfig: TuningConfig
): List<ExtremaDataRow> = filter { row ->
    val sensor = row.sensorType
    sensor == null || tuningConfig.isRunningDynamicsSensorVisible(sensor)
}

/**
 * Filters an [ExtremaData] table payload against [tuningConfig] Running Dynamics display visibility
 * (`REQ-SET-152.3`, `ATT-10486`).
 */
fun ExtremaData.filterVisibleRunningDynamics(tuningConfig: TuningConfig): ExtremaData =
    copy(dataRows = dataRows.filterVisibleRunningDynamics(tuningConfig))

/**
 * Validated workout-level average and min/max range for a single Running Dynamics metric
 * (`REQ-REV-029.1`, `ATT-8194`).
 */
@Immutable
data class RunningDynamicsMetricRange(
    val avg: Double? = null,
    val min: Double? = null,
    val max: Double? = null
) {
    val hasValue: Boolean
        get() = avg != null || min != null || max != null

    /** Best representative primary scalar (prefers workout [avg], falls back to midpoint or min/max). */
    val primaryValue: Double?
        get() = avg ?: when {
            min != null && max != null -> (min + max) / 2.0
            min != null -> min
            else -> max
        }
}

/**
 * Immutable post-workout Running Dynamics summary model aggregating workout averages and min/max
 * bounds for all 5 canonical Running Dynamics channels (`REQ-REV-029.1`, `ATT-8194`).
 *
 * Strict Visibility Invariant: Factory helpers return `null` on cycling workouts (`BSportType.BIKE`)
 * or whenever zero valid Running Dynamics metrics exist so non-RD workouts render zero clutter.
 */
@Immutable
data class RunningDynamicsSummary(
    val stepLengthM: RunningDynamicsMetricRange? = null,
    val verticalOscillationCm: RunningDynamicsMetricRange? = null,
    val verticalRatioPct: RunningDynamicsMetricRange? = null,
    val groundContactTimeMs: RunningDynamicsMetricRange? = null,
    val groundContactBalancePct: RunningDynamicsMetricRange? = null
) {
    val hasAnyMetric: Boolean
        get() = stepLengthM?.hasValue == true ||
            verticalOscillationCm?.hasValue == true ||
            verticalRatioPct?.hasValue == true ||
            groundContactTimeMs?.hasValue == true ||
            groundContactBalancePct?.hasValue == true

    /**
     * Filters this summary to retain only Running Dynamics metrics enabled for display in [tuningConfig]
     * (`REQ-SET-152.3`, `ATT-10486`). Returns `null` when zero enabled metrics have recorded data.
     */
    fun filterVisible(tuningConfig: TuningConfig): RunningDynamicsSummary? = RunningDynamicsSummary(
        stepLengthM = stepLengthM.takeIf { tuningConfig.showStepLength },
        verticalOscillationCm = verticalOscillationCm.takeIf { tuningConfig.showVerticalOscillation },
        verticalRatioPct = verticalRatioPct.takeIf { tuningConfig.showVerticalRatio },
        groundContactTimeMs = groundContactTimeMs.takeIf { tuningConfig.showGroundContactTime },
        groundContactBalancePct = groundContactBalancePct.takeIf { tuningConfig.showGroundContactBalance }
    ).takeIf { it.hasAnyMetric }

    companion object {

        /**
         * Resolves a validated [RunningDynamicsSummary] from persisted `EXTREMA` values (`Rule 20`).
         * Strictly returns `null` for [BSportType.BIKE] or when all 5 Running Dynamics channels are absent.
         */
        fun fromExtrema(
            bSportType: BSportType,
            getExtrema: (SensorType, ExtremaType) -> Double?
        ): RunningDynamicsSummary? {
            if (bSportType == BSportType.BIKE) return null

            val stepLength = buildRange(
                avg = getExtrema(SensorType.STEP_LENGTH, ExtremaType.AVG),
                min = getExtrema(SensorType.STEP_LENGTH, ExtremaType.MIN),
                max = getExtrema(SensorType.STEP_LENGTH, ExtremaType.MAX),
                validator = RunningDynamicsMath::isValidStepLengthM
            )
            val verticalOscillation = buildRange(
                avg = getExtrema(SensorType.VERTICAL_OSCILLATION, ExtremaType.AVG),
                min = getExtrema(SensorType.VERTICAL_OSCILLATION, ExtremaType.MIN),
                max = getExtrema(SensorType.VERTICAL_OSCILLATION, ExtremaType.MAX),
                validator = RunningDynamicsMath::isValidVerticalOscillationCm
            )
            val explicitVerticalRatio = buildRange(
                avg = getExtrema(SensorType.VERTICAL_RATIO, ExtremaType.AVG),
                min = getExtrema(SensorType.VERTICAL_RATIO, ExtremaType.MIN),
                max = getExtrema(SensorType.VERTICAL_RATIO, ExtremaType.MAX),
                validator = RunningDynamicsMath::isValidVerticalRatioPct
            )
            val derivedVrAvg = if (explicitVerticalRatio == null) {
                RunningDynamicsMath.deriveVerticalRatioPct(
                    verticalOscillationCm = verticalOscillation?.avg,
                    stepLengthMeters = stepLength?.avg
                )
            } else null
            val verticalRatio = explicitVerticalRatio ?: derivedVrAvg?.let {
                RunningDynamicsMetricRange(avg = it)
            }
            val groundContactTime = buildRange(
                avg = getExtrema(SensorType.GROUND_CONTACT_TIME, ExtremaType.AVG),
                min = getExtrema(SensorType.GROUND_CONTACT_TIME, ExtremaType.MIN),
                max = getExtrema(SensorType.GROUND_CONTACT_TIME, ExtremaType.MAX),
                validator = RunningDynamicsMath::isValidGroundContactTimeMs
            )
            val groundContactBalance = buildRange(
                avg = getExtrema(SensorType.GROUND_CONTACT_BALANCE, ExtremaType.AVG),
                min = getExtrema(SensorType.GROUND_CONTACT_BALANCE, ExtremaType.MIN),
                max = getExtrema(SensorType.GROUND_CONTACT_BALANCE, ExtremaType.MAX),
                validator = RunningDynamicsMath::isValidGroundContactBalancePct
            )

            return RunningDynamicsSummary(
                stepLengthM = stepLength,
                verticalOscillationCm = verticalOscillation,
                verticalRatioPct = verticalRatio,
                groundContactTimeMs = groundContactTime,
                groundContactBalancePct = groundContactBalance
            ).takeIf { it.hasAnyMetric }
        }

        /**
         * Derives a validated [RunningDynamicsSummary] directly from time-series [path] samples
         * when persisted extrema rows are unavailable (e.g. legacy workouts or in-memory previews).
         * Strictly returns `null` for [BSportType.BIKE] or empty/non-RD paths.
         */
        fun fromPathPoints(
            bSportType: BSportType,
            path: List<PathPoint>?
        ): RunningDynamicsSummary? {
            if (bSportType == BSportType.BIKE || path.isNullOrEmpty()) return null

            val stepLength = buildRangeFromSeries(
                values = path.mapNotNull { it.stepLengthM },
                validator = RunningDynamicsMath::isValidStepLengthM
            )
            val verticalOscillation = buildRangeFromSeries(
                values = path.mapNotNull { it.verticalOscillationCm },
                validator = RunningDynamicsMath::isValidVerticalOscillationCm
            )
            val explicitVr = buildRangeFromSeries(
                values = path.mapNotNull { it.verticalRatioPct },
                validator = RunningDynamicsMath::isValidVerticalRatioPct
            )
            val verticalRatio = explicitVr ?: RunningDynamicsMath.deriveVerticalRatioPct(
                verticalOscillationCm = verticalOscillation?.avg,
                stepLengthMeters = stepLength?.avg
            )?.let { RunningDynamicsMetricRange(avg = it) }
            val groundContactTime = buildRangeFromSeries(
                values = path.mapNotNull { it.groundContactTimeMs },
                validator = RunningDynamicsMath::isValidGroundContactTimeMs
            )
            val groundContactBalance = buildRangeFromSeries(
                values = path.mapNotNull { it.groundContactBalancePct },
                validator = RunningDynamicsMath::isValidGroundContactBalancePct
            )

            return RunningDynamicsSummary(
                stepLengthM = stepLength,
                verticalOscillationCm = verticalOscillation,
                verticalRatioPct = verticalRatio,
                groundContactTimeMs = groundContactTime,
                groundContactBalancePct = groundContactBalance
            ).takeIf { it.hasAnyMetric }
        }

        /**
         * Resolves the authoritative [RunningDynamicsSummary] for [workoutData], preferring
         * pre-mapped extrema (`workoutData.runningDynamicsSummary`) with [fromPathPoints] fallback,
         * and strictly suppressing cycling workouts (`BSportType.BIKE`).
         */
        fun resolveEffective(
            workoutData: WorkoutData,
            path: List<PathPoint>? = null
        ): RunningDynamicsSummary? {
            if (workoutData.bSportType == BSportType.BIKE) return null
            val persisted = workoutData.runningDynamicsSummary?.takeIf { it.hasAnyMetric }
            return persisted ?: fromPathPoints(workoutData.bSportType, path)
        }

        private fun buildRange(
            avg: Double?,
            min: Double?,
            max: Double?,
            validator: (Double?) -> Boolean
        ): RunningDynamicsMetricRange? {
            val validAvg = avg?.takeIf(validator)
            val validMin = min?.takeIf(validator)
            val validMax = max?.takeIf(validator)
            val orderedMin = if (validMin != null && validMax != null) minOf(validMin, validMax) else validMin
            val orderedMax = if (validMin != null && validMax != null) maxOf(validMin, validMax) else validMax
            return RunningDynamicsMetricRange(
                avg = validAvg,
                min = orderedMin,
                max = orderedMax
            ).takeIf { it.hasValue }
        }

        private fun buildRangeFromSeries(
            values: List<Double>,
            validator: (Double?) -> Boolean
        ): RunningDynamicsMetricRange? {
            val valid = values.filter { validator(it) }
            if (valid.isEmpty()) return null
            var sum = 0.0
            var lo = Double.POSITIVE_INFINITY
            var hi = Double.NEGATIVE_INFINITY
            for (v in valid) {
                sum += v
                if (v < lo) lo = v
                if (v > hi) hi = v
            }
            return RunningDynamicsMetricRange(
                avg = sum / valid.size,
                min = lo,
                max = hi
            )
        }
    }
}
