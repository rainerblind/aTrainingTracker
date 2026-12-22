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

package com.atrainingtracker.trainingtracker.ui.tracking

import androidx.compose.runtime.Immutable
import androidx.compose.ui.graphics.Color
import com.atrainingtracker.banalservice.filters.FilterType
import com.atrainingtracker.banalservice.sensor.SensorType
import com.atrainingtracker.trainingtracker.settings.TuningConfig
import com.atrainingtracker.trainingtracker.settings.ZoneDisplayOptions

/**
 * Immutable zone threshold specification for multi-color Dynamic Zone sparkline rendering
 * (REQ-TRK-082.2, ATT-7761, ATT-9726, ATT-10831).
 *
 * @property cutoffs Ascending boundary thresholds (4 HR cutoffs for Zones 1–5, 6 Power cutoffs
 *   for Zones 1–7, `[t2, t1]` for HRV DFA alpha 1, or `[0.10, 0.25, 0.50, 0.80] * totalWPrimeKj`
 *   for W'bal).
 * @property zoneColors Canonical zone colors aligned with intervals around [cutoffs] in ascending
 *   metric value order (`zoneColors.size == cutoffs.size + 1`). `TTColor.Zone1..Zone6` render
 *   verbatim across Light, Dark, and AMOLED; only `TTColor.Zone7` substitutes `colorScheme.onSurface`
 *   on Dark/AMOLED surfaces.
 * @property invertedPolarity True for inverted-strain metrics such as HRV DFA alpha 1 where
 *   higher values (`> t1`) correspond to lower strain ([TTColor.Zone2] green) and lower values
 *   (`< t2`) correspond to higher strain ([TTColor.Zone4] red).
 * @property exclusiveUpperCutoffs When `true`, boundary comparison uses strict `<` (`value < cutoff`)
 *   so exact W'bal cutoffs (`10/25/50/80%` = `2.0/5.0/10.0/16.0 kJ`) match `WPrimeBatteryMath`'s
 *   `>=` tier boundaries 1:1 without shifting one zone more severe (`ATT-9726`).
 * @property useRunningFormThemePalette When `true`, resolves 5-tier Running Dynamics form-band
 *   colors via [TTColor.runningFormBandColor] (`ATT-10013`).
 */
@Immutable
data class SparklineZoneThresholds(
    val cutoffs: List<Float>,
    val zoneColors: List<Color>,
    val invertedPolarity: Boolean = false,
    val exclusiveUpperCutoffs: Boolean = false,
    val useRunningFormThemePalette: Boolean = false
)

/**
 * A simple, plain data class that represents the complete state of a single sensor field on the UI.
 * This is the "model" that the Composables will be fed. It contains no business logic.
 */
@Immutable
data class SensorFieldState(
    // A unique, stable identifier for this specific field configuration.
    // Used to efficiently find and update this state from new sensor data.
    val configHash: Int,

    // The configuration info, needed for actions like long-press to edit.
    val sensorFieldId: Long,
    val rowNr: Int,
    val colNr: Int,

    val viewSize: ViewSize,

    // The main label for the field (e.g., "Pace", "Heart Rate").
    val label: String,

    // The description of the filter (e.g., "5s avg.", "α=0.9").
    val filterDescription: String,

    // The main value, pre-formatted as a String (e.g., "5:30").
    val value: String,

    // The units for the value, also a String (e.g., "/km", "bpm").
    val units: String,

    // The background color, calculated from the training zone.
    val zoneColor: Color,
    // The presentation cues for training zone accenting.
    val zoneDisplayOptions: ZoneDisplayOptions = ZoneDisplayOptions(),

    // The optional state of the horizontal training zone gauge bar (REQ-UI-376).
    val zoneGaugeState: ZoneGaugeState? = null,

    // The optional state of the visual pedal power balance indicator bar (REQ-UI-377).
    val pedalBalanceState: PedalBalanceState? = null,

    // The optional state of the visual Running GCT balance symmetry bar (REQ-TRK-103.2, ATT-8194).
    val groundContactBalanceState: GroundContactBalanceState? = null,

    // The optional state of the W' anaerobic battery gauge bar (REQ-UI-416).
    val wPrimeBatteryState: WPrimeBatteryState? = null,

    // The canonical sensor type for dynamic tuning visibility gating (REQ-UI-409.3).
    val sensorType: SensorType? = null,

    // Per-field element display configuration (REQ-TRK-046, ATT-4841, ATT-1294, ATT-6695)
    val showValue: Boolean = true,
    val showBar: Boolean = false,
    val showGraph: Boolean = false,
    val graphHorizonSeconds: Int = 300,
    val sparklineSamples: List<Float> = emptyList(),
    val sparklineSpanSeconds: Int = 0,
    val graphColor: String = "GLOBAL_DEFAULT",
    val sparklineZoneThresholds: SparklineZoneThresholds? = null,
    val sparklineYAxisMin: Float? = null,
    val sparklineYAxisMax: Float? = null,

    // Proportional horizontal width weight (REQ-UI-437, ATT-4861)
    val colWeight: Float = 1.0f,

    // Gated telemetry warning indicator & configured HRV parameters (REQ-TRK-061.2, REQ-TRK-065.3, ATT-6715, ATT-6745)
    val isArtifactGated: Boolean = false,
    val dfaA1ThresholdT1: Float = 0.75f,
    val dfaA1ThresholdT2: Float = 0.50f,
    val hrvSignalQualityStatus: com.atrainingtracker.banalservice.devices.hrv.HrvSignalQualityStatus? = null,
    // Optional pinned source device name (null = Best Sensor; REQ-HRV-050.4)
    val sourceDeviceName: String? = null,
    // Stable pinned source device ID (<= 0 = Best Sensor; REQ-UI-2800.3)
    val sourceDeviceId: Long = -1L,
    val deviceIdConfigHash: Int = 0,
    // Structural filter identity for collision-free telemetry matching (REQ-STB-040.1)
    val filterType: FilterType? = null,
    val filterConstant: Double = Double.NaN
)

/**
 * Evaluates whether a given [sensorType] is visible under the active [tuningConfig] (REQ-UI-409.3).
 *
 * - Coggan metrics ([SensorType.NORMALIZED_POWER], [SensorType.INTENSITY_FACTOR], [SensorType.TSS])
 *   are visible only when [TuningConfig.enableCogganPowerMetrics] is `true`.
 * - Skiba Critical Power / W'bal ([SensorType.W_PRIME_BAL]) is visible only when
 *   [TuningConfig.enableCriticalPowerModel] is `true`.
 * - When [tuningConfig] is `null` (e.g. during cold app boot), falls back to [TuningConfig] defaults.
 */
fun isSensorTypeVisibleForTuning(
    sensorType: SensorType?,
    tuningConfig: TuningConfig? = null
): Boolean {
    if (sensorType == null) return true
    val effectiveConfig = tuningConfig ?: TuningConfig()
    return when (sensorType) {
        SensorType.NORMALIZED_POWER,
        SensorType.INTENSITY_FACTOR,
        SensorType.TSS -> effectiveConfig.enableCogganPowerMetrics
        SensorType.W_PRIME_BAL -> effectiveConfig.enableCriticalPowerModel
        SensorType.LIVE_HR_DRIFT -> effectiveConfig.enableCardioPowerDynamics
        else -> true
    }
}

/**
 * Immutable Compose wrapper for packed cockpit sensor rows, allowing skippable composition
 * across 1-Hz ticks without unstable `List<List<...>>` parameters (`REQ-UI-2800.11`).
 */
@Immutable
data class PackedSensorRows(val rows: List<List<SensorFieldState>>)

/**
 * Immutable Compose wrapper for section dividers keyed by `rowNr` (`REQ-UI-2800.11`).
 */
@Immutable
data class SectionDividerMap(val dividers: Map<Int, SectionDividerInfo>)

/**
 * Pure view-only filter for [fields] based on [tuningConfig] and [screenMode] (REQ-UI-409.3).
 *
 * In [ScreenMode.CONFIGURATION], all fields remain visible so layout editing never hides persisted
 * database rows or corrupts row/column indices.
 */
fun filterVisibleFieldsForTuning(
    fields: List<SensorFieldState>,
    tuningConfig: TuningConfig? = null,
    screenMode: ScreenMode = ScreenMode.TRACKING
): List<SensorFieldState> {
    if (screenMode == ScreenMode.CONFIGURATION) {
        return fields
    }
    return fields.filter { isSensorTypeVisibleForTuning(it.sensorType, tuningConfig) }
}

/**
 * Pure view-only row-packing projection for cockpit rendering (REQ-UI-409.3).
 *
 * Groups visible fields by their persisted [SensorFieldState.rowNr] in ascending order and sorts
 * each non-empty row's fields by [SensorFieldState.colNr] ascending.
 *
 * Strict View-Only Invariant: This function never mutates [SensorFieldState.rowNr] or
 * [SensorFieldState.colNr] and never writes to SQLite, guaranteeing 100% round-trip restoration
 * when a physiological model toggle is switched OFF and back ON.
 */
fun packVisibleRowsForTuning(
    fields: List<SensorFieldState>,
    tuningConfig: TuningConfig? = null,
    screenMode: ScreenMode = ScreenMode.TRACKING
): List<List<SensorFieldState>> {
    val visible = filterVisibleFieldsForTuning(fields, tuningConfig, screenMode)
    if (visible.isEmpty()) return emptyList()
    return visible
        .groupBy { it.rowNr }
        .toSortedMap()
        .values
        .map { rowFields -> rowFields.sortedBy { it.colNr } }
}

/**
 * Transforms [fields] into widescreen row packing when in landscape orientation and maps are not shown (REQ-TRK-040.4).
 *
 * In landscape mode without a map, single-column rows are paired into 2-column rows to prevent
 * excessive vertical scrolling on ~360dp landscape displays.
 *
 * Strict View-Only Invariant: This function never mutates [SensorFieldState.rowNr] or [SensorFieldState.colNr]
 * and never writes to persistence. When [isLandscape] is false, [showMap] is true, or [screenMode] is
 * [ScreenMode.CONFIGURATION], this falls back cleanly to standard [packVisibleRowsForTuning].
 */
fun packVisibleRowsForLandscape(
    fields: List<SensorFieldState>,
    tuningConfig: TuningConfig? = null,
    screenMode: ScreenMode = ScreenMode.TRACKING,
    isLandscape: Boolean = false,
    showMap: Boolean = false
): List<List<SensorFieldState>> {
    val baseRows = packVisibleRowsForTuning(fields, tuningConfig, screenMode)
    if (!isLandscape || showMap || screenMode == ScreenMode.CONFIGURATION) {
        return baseRows
    }
    if (baseRows.isEmpty()) return emptyList()

    val result = mutableListOf<List<SensorFieldState>>()
    var i = 0
    while (i < baseRows.size) {
        val currentRow = baseRows[i]
        if (currentRow.size == 1 && i + 1 < baseRows.size && baseRows[i + 1].size == 1) {
            result.add(listOf(currentRow[0], baseRows[i + 1][0]))
            i += 2
        } else {
            result.add(currentRow)
            i += 1
        }
    }
    return result
}