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

package com.atrainingtracker.trainingtracker.ui.tracking.radar

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.semantics.SemanticsPropertyKey
import androidx.compose.ui.semantics.SemanticsPropertyReceiver
import com.atrainingtracker.banalservice.BSportType
import com.atrainingtracker.trainingtracker.MyHelper
import com.atrainingtracker.trainingtracker.MyUnits
import com.atrainingtracker.trainingtracker.TrainingApplication
import com.atrainingtracker.trainingtracker.settings.TuningConfig
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged

/** Opacity for traffic-light standstill dimmed gray radar markers (`REQ-TRK-110.4`, `ATT-10894`). */
internal const val RADAR_STANDSTILL_MARKER_ALPHA = 0.45f

/** Fallback standstill speed threshold (`3.0 km/h` -> `~0.833 m/s`) when auto-pause is disabled (`REQ-TRK-110.1`). */
internal const val DEFAULT_STANDSTILL_FALLBACK_KMH = 3.0

/** Semantics flag exposing whether a rendered radar marker is in traffic-light standstill hold (`REQ-TRK-110.4`). */
internal val RadarMarkerStandstillHeldKey = SemanticsPropertyKey<Boolean>("RadarMarkerStandstillHeld")
internal var SemanticsPropertyReceiver.radarMarkerStandstillHeld by RadarMarkerStandstillHeldKey

/**
 * Pure policy resolving rider standstill mode from active sport auto-pause speed thresholds
 * (`3.0 km/h` fallback when disabled) and live rider speed / auto-pause state (`REQ-TRK-110.1`, `ATT-10894`).
 */
internal object RadarStandstillHoldPolicy {

    /** Resolves effective standstill threshold in `m/s` via canonical [MyHelper.UserUnit2mps]. */
    fun resolveStandstillThresholdMps(
        tuningConfig: TuningConfig,
        sportType: BSportType,
        unit: MyUnits = MyUnits.METRIC
    ): Double {
        val (isEnabled, configuredThreshold) = when (sportType) {
            BSportType.BIKE -> tuningConfig.autoPauseBikeEnabled to tuningConfig.autoPauseBikeSpeedThreshold
            BSportType.RUN -> tuningConfig.autoPauseRunEnabled to tuningConfig.autoPauseRunSpeedThreshold
            else -> tuningConfig.autoPauseOtherEnabled to tuningConfig.autoPauseOtherSpeedThreshold
        }
        return if (isEnabled && configuredThreshold > 0) {
            MyHelper.UserUnit2mps(configuredThreshold.toDouble(), unit)
        } else {
            MyHelper.UserUnit2mps(DEFAULT_STANDSTILL_FALLBACK_KMH, MyUnits.METRIC)
        }
    }

    /**
     * Evaluates rider standstill: finite non-negative speed uses `<= thresholdMps` (with immediate clear
     * on `> thresholdMps` even during auto-pause resume debounce); absent speed falls back to [isAutoPaused].
     */
    fun isRiderInStandstill(
        riderSpeedMps: Double?,
        thresholdMps: Double,
        isAutoPaused: Boolean
    ): Boolean {
        val safeThreshold = if (thresholdMps.isFinite() && thresholdMps > 0.0) {
            thresholdMps
        } else {
            MyHelper.UserUnit2mps(DEFAULT_STANDSTILL_FALLBACK_KMH, MyUnits.METRIC)
        }
        return if (riderSpeedMps != null && riderSpeedMps.isFinite() && riderSpeedMps >= 0.0) {
            riderSpeedMps <= safeThreshold
        } else {
            isAutoPaused
        }
    }
}

/**
 * Observes [currentSpeedFlow] and [sportTypeFlow] strictly while [isRadarActive] is true, emitting
 * only `distinctUntilChanged` boolean flips to prevent 1-Hz root recompositions (`REQ-UI-2800.4`).
 */
@Composable
internal fun rememberRiderStandstillState(
    isRadarActive: Boolean,
    currentSpeedFlow: StateFlow<Double?>,
    sportTypeFlow: StateFlow<BSportType>,
    tuningConfig: TuningConfig,
    isAutoPaused: Boolean,
    unitProvider: () -> MyUnits = { TrainingApplication.getUnit() }
): Boolean {
    var isStandstill by remember { mutableStateOf(false) }
    LaunchedEffect(isRadarActive, currentSpeedFlow, sportTypeFlow, tuningConfig, isAutoPaused) {
        if (!isRadarActive) {
            isStandstill = false
            return@LaunchedEffect
        }
        combine(currentSpeedFlow, sportTypeFlow) { speedMps, sportType ->
            val thresholdMps = RadarStandstillHoldPolicy.resolveStandstillThresholdMps(
                tuningConfig = tuningConfig,
                sportType = sportType,
                unit = unitProvider()
            )
            RadarStandstillHoldPolicy.isRiderInStandstill(speedMps, thresholdMps, isAutoPaused)
        }.distinctUntilChanged().collect { isStandstill = it }
    }
    return isRadarActive && isStandstill
}
