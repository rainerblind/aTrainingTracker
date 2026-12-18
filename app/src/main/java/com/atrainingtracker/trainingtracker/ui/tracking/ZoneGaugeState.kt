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

/**
 * Visual classification for physiological threshold markers rendered on [ZoneGaugeBar]
 * and the Zones Settings overview bar (`REQ-SET-137`, `ATT-9626`).
 */
enum class ThresholdMarkerStyle {
    /** Primary functional / lactate threshold (`FTP`, `LTHR`). */
    PRIMARY_THRESHOLD,
    /** Critical Power model threshold (`CP`). */
    CRITICAL_POWER,
    /** Aerobic threshold (`LT1` / `AeT`). */
    AEROBIC_THRESHOLD,
    /** Physiological ceiling (`HRmax`). */
    CEILING
}

/**
 * Immutable marker descriptor positioned linearly along `[0.0f .. 1.0f]` of a proportional zone bar
 * (`REQ-SET-137`, `ATT-9626`).
 *
 * @property label Compact threshold identifier (e.g. `"FTP"`, `"CP"`, `"LT1"`, `"LTHR"`, `"HRmax"`).
 * @property fraction Linear horizontal position in `[0.0f .. 1.0f]` aligned with `[X_min, X_max]`.
 * @property style Visual tick styling category.
 * @property rawValue Optional configured numeric value (Watts or bpm) for overview label annotations.
 */
@Immutable
data class ZoneThresholdMarker(
    val label: String,
    val fraction: Float,
    val style: ThresholdMarkerStyle,
    val rawValue: Int? = null
)

/**
 * Collision-free label layout placement for overview-mode threshold markers (`REQ-SET-137.2`).
 *
 * @property label Display label (combined as `"A / B"` when markers fall within the combine threshold).
 * @property anchorFraction Clamped horizontal anchor `[0.0f .. 1.0f]` along the zone bar.
 * @property lane Zero-based vertical lane index used to stagger medium-proximity labels without overlap.
 * @property markers Underlying [ZoneThresholdMarker] entries represented by this label.
 * @property isCombined True when multiple close markers were merged into a single compact label.
 */
@Immutable
data class MarkerLabelPlacement(
    val label: String,
    val anchorFraction: Float,
    val lane: Int,
    val markers: List<ZoneThresholdMarker>,
    val isCombined: Boolean = false
)

/**
 * Immutable UI state model for the horizontal training zone gauge bar (REQ-UI-376, REQ-UI-390, REQ-SET-137).
 *
 * @property segmentColors Ordered list of zone colors (5 for Heart Rate, 7 for Power, 3 for HRV).
 * @property needleFraction Normalized horizontal position [0.0..1.0] of the needle, or null if telemetry is stale/null.
 * @property activeZoneIndex 1-based index of the currently active zone (e.g. 1..5 for HR, 1..7 for Power, 1..3 for HRV), or null.
 * @property segmentWeights Normalized visual width weights for each zone segment, summing to 1.0f.
 * @property zoneLabels Optional list of custom zone labels (e.g. ["Z2", "Z3", "Z4"] for 3-zone HRV). When null, defaults to "Z${activeZoneIndex}".
 * @property thresholdMarkers Optional Expert-gated physiological threshold markers overlaid on the bar when enabled.
 */
@Immutable
data class ZoneGaugeState(
    val segmentColors: List<Color>,
    val needleFraction: Float?,
    val activeZoneIndex: Int? = null,
    val segmentWeights: List<Float> = if (segmentColors.isNotEmpty()) {
        List(segmentColors.size) { 1f / segmentColors.size }
    } else {
        emptyList()
    },
    val zoneLabels: List<String>? = null,
    val thresholdMarkers: List<ZoneThresholdMarker> = emptyList(),
    /**
     * When `true`, [ZoneGaugeBar] resolves 5-tier Running Dynamics physiological form segment colors
     * dynamically via [com.atrainingtracker.trainingtracker.ui.theme.TTColor.runningFormBandColor]
     * for the active Light/Dark/AMOLED theme (`REQ-TRK-103.3`, `ATT-8194`).
     */
    val useRunningFormThemePalette: Boolean = false
)
