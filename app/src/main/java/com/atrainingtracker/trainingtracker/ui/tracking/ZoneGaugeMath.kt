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

import androidx.compose.ui.graphics.Color
import com.atrainingtracker.trainingtracker.settings.SettingsDataStore
import com.atrainingtracker.trainingtracker.settings.SettingsSnapshot
import com.atrainingtracker.trainingtracker.settings.TuningConfig
import com.atrainingtracker.trainingtracker.ui.theme.TTColor

/**
 * High-performance, pure mathematical calculation engine for the visual training zone gauge bar
 * (REQ-UI-376, REQ-UI-390).
 *
 * Sizes interior closed zones (Z2..Z_{K-1}) proportionally to their configured span (C_i - C_{i-1}),
 * clips the outer open-ended zones (Z1 and Z_K) to a 10% boundary span (w_cap = (10 / 95) * S_inner),
 * and computes strictly linear needle positions across [X_min, X_max].
 */
object ZoneGaugeMath {

    val HR_SEGMENT_COLORS: List<Color> = listOf(
        TTColor.Zone1,
        TTColor.Zone2,
        TTColor.Zone3,
        TTColor.Zone4,
        TTColor.Zone5
    )

    val POWER_SEGMENT_COLORS: List<Color> = listOf(
        TTColor.Zone1,
        TTColor.Zone2,
        TTColor.Zone3,
        TTColor.Zone4,
        TTColor.Zone5,
        TTColor.Zone6,
        TTColor.Zone7
    )

    const val HR_BASELINE_LOWER_BOUND = 30.0
    const val POWER_BASELINE_LOWER_BOUND = 0.0
    const val POWER_PHYSICAL_CEILING = 2500.0

    /**
     * Ratio of each outer clipped boundary zone (Z1 and Z_K) relative to the total interior span S_inner.
     * For standard Coggan 7-zone power (Z1max=55% FTP, Z6max=150% FTP -> S_inner = 95% FTP),
     * w_cap = (10.0 / 95.0) * 95% FTP = 10% FTP, yielding X_min = 45% FTP, X_max = 160% FTP, S_total = 115% FTP.
     */
    const val BOUNDARY_CAP_RATIO = 10.0 / 95.0

    /** Consecutive threshold markers within 5% of total bar width combine their overview labels. */
    const val MARKER_COMBINE_THRESHOLD_FRACTION = 0.05f

    /** Minimum horizontal separation before overview labels stagger onto a secondary lane. */
    const val MARKER_STAGGER_THRESHOLD_FRACTION = 0.18f

    /**
     * Computes the normalized visual width weights (summing to 1.0f) for all K zone segments.
     *
     * @param cutoffs Upper cutoff thresholds [C_1, ..., C_{K-1}] (4 for HR, 6 for Power).
     * @param isPower True for 7-zone Cycling Power, false for 5-zone Heart Rate.
     * @return List of K positive Float weights summing to 1.0f.
     */
    fun calculateSegmentWeights(
        cutoffs: List<Int>,
        isPower: Boolean = false
    ): List<Float> {
        val numZones = if (isPower) 7 else 5
        val requiredCutoffs = numZones - 1
        if (cutoffs.size < requiredCutoffs) {
            return List(numZones) { 1.0f / numZones }
        }

        val interiorSpans = DoubleArray(requiredCutoffs - 1) { idx ->
            maxOf(1.0, (cutoffs[idx + 1] - cutoffs[idx]).toDouble())
        }
        val sInner = interiorSpans.sum()
        val wCap = BOUNDARY_CAP_RATIO * sInner
        val sTotal = sInner + 2.0 * wCap

        return buildList(numZones) {
            add((wCap / sTotal).toFloat())
            for (span in interiorSpans) {
                add((span / sTotal).toFloat())
            }
            add((wCap / sTotal).toFloat())
        }
    }

    /**
     * Calculates the strictly linear normalized needle position [0.0..1.0] across [X_min, X_max] (REQ-UI-390.1).
     *
     * @param value The instantaneous reading (bpm or Watts). Returns null if value is null, NaN, or non-finite.
     * @param cutoffs The upper cutoff thresholds for the closed zones:
     *                For HR (5 zones): list of 4 cutoffs [Z1max, Z2max, Z3max, Z4max].
     *                For Power (7 zones): list of 6 cutoffs [Z1max, Z2max, Z3max, Z4max, Z5max, Z6max].
     * @param hrMax Optional athlete HR max (retained for binary/source signature compatibility).
     * @param ftp Optional athlete FTP (retained for binary/source signature compatibility).
     * @param isPower True if calculating for Cycling Power (7 zones), false for Heart Rate (5 zones).
     * @return Float in [0.0..1.0] representing strictly linear horizontal needle fraction, or null if invalid.
     */
    fun calculateNeedleFraction(
        value: Double?,
        cutoffs: List<Int>,
        hrMax: Int? = null,
        ftp: Int? = null,
        isPower: Boolean = false
    ): Float? {
        if (value == null || !value.isFinite() || cutoffs.isEmpty()) {
            return null
        }

        val numZones = if (isPower) 7 else 5
        val requiredCutoffs = numZones - 1
        if (cutoffs.size < requiredCutoffs) {
            return null
        }

        var sInner = 0.0
        for (idx in 0 until requiredCutoffs - 1) {
            sInner += maxOf(1.0, (cutoffs[idx + 1] - cutoffs[idx]).toDouble())
        }

        val wCap = BOUNDARY_CAP_RATIO * sInner
        val c1 = cutoffs[0].toDouble()
        val xMin = c1 - wCap
        val xMax = c1 + sInner + wCap
        val sTotal = xMax - xMin

        if (sTotal <= 0.0) {
            return 0.0f
        }

        return ((value - xMin) / sTotal).coerceIn(0.0, 1.0).toFloat()
    }

    /**
     * Determines the 1-based active zone index (1..K), or null if value is invalid.
     */
    fun calculateActiveZoneIndex(
        value: Double?,
        cutoffs: List<Int>,
        isPower: Boolean = false
    ): Int? {
        if (value == null || !value.isFinite() || cutoffs.isEmpty()) {
            return null
        }
        val numZones = if (isPower) 7 else 5
        val requiredCutoffs = numZones - 1
        if (cutoffs.size < requiredCutoffs) return null

        for (i in 0 until requiredCutoffs) {
            if (value <= cutoffs[i]) {
                return i + 1
            }
        }
        return numZones
    }

    /**
     * Computes Expert-Settings-gated physiological threshold markers projected linearly onto `[0.0f .. 1.0f]`
     * using the exact `[X_min, X_max]` transform of [calculateNeedleFraction] (`REQ-SET-137.2`, `ATT-9626`).
     *
     * Out-of-range configured values (e.g., `HRmax > X_max`) are clamped cleanly to `[0.0f .. 1.0f]`
     * without distorting zone segment weights; null or non-positive (`<= 0`) thresholds are omitted.
     * Results are sorted monotonically by ascending `fraction`.
     */
    fun calculateThresholdMarkers(
        zoneType: SettingsDataStore.ZoneType,
        cutoffs: List<Int>,
        tuningConfig: TuningConfig,
        ftp: Int? = null,
        cpWatts: Int? = null,
        lt1PwrBike: Int? = null,
        hrMax: Int? = null,
        lthr: Int? = null,
        lt1Hr: Int? = null
    ): List<ZoneThresholdMarker> {
        val isPower = (zoneType == SettingsDataStore.ZoneType.PWR_BIKE)
        val requiredCutoffs = if (isPower) 6 else 4
        if (cutoffs.size < requiredCutoffs) return emptyList()

        val candidates = mutableListOf<Triple<String, Int, ThresholdMarkerStyle>>()
        if (isPower) {
            if (tuningConfig.enableAerobicEfficiencyModel && lt1PwrBike != null && lt1PwrBike > 0) {
                candidates.add(Triple("LT1", lt1PwrBike, ThresholdMarkerStyle.AEROBIC_THRESHOLD))
            }
            if (tuningConfig.enableCogganPowerMetrics && ftp != null && ftp > 0) {
                candidates.add(Triple("FTP", ftp, ThresholdMarkerStyle.PRIMARY_THRESHOLD))
            }
            if (tuningConfig.enableCriticalPowerModel && cpWatts != null && cpWatts > 0) {
                candidates.add(Triple("CP", cpWatts, ThresholdMarkerStyle.CRITICAL_POWER))
            }
        } else {
            if (tuningConfig.enableAerobicEfficiencyModel && lt1Hr != null && lt1Hr > 0) {
                candidates.add(Triple("LT1", lt1Hr, ThresholdMarkerStyle.AEROBIC_THRESHOLD))
            }
            if ((tuningConfig.enablePmcModel || tuningConfig.enableAerobicEfficiencyModel) && lthr != null && lthr > 0) {
                candidates.add(Triple("LTHR", lthr, ThresholdMarkerStyle.PRIMARY_THRESHOLD))
            }
            if (hrMax != null && hrMax > 0) {
                candidates.add(Triple("HRmax", hrMax, ThresholdMarkerStyle.CEILING))
            }
        }

        return candidates.mapNotNull { (label, rawValue, style) ->
            val fraction = calculateNeedleFraction(
                value = rawValue.toDouble(),
                cutoffs = cutoffs,
                isPower = isPower
            ) ?: return@mapNotNull null
            ZoneThresholdMarker(
                label = label,
                fraction = fraction.coerceIn(0.0f, 1.0f),
                style = style,
                rawValue = rawValue
            )
        }.sortedWith(compareBy<ZoneThresholdMarker> { it.fraction }.thenBy { it.style.ordinal })
    }

    /**
     * Convenience overload resolving sport-specific thresholds directly from an immutable [SettingsSnapshot].
     */
    fun calculateThresholdMarkers(
        zoneType: SettingsDataStore.ZoneType,
        cutoffs: List<Int>,
        tuningConfig: TuningConfig,
        snapshot: SettingsSnapshot
    ): List<ZoneThresholdMarker> = when (zoneType) {
        SettingsDataStore.ZoneType.PWR_BIKE -> calculateThresholdMarkers(
            zoneType = zoneType,
            cutoffs = cutoffs,
            tuningConfig = tuningConfig,
            ftp = snapshot.ftp,
            cpWatts = snapshot.cpWatts,
            lt1PwrBike = snapshot.lt1PwrBike
        )
        SettingsDataStore.ZoneType.HR_RUN -> calculateThresholdMarkers(
            zoneType = zoneType,
            cutoffs = cutoffs,
            tuningConfig = tuningConfig,
            hrMax = snapshot.hrMaxRun ?: snapshot.hrMax,
            lthr = snapshot.lthrRun,
            lt1Hr = snapshot.lt1HrRun
        )
        SettingsDataStore.ZoneType.HR_BIKE -> calculateThresholdMarkers(
            zoneType = zoneType,
            cutoffs = cutoffs,
            tuningConfig = tuningConfig,
            hrMax = snapshot.hrMaxBike ?: snapshot.hrMax,
            lthr = snapshot.lthrBike,
            lt1Hr = snapshot.lt1HrBike
        )
    }

    /**
     * Resolves collision-free overview label placements for [markers] (`REQ-SET-137.2`, `ATT-9626`).
     *
     * 1. Sorts markers monotonically by `fraction`.
     * 2. Clusters consecutive markers within [combineThreshold] (default `5%` of bar width) into
     *    a single compact combined label (e.g. `"FTP / CP"`) anchored at the cluster midpoint.
     * 3. Assigns vertical lanes (`0`, `1`, ...) so no two labels on the same lane sit closer than
     *    [staggerThreshold], preventing horizontal overlap even on compact `360dp` screens.
     */
    fun resolveMarkerLabelPlacements(
        markers: List<ZoneThresholdMarker>,
        combineThreshold: Float = MARKER_COMBINE_THRESHOLD_FRACTION,
        staggerThreshold: Float = MARKER_STAGGER_THRESHOLD_FRACTION
    ): List<MarkerLabelPlacement> {
        if (markers.isEmpty()) return emptyList()
        val sorted = markers.sortedWith(compareBy<ZoneThresholdMarker> { it.fraction }.thenBy { it.style.ordinal })

        val clusters = mutableListOf<MutableList<ZoneThresholdMarker>>()
        for (marker in sorted) {
            val currentCluster = clusters.lastOrNull()
            if (currentCluster != null && (marker.fraction - currentCluster.first().fraction) <= combineThreshold) {
                currentCluster.add(marker)
            } else {
                clusters.add(mutableListOf(marker))
            }
        }

        val lastAnchorByLane = mutableListOf<Float>()
        return clusters.map { cluster ->
            val anchor = ((cluster.first().fraction + cluster.last().fraction) / 2f).coerceIn(0.0f, 1.0f)
            val isCombined = cluster.size > 1
            val displayLabel = if (isCombined) {
                cluster.joinToString(" / ") { it.label }
            } else {
                val single = cluster.first()
                if (single.rawValue != null) "${single.label} ${single.rawValue}" else single.label
            }

            var assignedLane = -1
            for (laneIdx in lastAnchorByLane.indices) {
                if ((anchor - lastAnchorByLane[laneIdx]) >= staggerThreshold) {
                    assignedLane = laneIdx
                    lastAnchorByLane[laneIdx] = anchor
                    break
                }
            }
            if (assignedLane < 0) {
                assignedLane = lastAnchorByLane.size
                lastAnchorByLane.add(anchor)
            }

            MarkerLabelPlacement(
                label = displayLabel,
                anchorFraction = anchor,
                lane = assignedLane,
                markers = cluster.toList(),
                isCombined = isCombined
            )
        }
    }

    /**
     * Factory function creating the full ZoneGaugeState for the given zone profile and telemetry reading.
     */
    fun calculateZoneGaugeState(
        value: Double?,
        zoneType: SettingsDataStore.ZoneType,
        cutoffs: List<Int>,
        hrMax: Int? = null,
        ftp: Int? = null,
        thresholdMarkers: List<ZoneThresholdMarker> = emptyList()
    ): ZoneGaugeState {
        val isPower = (zoneType == SettingsDataStore.ZoneType.PWR_BIKE)
        val segmentColors = if (isPower) POWER_SEGMENT_COLORS else HR_SEGMENT_COLORS
        val segmentWeights = calculateSegmentWeights(cutoffs, isPower)
        val needleFraction = calculateNeedleFraction(value, cutoffs, hrMax, ftp, isPower)
        val activeZoneIndex = calculateActiveZoneIndex(value, cutoffs, isPower)

        return ZoneGaugeState(
            segmentColors = segmentColors,
            needleFraction = needleFraction,
            activeZoneIndex = activeZoneIndex,
            segmentWeights = segmentWeights,
            thresholdMarkers = thresholdMarkers
        )
    }
}
