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

package com.atrainingtracker.trainingtracker.ui.tracking.tracking

import androidx.compose.ui.graphics.Color
import com.atrainingtracker.banalservice.BSportType
import com.atrainingtracker.banalservice.devices.hrv.HrvSignalQualityStatus
import com.atrainingtracker.banalservice.sensor.SensorType
import com.atrainingtracker.trainingtracker.MyUnits
import com.atrainingtracker.trainingtracker.settings.SettingsDataStore
import com.atrainingtracker.trainingtracker.settings.TuningConfig
import com.atrainingtracker.trainingtracker.ui.map.RunningDynamicsChartMath
import com.atrainingtracker.trainingtracker.ui.theme.TTColor
import com.atrainingtracker.trainingtracker.ui.tracking.RunningDynamicsFormGaugeMath
import com.atrainingtracker.trainingtracker.ui.tracking.SensorFieldState
import com.atrainingtracker.trainingtracker.ui.tracking.SparklineZoneThresholds
import com.atrainingtracker.trainingtracker.ui.tracking.WPrimeBatteryMath

/**
 * Pure stateless helper resolving cockpit sparkline Dynamic Zone thresholds, fixed Y-axis bounds,
 * and mid-session W' capacity field updates (`REQ-TRK-082.2`, `REQ-UI-416.2`, `ATT-7761`, `ATT-9726`).
 *
 * Extracted from [TrackingViewModel] to preserve modular cohesion below the 1,500-LoC ceiling.
 */
internal object TrackingSparklineResolver {

    /**
     * Resolves optional explicit Y-axis bounds `(yAxisMin, yAxisMax)` for sparklines requiring a
     * fixed physical scale rather than `[minSample..maxSample]` auto-scaling (`REQ-TRK-082.2`, `ATT-9726`).
     *
     * For [SensorType.W_PRIME_BAL] with a valid positive [totalWPrimeKj], returns `0f to totalWPrimeKj.toFloat()`
     * so remaining anaerobic tank height matches actual `0%–100%` fill level. Safely returns `null to null`
     * when `totalWPrimeKj <= 0` or non-finite, or for all other sensor types.
     */
    fun resolveSparklineYAxisBoundsForField(
        sensorType: SensorType?,
        showGraph: Boolean,
        totalWPrimeKj: Double
    ): Pair<Float?, Float?> {
        if (!showGraph || sensorType != SensorType.W_PRIME_BAL) {
            return null to null
        }
        if (!totalWPrimeKj.isFinite() || totalWPrimeKj <= 0.0) {
            return null to null
        }
        return 0f to totalWPrimeKj.toFloat()
    }

    /**
     * Single authoritative predicate determining whether [sensorType] supports multi-color
     * `"DYNAMIC_ZONE"` sparklines (`REQ-TRK-082.2`, `REQ-TRK-101.4`).
     *
     * Excludes [SensorType.POWER_TO_WEIGHT] (`W/kg`), which must never receive raw Watt
     * `PWR_BIKE` cutoffs.
     */
    fun isDynamicZoneSupported(sensorType: SensorType?): Boolean = when (sensorType) {
        SensorType.HR,
        SensorType.POWER,
        SensorType.NORMALIZED_POWER,
        SensorType.POWER_5S,
        SensorType.POWER_1M,
        SensorType.POWER_5M,
        SensorType.POWER_20M,
        SensorType.POWER_PEAK_5S,
        SensorType.POWER_PEAK_1M,
        SensorType.POWER_PEAK_5M,
        SensorType.POWER_PEAK_20M,
        SensorType.HRV_DFA_A1,
        SensorType.W_PRIME_BAL,
        SensorType.VERTICAL_OSCILLATION,
        SensorType.GROUND_CONTACT_TIME,
        SensorType.VERTICAL_RATIO -> true
        else -> false
    }

    /**
     * Resolves immutable [SparklineZoneThresholds] for Dynamic Zone multi-color sparklines
     * (`REQ-TRK-082.2`, `REQ-TRK-101.4`, `ATT-7761`, `ATT-9726`).
     */
    fun resolveSparklineZoneThresholds(
        sensorType: SensorType?,
        sportType: BSportType,
        graphColor: String?,
        tuningConfig: TuningConfig,
        signalQuality: HrvSignalQualityStatus?,
        totalWPrimeKj: Double,
        zoneTypeResolver: (SensorType, BSportType) -> SettingsDataStore.ZoneType?,
        zoneCutoffsResolver: (SettingsDataStore.ZoneType) -> List<Int>
    ): SparklineZoneThresholds? {
        if (graphColor != "DYNAMIC_ZONE" || sensorType == null || !isDynamicZoneSupported(sensorType)) {
            return null
        }

        return when (sensorType) {
            SensorType.HR -> {
                val zoneType = zoneTypeResolver(SensorType.HR, sportType) ?: return null
                val cutoffs = zoneCutoffsResolver(zoneType)
                if (cutoffs.size != 4) return null
                SparklineZoneThresholds(
                    cutoffs = cutoffs.map { it.toFloat() },
                    zoneColors = listOf(
                        TTColor.Zone1,
                        TTColor.Zone2,
                        TTColor.Zone3,
                        TTColor.Zone4,
                        TTColor.Zone5
                    )
                )
            }
            SensorType.POWER,
            SensorType.NORMALIZED_POWER,
            SensorType.POWER_5S,
            SensorType.POWER_1M,
            SensorType.POWER_5M,
            SensorType.POWER_20M,
            SensorType.POWER_PEAK_5S,
            SensorType.POWER_PEAK_1M,
            SensorType.POWER_PEAK_5M,
            SensorType.POWER_PEAK_20M -> {
                if (sportType != BSportType.BIKE) return null
                val cutoffs = zoneCutoffsResolver(SettingsDataStore.ZoneType.PWR_BIKE)
                if (cutoffs.size != 6) return null
                SparklineZoneThresholds(
                    cutoffs = cutoffs.map { it.toFloat() },
                    zoneColors = listOf(
                        TTColor.Zone1,
                        TTColor.Zone2,
                        TTColor.Zone3,
                        TTColor.Zone4,
                        TTColor.Zone5,
                        TTColor.Zone6,
                        TTColor.Zone7
                    )
                )
            }
            SensorType.HRV_DFA_A1 -> {
                if (signalQuality == HrvSignalQualityStatus.SMOOTHED_STREAM ||
                    signalQuality == HrvSignalQualityStatus.QUANTIZED_SYNTHETIC
                ) {
                    return null
                }
                val t1 = tuningConfig.dfaA1ThresholdT1
                val t2 = tuningConfig.dfaA1ThresholdT2
                if (!t1.isFinite() || !t2.isFinite() || t2 >= t1) {
                    return null
                }
                SparklineZoneThresholds(
                    cutoffs = listOf(t2, t1),
                    zoneColors = listOf(
                        TTColor.Zone4,
                        TTColor.Zone3,
                        TTColor.Zone2
                    ),
                    invertedPolarity = true
                )
            }
            SensorType.W_PRIME_BAL -> {
                if (!totalWPrimeKj.isFinite() || totalWPrimeKj <= 0.0) {
                    return null
                }
                val total = totalWPrimeKj.toFloat()
                SparklineZoneThresholds(
                    cutoffs = listOf(
                        0.10f * total,
                        0.25f * total,
                        0.50f * total,
                        0.80f * total
                    ),
                    zoneColors = listOf(
                        TTColor.Zone5,
                        TTColor.Zone4,
                        TTColor.Zone3,
                        TTColor.Zone2,
                        TTColor.Zone1
                    ),
                    invertedPolarity = false,
                    useThemeStrokeContrast = true,
                    exclusiveUpperCutoffs = true
                )
            }
            SensorType.VERTICAL_OSCILLATION -> SparklineZoneThresholds(
                cutoffs = RunningDynamicsChartMath.verticalOscillationThresholds(MyUnits.METRIC).map { it.toFloat() },
                zoneColors = RunningDynamicsFormGaugeMath.FORM_SEGMENT_COLORS_LIGHT,
                exclusiveUpperCutoffs = true,
                useRunningFormThemePalette = true
            )
            SensorType.GROUND_CONTACT_TIME -> SparklineZoneThresholds(
                cutoffs = RunningDynamicsChartMath.groundContactTimeThresholds().map { it.toFloat() },
                zoneColors = RunningDynamicsFormGaugeMath.FORM_SEGMENT_COLORS_LIGHT,
                exclusiveUpperCutoffs = true,
                useRunningFormThemePalette = true
            )
            SensorType.VERTICAL_RATIO -> SparklineZoneThresholds(
                cutoffs = RunningDynamicsChartMath.verticalRatioThresholds().map { it.toFloat() },
                zoneColors = RunningDynamicsFormGaugeMath.FORM_SEGMENT_COLORS_LIGHT,
                exclusiveUpperCutoffs = true,
                useRunningFormThemePalette = true
            )
            else -> null
        }
    }

    /**
     * Re-evaluates active `W_PRIME_BAL` battery states, Dynamic Zone thresholds, and fixed Y-axis
     * bounds when configured total W' changes mid-session (`REQ-UI-416.1`, `REQ-TRK-082.2`, `ATT-9726`).
     * Returns the original [fields] instance if nothing changed.
     */
    fun refreshWPrimeFieldsForCapacityChange(
        fields: List<SensorFieldState>,
        newWPrimeKj: Double,
        sportType: BSportType,
        tuningConfig: TuningConfig,
        nowMs: Long,
        zoneTypeResolver: (SensorType, BSportType) -> SettingsDataStore.ZoneType?,
        zoneCutoffsResolver: (SettingsDataStore.ZoneType) -> List<Int>
    ): List<SensorFieldState> {
        val isValidCapacity = newWPrimeKj.isFinite() && newWPrimeKj > 0.0
        var changed = false
        val updated = fields.map { field ->
            if (field.sensorType == SensorType.W_PRIME_BAL) {
                val updatedBattery = field.wPrimeBatteryState?.let { prev ->
                    if (!prev.isStale) {
                        WPrimeBatteryMath.calculateBatteryState(
                            remainingKj = prev.remainingKj,
                            totalKj = newWPrimeKj,
                            timestampMs = prev.timestampMs,
                            nowMs = nowMs
                        )
                    } else {
                        prev.copy(totalKj = if (isValidCapacity) newWPrimeKj.coerceAtLeast(1.0) else prev.totalKj)
                    }
                }
                val updatedThresholds = if (field.showGraph) {
                    resolveSparklineZoneThresholds(
                        sensorType = field.sensorType,
                        sportType = sportType,
                        graphColor = field.graphColor,
                        tuningConfig = tuningConfig,
                        signalQuality = field.hrvSignalQualityStatus,
                        totalWPrimeKj = newWPrimeKj,
                        zoneTypeResolver = zoneTypeResolver,
                        zoneCutoffsResolver = zoneCutoffsResolver
                    )
                } else null
                val (yMin, yMax) = resolveSparklineYAxisBoundsForField(
                    sensorType = field.sensorType,
                    showGraph = field.showGraph,
                    totalWPrimeKj = newWPrimeKj
                )
                val updatedZoneColor = when {
                    updatedBattery != null -> if (!updatedBattery.isStale) updatedBattery.batteryColor else Color.Transparent
                    field.zoneColor != Color.Transparent -> {
                        val parsedKj = field.value.replace(',', '.').toDoubleOrNull()
                        val recomputed = WPrimeBatteryMath.calculateBatteryState(
                            remainingKj = parsedKj,
                            totalKj = newWPrimeKj,
                            timestampMs = nowMs,
                            nowMs = nowMs
                        )
                        if (!recomputed.isStale) recomputed.batteryColor else Color.Transparent
                    }
                    else -> field.zoneColor
                }
                if (field.wPrimeBatteryState != updatedBattery ||
                    field.zoneColor != updatedZoneColor ||
                    field.sparklineZoneThresholds != updatedThresholds ||
                    field.sparklineYAxisMin != yMin ||
                    field.sparklineYAxisMax != yMax
                ) {
                    changed = true
                    field.copy(
                        zoneColor = updatedZoneColor,
                        wPrimeBatteryState = updatedBattery,
                        sparklineZoneThresholds = updatedThresholds,
                        sparklineYAxisMin = yMin,
                        sparklineYAxisMax = yMax
                    )
                } else {
                    field
                }
            } else {
                field
            }
        }
        return if (changed) updated else fields
    }
}
